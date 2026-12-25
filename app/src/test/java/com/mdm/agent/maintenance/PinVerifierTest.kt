package com.mdm.agent.maintenance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinVerifierTest {
    // Generated with PHP hash_pbkdf2, matching the server's encoding.
    private val encoded = "pbkdf2-sha256:600000:MDEyMzQ1Njc4OWFiY2RlZg==:/V4olk4XJPnStEnsMtkTKlqWuFbI9fA58YIKQGlFNKk="

    @Test fun verifiesServerPin() {
        assertTrue(PinVerifier.verify("123456", encoded))
        assertFalse(PinVerifier.verify("654321", encoded))
    }

    @Test fun rejectsMalformedOrUnsupportedHashes() {
        assertFalse(PinVerifier.verify("123456", "pbkdf2-sha256:600000:invalid:invalid"))
        assertFalse(PinVerifier.verify("123456", encoded.replace(":600000:", ":999999999:")))
        assertFalse(PinVerifier.verify("123456", "unsupported"))
        assertFalse(PinVerifier.verify("123456", "sha256:8d969eef6ecad3c29a3a629280e686cf0c3f5d5a86aff3ca12020c923adc6c92"))
    }

    @Test fun pinAttemptPolicy_locksAfterFiveFailuresAndClearsAfterCooldown() {
        var state = PinAttemptState()
        repeat(4) { idx ->
            state = PinAttemptPolicy.recordFailure(state, nowMs = 1_000L + idx)
            assertFalse(state.isLocked(nowMs = 1_000L + idx))
        }
        assertEquals(1, state.remainingAttemptsBeforeLock())

        state = PinAttemptPolicy.recordFailure(state, nowMs = 2_000L)
        assertTrue(state.isLocked(nowMs = 2_000L))
        assertEquals(0, state.remainingAttemptsBeforeLock())
        assertTrue(state.isLocked(nowMs = 2_000L + PinAttemptPolicy.LOCKOUT_DURATION_MS - 1L))
        assertFalse(state.isLocked(nowMs = 2_000L + PinAttemptPolicy.LOCKOUT_DURATION_MS))
        assertEquals("5 minutos", PinAttemptPolicy.formatRemainingTime(PinAttemptPolicy.LOCKOUT_DURATION_MS))
    }
}
