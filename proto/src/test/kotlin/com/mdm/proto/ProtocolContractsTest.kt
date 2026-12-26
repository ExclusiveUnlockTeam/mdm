package com.mdm.proto

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Test

class ProtocolContractsTest {

    @Test
    fun `round trips CapabilityMatrix and CommandEnvelope`() {
        val matrix = CapabilityMatrix(
            sdkInt = 35,
            deviceOwner = true,
            manufacturer = "Google",
            model = "Pixel",
            features = setOf("wifi_modern", "lock_task"),
        )
        val encodedMatrix = ProtocolJson.json.encodeToString(matrix)
        assertEquals(matrix, ProtocolJson.json.decodeFromString<CapabilityMatrix>(encodedMatrix))

        val envelope = CommandEnvelope(
            id = "cmd-1",
            type = "sync",
            payload = buildJsonObject { put("force", true) },
            issuedAtMs = 1234L,
        )
        val encodedEnvelope = ProtocolJson.json.encodeToString(envelope)
        assertEquals(envelope, ProtocolJson.json.decodeFromString<CommandEnvelope>(encodedEnvelope))
    }

    @Test
    fun `CommandResult ignores unknown wire fields`() {
        val decoded = ProtocolJson.json.decodeFromString<CommandResult>(
            """{"id":"c1","status":"success","message":"ok","extra_server_field":42}"""
        )
        assertEquals("c1", decoded.id)
        assertEquals(CommandResult.STATUS_SUCCESS, decoded.status)
        assertEquals("ok", decoded.message)
    }
}
