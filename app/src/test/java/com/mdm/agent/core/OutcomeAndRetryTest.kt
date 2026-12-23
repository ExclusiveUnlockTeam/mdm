package com.mdm.agent.core

import com.mdm.agent.admin.NetworkPolicyController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class OutcomeAndRetryTest {

    @Test
    fun outcome_preservesTypeSafetyAndBridgesToStatusPair() {
        val ok = Outcome.Success("pkg.demo", "Aplicado")
        assertTrue(ok.isSuccess)
        assertFalse(ok.isFailure)
        assertEquals(true to "Aplicado", ok.toStatusPair())
        assertEquals("pkg.demo", ok.value)

        val err = Outcome.Failure("Sin permisos")
        assertTrue(err.isFailure)
        assertFalse(err.isSuccess)
        assertEquals(false to "Sin permisos", err.toStatusPair())

        assertTrue(Outcome.fromPair(true to "Listo").isSuccess)
        assertTrue(Outcome.fromPair(false to "Error").isFailure)
    }

    @Test
    fun retryPolicy_retriesTransientFailuresAndRecordsBackoffWithoutSleeping() {
        val sleeps = mutableListOf<Long>()
        var attempts = 0
        val value = RetryPolicy.execute(
            maxAttempts = 3,
            shouldRetry = { it is IOException },
            delayMsForAttempt = { attempt, _ -> attempt * 100L },
            sleepFn = { sleeps.add(it) },
        ) {
            attempts++
            if (attempts < 3) throw IOException("transient")
            "ok"
        }
        assertEquals("ok", value)
        assertEquals(3, attempts)
        assertEquals(listOf(100L, 200L), sleeps)
    }

    @Test(expected = IllegalArgumentException::class)
    fun retryPolicy_stopsImmediatelyOnNonRetryableError() {
        var attempts = 0
        RetryPolicy.execute(
            maxAttempts = 3,
            shouldRetry = { it is IOException },
            delayMsForAttempt = { _, _ -> 100L },
            sleepFn = {},
        ) {
            attempts++
            throw IllegalArgumentException("fatal")
        }
    }

    @Test
    fun networkPolicyController_validatesIpv4Strictly() {
        assertTrue(NetworkPolicyController.isValidIpv4("1.1.1.1"))
        assertTrue(NetworkPolicyController.isValidIpv4("94.140.14.14"))
        assertFalse(NetworkPolicyController.isValidIpv4("01.1.1.1"))
        assertFalse(NetworkPolicyController.isValidIpv4("256.1.1.1"))
        assertFalse(NetworkPolicyController.isValidIpv4("dns.quad9.net"))
    }
}
