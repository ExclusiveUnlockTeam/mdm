package com.mdm.agent.enrollment

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnrollmentValidationTest {

    @Test
    fun isValidEnrollmentToken_acceptsOnlySixDigits() {
        assertTrue(EnrollmentManager.isValidEnrollmentToken("123456"))
        assertTrue(EnrollmentManager.isValidEnrollmentToken(" 004291 "))

        assertFalse(EnrollmentManager.isValidEnrollmentToken(""))
        assertFalse(EnrollmentManager.isValidEnrollmentToken("12345"))
        assertFalse(EnrollmentManager.isValidEnrollmentToken("1234567"))
        assertFalse(EnrollmentManager.isValidEnrollmentToken("12a456"))
        assertFalse(EnrollmentManager.isValidEnrollmentToken("12-456"))
    }

    @Test
    fun isValidProvisioningToken_acceptsSixDigitsOrLongTokens() {
        assertTrue(EnrollmentManager.isValidProvisioningToken("123456"))
        assertTrue(EnrollmentManager.isValidProvisioningToken("abcDEF_1234-567890"))
        assertFalse(EnrollmentManager.isValidProvisioningToken("short_tok"))
        assertFalse(EnrollmentManager.isValidProvisioningToken("invalid token!@#"))

        assertTrue(EnrollmentManager.isValidCredential("123456", fromProvisioning = false))
        assertFalse(EnrollmentManager.isValidCredential("abcDEF_1234-567890", fromProvisioning = false))
        assertTrue(EnrollmentManager.isValidCredential("abcDEF_1234-567890", fromProvisioning = true))
    }

    @Test
    fun defaultServerUrl_matchesExclusiveUnlockAndEnforcesHttpsForRemoteHosts() {
        assertEquals(
            "https://exclusiveunlock.xyz",
            EnrollmentManager.normalizeServerUrl(EnrollmentManager.DEFAULT_SERVER_URL)
        )
        assertNull(EnrollmentManager.normalizeServerUrl("http://exclusiveunlock.xyz"))
        assertEquals("http://localhost:8080", EnrollmentManager.normalizeServerUrl("http://localhost:8080/"))
        assertEquals("http://127.0.0.1:8000", EnrollmentManager.normalizeServerUrl("http://127.0.0.1:8000"))
    }
}
