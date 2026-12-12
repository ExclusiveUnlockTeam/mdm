package com.mdm.agent.ota

import com.github.luben.zstd.ZstdInputStreamNoFinalizer
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.tukaani.xz.XZInputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

data class ParsedPayloadHeader(
    val formatVersion: Long,
    val manifestSize: Long,
    val metadataSignatureSize: Long,
    val blobsOffsetInPayload: Long
)

data class ParsedPayloadManifest(
    val blockSize: Int,
    val minorVersion: Int,
    val securityPatchLevel: String,
    val partitions: List<RemotePayloadPartition>
)

data class PayloadExtractResult(
    val bytesWritten: Long,
    val sha256Hex: String,
    val sha256Verified: Boolean
)

/**
 * Parses and streams Android A/B OTA `payload.bin` (CrAU v2) manifests and partition images
 * over HTTP Range requests with zero full-archive download and SHA-256 verification.
 */
object RemotePayloadParser {

    const val MAGIC = "CrAU"
    const val HEADER_BYTES = 24
    private const val MAX_COALESCE_RANGE_BYTES = 32L * 1024L * 1024L
    private const val IO_BUFFER_BYTES = 16 * 1024

    // AOSP update_metadata.proto InstallOperation.Type values
    const val OP_REPLACE = 0
    const val OP_REPLACE_BZ = 1
    const val OP_MOVE = 2
    const val OP_BSDIFF = 3
    const val OP_SOURCE_COPY = 4
    const val OP_SOURCE_BSDIFF = 5
    const val OP_ZERO = 6
    const val OP_DISCARD = 7
    const val OP_REPLACE_XZ = 8
    const val OP_PUFFDIFF = 9
    const val OP_BROTLI_BSDIFF = 10
    const val OP_ZUCCHINI = 11
    const val OP_LZ4DIFF_BSDIFF = 12
    const val OP_LZ4DIFF_PUFFDIFF = 13
    const val OP_REPLACE_ZSTD = 14

    private val SUPPORTED_FULL_OPS = setOf(
        OP_REPLACE,
        OP_REPLACE_BZ,
        OP_ZERO,
        OP_DISCARD,
        OP_REPLACE_XZ,
        OP_REPLACE_ZSTD
    )

    fun isCrAuHeader(header: ByteArray): Boolean {
        return header.size >= 4 &&
            header[0] == 'C'.code.toByte() &&
            header[1] == 'r'.code.toByte() &&
            header[2] == 'A'.code.toByte() &&
            header[3] == 'U'.code.toByte()
    }

    fun parseHeader(header: ByteArray): ParsedPayloadHeader {
        require(header.size >= HEADER_BYTES) { "Payload header shorter than $HEADER_BYTES bytes." }
        require(isCrAuHeader(header)) { "Not a valid Android OTA payload.bin (missing CrAU magic)." }
        val buf = ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN)
        val version = buf.getLong(4)
        require(version == 2L) { "Unsupported OTA payload format version: $version (expected v2)." }
        val manifestSize = buf.getLong(12)
        val metadataSigSize = buf.getInt(20).toLong() and 0xFFFFFFFFL
        require(manifestSize in 1L..32_000_000L) { "Invalid payload manifest size: $manifestSize" }
        return ParsedPayloadHeader(
            formatVersion = version,
            manifestSize = manifestSize,
            metadataSignatureSize = metadataSigSize,
            blobsOffsetInPayload = HEADER_BYTES.toLong() + manifestSize + metadataSigSize
        )
    }

    fun parseManifest(manifestBytes: ByteArray): ParsedPayloadManifest {
        var blockSize = 4096
        var minorVersion = 0
        var securityPatch = ""
        val partitions = mutableListOf<RemotePayloadPartition>()

        val reader = ProtoReader(manifestBytes)
        while (reader.hasRemaining()) {
            val tag = reader.readTag() ?: break
            val field = tag ushr 3
            val wire = tag and 0x07
            when (field) {
                3 -> blockSize = reader.readVarint().toInt().coerceAtLeast(512)
                12 -> minorVersion = reader.readVarint().toInt()
                13 -> {
                    val partBytes = reader.readBytes()
                    partitions.add(parsePartitionUpdate(partBytes, minorVersion, blockSize))
                }
                18 -> securityPatch = String(reader.readBytes(), Charsets.UTF_8)
                else -> reader.skipField(wire)
            }
        }

        // Put high-value user/boot images first while preserving remaining alphabetical order
        val priority = listOf("init_boot", "boot", "vendor_boot", "recovery", "dtbo", "vbmeta", "vbmeta_system")
        val sorted = partitions.sortedWith(
            compareBy<RemotePayloadPartition> {
                val idx = priority.indexOf(it.partitionName)
                if (idx >= 0) idx else priority.size
            }.thenBy { it.partitionName }
        )

        return ParsedPayloadManifest(
            blockSize = blockSize,
            minorVersion = minorVersion,
            securityPatchLevel = securityPatch,
            partitions = sorted
        )
    }

    private fun parsePartitionUpdate(
        bytes: ByteArray,
        minorVersion: Int,
        blockSize: Int
    ): RemotePayloadPartition {
        var name = ""
        var newSize = 0L
        var newHashHex = ""
        val ops = mutableListOf<PayloadInstallOp>()

        val reader = ProtoReader(bytes)
        while (reader.hasRemaining()) {
            val tag = reader.readTag() ?: break
            val field = tag ushr 3
            val wire = tag and 0x07
            when (field) {
                1 -> name = String(reader.readBytes(), Charsets.UTF_8)
                7 -> {
                    val info = parsePartitionInfo(reader.readBytes())
                    newSize = info.first
                    newHashHex = info.second
                }
                8 -> ops.add(parseInstallOp(reader.readBytes()))
                else -> reader.skipField(wire)
            }
        }

        val estimatedSize = if (newSize > 0L) {
            newSize
        } else {
            ops.flatMap { it.dstExtents }
                .maxOfOrNull { (it.startBlock + it.numBlocks) * blockSize.toLong() } ?: 0L
        }
        val compressedTotal = ops.sumOf { it.dataLength }
        val opTypes = ops.map { it.type }.toSet()
        val hasDeltaOp = minorVersion != 0 || opTypes.any { it !in SUPPORTED_FULL_OPS }

        val codecLabel = when {
            hasDeltaOp -> "DELTA (Base req)"
            opTypes.contains(OP_REPLACE_ZSTD) -> "ZSTD"
            opTypes.contains(OP_REPLACE_XZ) -> "XZ"
            opTypes.contains(OP_REPLACE_BZ) -> "BZIP2"
            opTypes.contains(OP_REPLACE) -> "RAW"
            else -> "ZERO"
        }

        return RemotePayloadPartition(
            partitionName = name,
            sizeBytes = estimatedSize,
            compressedSizeBytes = compressedTotal,
            sha256Hex = newHashHex,
            operationSummary = "$codecLabel · ${ops.size} ${if (ops.size == 1) "op" else "ops"}",
            isDeltaOnly = hasDeltaOp,
            operations = ops
        )
    }

    private fun parsePartitionInfo(bytes: ByteArray): Pair<Long, String> {
        var size = 0L
        var hashHex = ""
        val reader = ProtoReader(bytes)
        while (reader.hasRemaining()) {
            val tag = reader.readTag() ?: break
            val field = tag ushr 3
            val wire = tag and 0x07
            when (field) {
                1 -> size = reader.readVarint()
                2 -> hashHex = reader.readBytes().toHexLower()
                else -> reader.skipField(wire)
            }
        }
        return size to hashHex
    }

    private fun parseInstallOp(bytes: ByteArray): PayloadInstallOp {
        var type = 0
        var dataOffset = 0L
        var dataLength = 0L
        val extents = mutableListOf<PayloadExtent>()
        var dataShaHex = ""

        val reader = ProtoReader(bytes)
        while (reader.hasRemaining()) {
            val tag = reader.readTag() ?: break
            val field = tag ushr 3
            val wire = tag and 0x07
            when (field) {
                1 -> type = reader.readVarint().toInt()
                2 -> dataOffset = reader.readVarint()
                3 -> dataLength = reader.readVarint()
                6 -> extents.add(parseExtent(reader.readBytes()))
                8 -> dataShaHex = reader.readBytes().toHexLower()
                else -> reader.skipField(wire)
            }
        }
        return PayloadInstallOp(
            type = type,
            dataOffset = dataOffset,
            dataLength = dataLength,
            dstExtents = extents,
            dataSha256Hex = dataShaHex
        )
    }

    private fun parseExtent(bytes: ByteArray): PayloadExtent {
        var startBlock = 0L
        var numBlocks = 0L
        val reader = ProtoReader(bytes)
        while (reader.hasRemaining()) {
            val tag = reader.readTag() ?: break
            val field = tag ushr 3
            val wire = tag and 0x07
            when (field) {
                1 -> startBlock = reader.readVarint()
                2 -> numBlocks = reader.readVarint()
                else -> reader.skipField(wire)
            }
        }
        return PayloadExtent(startBlock = startBlock, numBlocks = numBlocks)
    }

    /**
     * Streams all [PayloadInstallOp] blobs for [partition] over HTTP Range requests (coalescing
     * contiguous blob runs into single HTTP Range streams for maximum speed) and writes the
     * reconstructed partition image to [output], verifying SHA-256 along the way.
     */
    suspend fun extractPartition(
        partition: RemotePayloadPartition,
        blockSize: Int,
        payloadBlobsFileOffset: Long,
        output: OutputStream,
        onProgress: (Float) -> Unit = {},
        rangeStreamer: suspend (start: Long, end: Long, block: suspend (InputStream) -> Unit) -> Unit
    ): PayloadExtractResult {
        require(!partition.isDeltaOnly) {
            "Partition '${partition.partitionName}' uses delta operations and cannot be extracted standalone."
        }

        val ops = partition.operations
        val totalOutputBytes = if (partition.sizeBytes > 0L) {
            partition.sizeBytes
        } else {
            ops.sumOf { op -> op.dstExtents.sumOf { it.numBlocks } * blockSize.toLong() }
        }.coerceAtLeast(1L)

        val outDigest = MessageDigest.getInstance("SHA-256")
        val ioBuf = ByteArray(IO_BUFFER_BYTES)
        val zeroBuf = ByteArray(IO_BUFFER_BYTES)
        var bytesWritten = 0L

        fun writeChunk(buf: ByteArray, length: Int) {
            if (length <= 0) return
            val writable = if (partition.sizeBytes > 0L) {
                minOf(length.toLong(), (partition.sizeBytes - bytesWritten).coerceAtLeast(0L)).toInt()
            } else {
                length
            }
            if (writable > 0) {
                output.write(buf, 0, writable)
                outDigest.update(buf, 0, writable)
                bytesWritten += writable
                onProgress((bytesWritten.toFloat() / totalOutputBytes.toFloat()).coerceIn(0f, 1f))
            }
        }

        suspend fun writeZeros(byteCount: Long) {
            var remaining = byteCount
            while (remaining > 0L) {
                currentCoroutineContext().ensureActive()
                val step = minOf(remaining, zeroBuf.size.toLong()).toInt()
                writeChunk(zeroBuf, step)
                remaining -= step
            }
        }

        var index = 0
        while (index < ops.size) {
            currentCoroutineContext().ensureActive()
            val op = ops[index]
            if (op.type == OP_ZERO || op.type == OP_DISCARD || op.dataLength == 0L) {
                val zeroBytes = op.dstExtents.sumOf { it.numBlocks } * blockSize.toLong()
                writeZeros(zeroBytes)
                index++
                continue
            }

            // Coalesce contiguous blob runs into a single HTTP Range request
            val runStart = op.dataOffset
            var runEnd = op.dataOffset + op.dataLength
            var runLastIndex = index
            while (runLastIndex + 1 < ops.size) {
                val next = ops[runLastIndex + 1]
                if (next.type == OP_ZERO || next.type == OP_DISCARD || next.dataLength <= 0L) break
                if (next.dataOffset != runEnd) break
                if ((next.dataOffset + next.dataLength - runStart) > MAX_COALESCE_RANGE_BYTES) break
                runEnd += next.dataLength
                runLastIndex++
            }

            val coalescedOps = ops.subList(index, runLastIndex + 1)
            val rangeStart = payloadBlobsFileOffset + runStart
            val rangeEnd = payloadBlobsFileOffset + runEnd - 1L

            rangeStreamer(rangeStart, rangeEnd) { rawStream ->
                for (runOp in coalescedOps) {
                    currentCoroutineContext().ensureActive()
                    val opDigest = if (runOp.dataSha256Hex.isNotEmpty()) {
                        MessageDigest.getInstance("SHA-256")
                    } else {
                        null
                    }
                    val bounded = BoundedBlobStream(rawStream, runOp.dataLength, opDigest)
                    val decompressedStream: InputStream = when (runOp.type) {
                        OP_REPLACE -> bounded
                        OP_REPLACE_BZ -> BZip2CompressorInputStream(bounded)
                        OP_REPLACE_XZ -> XZInputStream(bounded)
                        OP_REPLACE_ZSTD -> ZstdInputStreamNoFinalizer(bounded)
                        else -> error("Unsupported payload operation type: ${runOp.type}")
                    }

                    try {
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = decompressedStream.read(ioBuf)
                            if (n == -1) break
                            writeChunk(ioBuf, n)
                        }
                    } finally {
                        if (decompressedStream !== bounded) {
                            runCatching { decompressedStream.close() }
                        }
                    }
                    // Ensure exact alignment before reading the next coalesced op
                    bounded.drainRemaining()
                    if (opDigest != null) {
                        val actualHex = opDigest.digest().toHexLower()
                        require(actualHex.equals(runOp.dataSha256Hex, ignoreCase = true)) {
                            "SHA-256 mismatch on compressed operation for '${partition.partitionName}'."
                        }
                    }
                }
            }
            index = runLastIndex + 1
        }

        output.flush()
        onProgress(1f)
        val outHex = outDigest.digest().toHexLower()
        val verified = partition.sha256Hex.isNotEmpty() && outHex.equals(partition.sha256Hex, ignoreCase = true)
        return PayloadExtractResult(
            bytesWritten = bytesWritten,
            sha256Hex = outHex,
            sha256Verified = verified
        )
    }

    /**
     * Reads at most [limit] bytes from [delegate] without closing [delegate] when [close] is called.
     */
    private class BoundedBlobStream(
        delegate: InputStream,
        private var remaining: Long,
        private val digest: MessageDigest?
    ) : FilterInputStream(delegate) {

        override fun read(): Int {
            if (remaining <= 0L) return -1
            val b = super.read()
            if (b >= 0) {
                remaining--
                digest?.update(b.toByte())
            }
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0L) return -1
            val toRead = minOf(len.toLong(), remaining).toInt()
            val n = super.read(b, off, toRead)
            if (n > 0) {
                remaining -= n
                digest?.update(b, off, n)
            }
            return n
        }

        fun drainRemaining() {
            if (remaining <= 0L) return
            val scratch = ByteArray(4096)
            while (remaining > 0L) {
                val n = read(scratch, 0, minOf(scratch.size.toLong(), remaining).toInt())
                if (n <= 0) break
            }
        }

        override fun close() {
            // Keep underlying coalesced HTTP Range stream open for subsequent operations.
        }
    }

    private class ProtoReader(private val data: ByteArray) {
        private var pos = 0

        fun hasRemaining(): Boolean = pos < data.size

        fun readTag(): Int? {
            if (!hasRemaining()) return null
            return readVarint().toInt()
        }

        fun readVarint(): Long {
            var result = 0L
            var shift = 0
            while (pos < data.size && shift < 64) {
                val b = data[pos++].toInt() and 0xFF
                result = result or ((b and 0x7F).toLong() shl shift)
                if ((b and 0x80) == 0) return result
                shift += 7
            }
            error("Malformed protobuf varint in payload manifest.")
        }

        fun readBytes(): ByteArray {
            val len = readVarint().toInt()
            require(len >= 0 && pos + len <= data.size) { "Malformed length-delimited field in payload manifest." }
            val slice = data.copyOfRange(pos, pos + len)
            pos += len
            return slice
        }

        fun skipField(wireType: Int) {
            when (wireType) {
                0 -> readVarint()
                1 -> {
                    require(pos + 8 <= data.size) { "Unexpected EOF skipping 64-bit field." }
                    pos += 8
                }
                2 -> {
                    val len = readVarint().toInt()
                    require(len >= 0 && pos + len <= data.size) { "Unexpected EOF skipping bytes field." }
                    pos += len
                }
                5 -> {
                    require(pos + 4 <= data.size) { "Unexpected EOF skipping 32-bit field." }
                    pos += 4
                }
                else -> error("Unsupported protobuf wire type: $wireType")
            }
        }
    }

    private fun ByteArray.toHexLower(): String {
        val hex = CharArray(size * 2)
        val alphabet = "0123456789abcdef"
        for (i in indices) {
            val v = this[i].toInt() and 0xFF
            hex[i * 2] = alphabet[v ushr 4]
            hex[i * 2 + 1] = alphabet[v and 0x0F]
        }
        return String(hex)
    }
}
