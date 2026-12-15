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
}
