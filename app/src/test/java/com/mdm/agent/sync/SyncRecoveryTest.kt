package com.mdm.agent.sync

import com.mdm.agent.api.MyMDMApi
import com.mdm.agent.api.ServerHttpException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncRecoveryTest {

    @Test
    fun sendHeartbeatWithFallback_retriesMinimalMetricsOnServer500() {
        val attempts = mutableListOf<String>()
        val result = DeviceSyncManager.sendHeartbeatWithFallback(
            send = { payload ->
                attempts.add(payload)
                if (payload == "full") {
                    throw ServerHttpException(500, "Error interno del servidor (HTTP 500).")
                }
                "ok"
            },
            fullMetrics = "full",
            minimalMetrics = "minimal",
        )

        assertEquals("ok", result)
        assertEquals(listOf("full", "minimal"), attempts)
    }

    @Test
    fun sendHeartbeatWithFallback_returnsNullForPolicyFallbackWhenMinimalAlso500() {
        val result = DeviceSyncManager.sendHeartbeatWithFallback(
            send = {
                throw ServerHttpException(500, "Error interno del servidor (HTTP 500).")
            },
            fullMetrics = "full",
            minimalMetrics = "minimal",
        )

        assertNull(result)
    }

    @Test(expected = ServerHttpException::class)
    fun sendHeartbeatWithFallback_rethrowsAuth401WithoutMasking() {
        DeviceSyncManager.sendHeartbeatWithFallback(
            send = {
                throw ServerHttpException(401, "Credencial o token no autorizado (HTTP 401).")
            },
            fullMetrics = "full",
            minimalMetrics = "minimal",
        )
    }

    @Test
    fun hasOrganizationChanged_ignoresNullOrBlankOrganizationName() {
        assertFalse(DeviceSyncManager.hasOrganizationChanged(null as String?, ""))
        assertFalse(DeviceSyncManager.hasOrganizationChanged("null", ""))
        assertFalse(DeviceSyncManager.hasOrganizationChanged("   ", "Acme"))
        assertFalse(DeviceSyncManager.hasOrganizationChanged("Acme", "Acme"))
        assertTrue(DeviceSyncManager.hasOrganizationChanged("Nueva Org", "Acme"))
    }

    @Test
    fun isRetryableServerStatus_matches5xxAndRateLimitOrTimeoutOnly() {
        assertTrue(MyMDMApi.isRetryableServerStatus(408))
        assertTrue(MyMDMApi.isRetryableServerStatus(429))
        assertTrue(MyMDMApi.isRetryableServerStatus(500))
        assertTrue(MyMDMApi.isRetryableServerStatus(502))
        assertTrue(MyMDMApi.isRetryableServerStatus(503))
        assertTrue(MyMDMApi.isRetryableServerStatus(504))
        assertFalse(MyMDMApi.isRetryableServerStatus(401))
        assertFalse(MyMDMApi.isRetryableServerStatus(422))
    }

    @Test
    fun hasRevisionChanged_detectsServerRevisionMismatch() {
        assertTrue(DeviceSyncManager.hasRevisionChanged(1, null))
        assertTrue(DeviceSyncManager.hasRevisionChanged(3, 2))
        assertFalse(DeviceSyncManager.hasRevisionChanged(2, 2))
        assertFalse(DeviceSyncManager.hasRevisionChanged(0, 2))
    }

    @Test
    fun normalizeImei_acceptsStrictFifteenDigitsOnly() {
        assertEquals("356938035643809", DeviceTelemetry.normalizeImei("356938035643809"))
        assertEquals("356938035643809", DeviceTelemetry.normalizeImei(" 356938-035643-809 "))
        assertNull(DeviceTelemetry.normalizeImei("12345678901234"))
        assertNull(DeviceTelemetry.normalizeImei("1234567890123456"))
        assertNull(DeviceTelemetry.normalizeImei(null))
    }

    @Test
    fun compactDistinctImeis_promotesFirstValidAndRemovesDuplicates() {
        assertEquals(
            "356938035643809" to null,
            DeviceTelemetry.compactDistinctImeis(listOf(null, "invalid", "356938035643809", "356938-035643-809"))
        )
        assertEquals(
            "356938035643809" to "356938035643817",
            DeviceTelemetry.compactDistinctImeis(listOf("356938035643809", "356938035643817", "356938035643825"))
        )
        assertEquals(
            null to null,
            DeviceTelemetry.compactDistinctImeis(listOf(null, "", "12345"))
        )
    }

    @Test
    fun heartbeatResolvers_matchLaravelDeviceApiControllerAndLegacyShapes() {
        assertEquals("42", DeviceSyncManager.resolveResetId("42", null))
        assertEquals("rst-9", DeviceSyncManager.resolveResetId(null, "rst-9"))
        assertEquals("42", DeviceSyncManager.resolveResetId("42", "rst-9"))
        assertNull(DeviceSyncManager.resolveResetId("null", " "))

        assertEquals(7, DeviceSyncManager.resolveServerPolicyRevision(7, 5, 1))
        assertEquals(5, DeviceSyncManager.resolveServerPolicyRevision(null, 5, 1))
        assertEquals(1, DeviceSyncManager.resolveServerPolicyRevision(null, null, 1))
    }
}
