package com.mdm.agent.ota

data class PayloadExtent(
    val startBlock: Long,
    val numBlocks: Long
)

data class PayloadInstallOp(
    val type: Int,
    val dataOffset: Long,
    val dataLength: Long,
    val dstExtents: List<PayloadExtent>,
    val dataSha256Hex: String
)

data class RemotePayloadPartition(
    val partitionName: String,
    val sizeBytes: Long,
    val compressedSizeBytes: Long,
    val sha256Hex: String,
    val operationSummary: String,
    val isDeltaOnly: Boolean,
    val operations: List<PayloadInstallOp>
)

data class RemoteZipEntry(
    val fileName: String,
    val compressedSize: Long,
    val uncompressedSize: Long,
    val localHeaderOffset: Long,
    val compressionMethod: Int
)

data class RemoteArchiveInfo(
    val resolvedUrl: String,
    val archiveSizeBytes: Long,
    val isZip64: Boolean,
    val zipEntryCount: Int,
    val hasPayloadBin: Boolean,
    val payloadDataStartOffset: Long,
    val payloadBlobsOffset: Long,
    val payloadBlockSize: Int,
    val payloadMinorVersion: Int,
    val securityPatchLevel: String,
    val partitionCount: Int
)
