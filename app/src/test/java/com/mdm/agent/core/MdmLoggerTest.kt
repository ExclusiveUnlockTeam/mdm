package com.mdm.agent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MdmLoggerTest {

    @Test
    fun `redact masks bearer token`() {
        val raw = "Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.abc-123_def=="
        val sanitized = MdmLogger.redact(raw)
        assertFalse(sanitized.contains("eyJhbGciOi"))
        assertTrue(sanitized.contains("Bearer [REDACTED]"))
    }

    @Test
    fun `redact masks json secret fields`() {
        val raw = """{"device_token":"tok_super_secret","enrollment_token":"enr_999","admin_pin_hash":"pbkdf2:1","revision":2}"""
        val sanitized = MdmLogger.redact(raw)
        assertFalse(sanitized.contains("tok_super_secret"))
        assertFalse(sanitized.contains("enr_999"))
        assertFalse(sanitized.contains("pbkdf2:1"))
        assertTrue(sanitized.contains(""""device_token":"[REDACTED]""""))
        assertTrue(sanitized.contains(""""enrollment_token":"[REDACTED]""""))
        assertTrue(sanitized.contains(""""admin_pin_hash":"[REDACTED]""""))
        assertTrue(sanitized.contains(""""revision":2"""))
    }

    @Test
    fun `redact masks key value secrets and keeps harmless messages`() {
        val raw = "enroll failed token=abc123 pin=4321 api_key=key999"
        val sanitized = MdmLogger.redact(raw)
        assertFalse(sanitized.contains("abc123"))
        assertFalse(sanitized.contains("4321"))
        assertFalse(sanitized.contains("key999"))
        assertTrue(sanitized.contains("token=[REDACTED]"))
        assertTrue(sanitized.contains("pin=[REDACTED]"))
        assertTrue(sanitized.contains("api_key=[REDACTED]"))

        val clean = "policy applied revision=5 kiosk=true"
        assertEquals(clean, MdmLogger.redact(clean))
    }
}
