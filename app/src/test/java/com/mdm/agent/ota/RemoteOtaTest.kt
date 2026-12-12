package com.mdm.agent.ota

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

class RemoteOtaTest {

    @Test
    fun parseHeader_validCrAuV2_parsesOffsets() {
        val header = ByteBuffer.allocate(RemotePayloadParser.HEADER_BYTES)
            .order(ByteOrder.BIG_ENDIAN)
            .put("CrAU".toByteArray(Charsets.US_ASCII))
            .putLong(2L)
            .putLong(512L)
            .putInt(128)
            .array()

        assertTrue(RemotePayloadParser.isCrAuHeader(header))
        val parsed = RemotePayloadParser.parseHeader(header)
        assertEquals(2L, parsed.formatVersion)
        assertEquals(512L, parsed.manifestSize)
        assertEquals(128L, parsed.metadataSignatureSize)
        assertEquals(24L + 512L + 128L, parsed.blobsOffsetInPayload)
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseHeader_invalidMagic_throws() {
        val bad = ByteArray(24) { 0x41 }
        assertFalse(RemotePayloadParser.isCrAuHeader(bad))
        RemotePayloadParser.parseHeader(bad)
    }

    @Test
    fun parseManifest_sortsBootFirstAndDetectsCodecsAndDelta() {
        val zstdOp = protoMessage {
            writeVarintField(1, RemotePayloadParser.OP_REPLACE_ZSTD.toLong())
            writeVarintField(2, 0L)
            writeVarintField(3, 1024L)
            writeBytesField(6, protoMessage {
                writeVarintField(1, 0L)
                writeVarintField(2, 2L)
            })
        }
        val deltaOp = protoMessage {
            writeVarintField(1, RemotePayloadParser.OP_SOURCE_BSDIFF.toLong())
            writeVarintField(2, 1024L)
            writeVarintField(3, 256L)
        }
        val sysPart = protoMessage {
            writeBytesField(1, "system".toByteArray(Charsets.UTF_8))
            writeBytesField(7, protoMessage { writeVarintField(1, 8192L) })
            writeBytesField(8, deltaOp)
        }
        val initBootPart = protoMessage {
            writeBytesField(1, "init_boot".toByteArray(Charsets.UTF_8))
            writeBytesField(7, protoMessage { writeVarintField(1, 8192L) })
            writeBytesField(8, zstdOp)
        }

        val manifestBytes = protoMessage {
            writeVarintField(3, 4096L)
            writeVarintField(12, 0L)
            writeBytesField(13, sysPart)
            writeBytesField(13, initBootPart)
            writeBytesField(18, "2026-10-05".toByteArray(Charsets.UTF_8))
        }

        val parsed = RemotePayloadParser.parseManifest(manifestBytes)
        assertEquals(4096, parsed.blockSize)
        assertEquals(0, parsed.minorVersion)
        assertEquals("2026-10-05", parsed.securityPatchLevel)
        assertEquals(2, parsed.partitions.size)
        // init_boot prioritized ahead of system
        assertEquals("init_boot", parsed.partitions[0].partitionName)
        assertFalse(parsed.partitions[0].isDeltaOnly)
        assertTrue(parsed.partitions[0].operationSummary.startsWith("ZSTD"))

        assertEquals("system", parsed.partitions[1].partitionName)
        assertTrue(parsed.partitions[1].isDeltaOnly)
        assertTrue(parsed.partitions[1].operationSummary.startsWith("DELTA"))
    }

    @Test
    fun extractPartition_coalescesContiguousReplaceAndHandlesZeroOpsWithSha256() = runBlocking {
        val partA = ByteArray(4096) { 0x11 }
        val partB = ByteArray(4096) { 0x22 }
        val partZero = ByteArray(4096) { 0x00 }
        val expectedOutput = partA + partB + partZero
        val expectedSha = sha256Hex(expectedOutput)

        // Blob region contains partA immediately followed by partB
        val blobOffset = 100L
        val blobBytes = partA + partB

        val partition = RemotePayloadPartition(
            partitionName = "boot",
            sizeBytes = expectedOutput.size.toLong(),
            compressedSizeBytes = blobBytes.size.toLong(),
            sha256Hex = expectedSha,
            operationSummary = "RAW · 3 ops",
            isDeltaOnly = false,
            operations = listOf(
                PayloadInstallOp(
                    type = RemotePayloadParser.OP_REPLACE,
                    dataOffset = 0L,
                    dataLength = 4096L,
                    dstExtents = listOf(PayloadExtent(0L, 1L)),
                    dataSha256Hex = sha256Hex(partA)
                ),
                PayloadInstallOp(
                    type = RemotePayloadParser.OP_REPLACE,
                    dataOffset = 4096L,
                    dataLength = 4096L,
                    dstExtents = listOf(PayloadExtent(1L, 1L)),
                    dataSha256Hex = sha256Hex(partB)
                ),
                PayloadInstallOp(
                    type = RemotePayloadParser.OP_ZERO,
                    dataOffset = 0L,
                    dataLength = 0L,
                    dstExtents = listOf(PayloadExtent(2L, 1L)),
                    dataSha256Hex = ""
                )
            )
        )

        var rangeCalls = 0
        val out = ByteArrayOutputStream()
        val result = RemotePayloadParser.extractPartition(
            partition = partition,
            blockSize = 4096,
            payloadBlobsFileOffset = blobOffset,
            output = out
        ) { start, end, block ->
            rangeCalls++
            val relStart = (start - blobOffset).toInt()
            val relEnd = (end - blobOffset).toInt()
            val slice = blobBytes.copyOfRange(relStart, relEnd + 1)
            block(ByteArrayInputStream(slice))
        }

        // Contiguous ops should coalesce into 1 range call
        assertEquals(1, rangeCalls)
        assertEquals(expectedOutput.size.toLong(), result.bytesWritten)
        assertTrue(result.sha256Verified)
        assertEquals(expectedSha, result.sha256Hex)
        assertArrayEquals(expectedOutput, out.toByteArray())
    }

    @Test
    fun zipParsing_decodesStandardAndZip64CentralDirectoryAndEocd() {
        val dirEntry = buildCentralDirEntry("images/", 0, 0L, 0L, 0L)
        val regularEntry = buildCentralDirEntry("payload.bin", 0, 1234L, 1234L, 512L)
        val zip64Offset = 5_000_000_000L
        val zip64Size = 4_500_000_000L
        val zip64Entry = buildCentralDirEntry(
            name = "super.img",
            method = 8,
            compSize = 0xFFFFFFFFL,
            uncompSize = 0xFFFFFFFFL,
            localOffset = 0xFFFFFFFFL,
            zip64Extra = Triple(zip64Size, zip64Size, zip64Offset)
        )

        val entries = RemoteZipExtractor.parseCentralDirectoryBytes(dirEntry + regularEntry + zip64Entry)
        assertEquals(2, entries.size)
        assertEquals("payload.bin", entries[0].fileName)
        assertEquals(1234L, entries[0].uncompressedSize)
        assertEquals("super.img", entries[1].fileName)
        assertEquals(8, entries[1].compressionMethod)
        assertEquals(zip64Size, entries[1].uncompressedSize)
        assertEquals(zip64Offset, entries[1].localHeaderOffset)

        val tail = ByteArray(40)
        ByteBuffer.wrap(tail, 12, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(0x06054b50)
        assertEquals(12, RemoteZipExtractor.findEocdOffsetInTail(tail))
    }

    private fun buildCentralDirEntry(
        name: String,
        method: Int,
        compSize: Long,
        uncompSize: Long,
        localOffset: Long,
        zip64Extra: Triple<Long, Long, Long>? = null
    ): ByteArray {
        val nameBytes = name.toByteArray(Charsets.UTF_8)
        val extraBytes = if (zip64Extra != null) {
            ByteBuffer.allocate(28).order(ByteOrder.LITTLE_ENDIAN)
                .putShort(0x0001.toShort())
                .putShort(24.toShort())
                .putLong(zip64Extra.first)
                .putLong(zip64Extra.second)
                .putLong(zip64Extra.third)
                .array()
        } else {
            ByteArray(0)
        }
        val buf = ByteBuffer.allocate(46 + nameBytes.size + extraBytes.size).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(0x02014b50)
        buf.putShort(0) // version made by
        buf.putShort(20) // version needed
        buf.putShort(0) // flags
        buf.putShort(method.toShort())
        buf.putShort(0) // time
        buf.putShort(0) // date
        buf.putInt(0) // crc32
        buf.putInt(compSize.toInt())
        buf.putInt(uncompSize.toInt())
        buf.putShort(nameBytes.size.toShort())
        buf.putShort(extraBytes.size.toShort())
        buf.putShort(0) // comment len
        buf.putShort(0) // disk start
        buf.putShort(0) // int attr
        buf.putInt(0) // ext attr
        buf.putInt(localOffset.toInt())
        buf.put(nameBytes)
        buf.put(extraBytes)
        return buf.array()
    }

    private fun sha256Hex(bytes: ByteArray): String {
        return MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }

    private class ProtoBuilder {
        private val out = ByteArrayOutputStream()

        fun writeVarintField(field: Int, value: Long) {
            writeVarint(((field shl 3) or 0).toLong())
            writeVarint(value)
        }

        fun writeBytesField(field: Int, bytes: ByteArray) {
            writeVarint(((field shl 3) or 2).toLong())
            writeVarint(bytes.size.toLong())
            out.write(bytes)
        }

        private fun writeVarint(v: Long) {
            var rem = v
            while (true) {
                if ((rem and 0x7FL.inv()) == 0L) {
                    out.write(rem.toInt())
                    return
                }
                out.write(((rem.toInt() and 0x7F) or 0x80))
                rem = rem ushr 7
            }
        }

        fun toByteArray(): ByteArray = out.toByteArray()
    }

    private fun protoMessage(block: ProtoBuilder.() -> Unit): ByteArray =
        ProtoBuilder().apply(block).toByteArray()
}
