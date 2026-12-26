package com.mdm.proto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * Shared JSON configuration for wire contracts across MDM modules.
 */
object ProtocolJson {
    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }
}

@Serializable
data class CapabilityMatrix(
    @SerialName("sdk_int") val sdkInt: Int,
    @SerialName("device_owner") val deviceOwner: Boolean = false,
    @SerialName("profile_owner") val profileOwner: Boolean = false,
    @SerialName("manufacturer") val manufacturer: String = "",
    @SerialName("model") val model: String = "",
    @SerialName("features") val features: Set<String> = emptySet(),
)

@Serializable
data class CommandEnvelope(
    @SerialName("id") val id: String,
    @SerialName("type") val type: String,
    @SerialName("payload") val payload: JsonObject = JsonObject(emptyMap()),
    @SerialName("issued_at_ms") val issuedAtMs: Long = 0L,
)

@Serializable
data class CommandResult(
    @SerialName("id") val id: String,
    @SerialName("status") val status: String,
    @SerialName("message") val message: String = "",
    @SerialName("output") val output: JsonObject = JsonObject(emptyMap()),
) {
    companion object {
        const val STATUS_SUCCESS = "success"
        const val STATUS_FAILED = "failed"
        const val STATUS_UNSUPPORTED = "unsupported"
    }
}
