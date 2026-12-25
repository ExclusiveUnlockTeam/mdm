package com.mdm.agent.enrollment

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnrollmentValidationTest {

    @Test
    fun isValidEnrollmentToken_acceptsOnlyTwelveAlphanumericChars() {
        assertTrue(EnrollmentManager.isValidEnrollmentToken("A1B2C3D4E5F6"))
        assertTrue(EnrollmentManager.isValidEnrollmentToken(" 1234567890ab "))

        assertFalse(EnrollmentManager.isValidEnrollmentToken(""))
        assertFalse(EnrollmentManager.isValidEnrollmentToken("123456"))
        assertFalse(EnrollmentManager.isValidEnrollmentToken("A1B2C3D4E5F"))
        assertFalse(EnrollmentManager.isValidEnrollmentToken("A1B2C3D4E5F67"))
        assertFalse(EnrollmentManager.isValidEnrollmentToken("A1B2C3-4E5F6"))
        assertFalse(EnrollmentManager.isValidEnrollmentToken("A1B2C3 4E5F6"))
    }

    @Test
    fun normalizeLicenseCode_filtersNonAlphanumericUppercasesAndCapsLength() {
        assertEquals("A1B2C3D4E5F6", EnrollmentManager.normalizeLicenseCode("a1b2-c3d4 e5f6789"))
        assertEquals("XYZ987", EnrollmentManager.normalizeLicenseCode("xyz!@#987"))
    }

    @Test
    fun isValidProvisioningToken_acceptsTwelveAlphanumericOrLongTokens() {
        assertTrue(EnrollmentManager.isValidProvisioningToken("A1B2C3D4E5F6"))
        assertTrue(EnrollmentManager.isValidProvisioningToken("abcDEF_1234-567890"))
        assertFalse(EnrollmentManager.isValidProvisioningToken("short_tok"))
        assertFalse(EnrollmentManager.isValidProvisioningToken("invalid token!@#"))

        assertTrue(EnrollmentManager.isValidCredential("A1B2C3D4E5F6", fromProvisioning = false))
        assertFalse(EnrollmentManager.isValidCredential("123456", fromProvisioning = false))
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

        // Release enforcement (allowCustomHost = false)
        assertEquals(
            "https://exclusiveunlock.xyz",
            EnrollmentManager.normalizeServerUrl("https://exclusiveunlock.xyz/", allowCustomHost = false)
        )
        assertEquals(
            "https://api.exclusiveunlock.xyz",
            EnrollmentManager.normalizeServerUrl("https://api.exclusiveunlock.xyz", allowCustomHost = false)
        )
        assertNull(EnrollmentManager.normalizeServerUrl("https://evil.example.com", allowCustomHost = false))
        assertNull(EnrollmentManager.normalizeServerUrl("https://notexclusiveunlock.xyz", allowCustomHost = false))
        assertNull(EnrollmentManager.normalizeServerUrl("http://localhost:8080", allowCustomHost = false))
        assertNull(EnrollmentManager.normalizeServerUrl("https://user:pass@exclusiveunlock.xyz", allowCustomHost = false))
    }

    @Test
    fun isFatalEnrollmentRejection_distinguishesClientRejectionsFromTransientFailures() {
        assertTrue(EnrollmentManager.isFatalEnrollmentRejection(com.mdm.agent.api.ServerHttpException(401, "Token inválido")))
        assertTrue(EnrollmentManager.isFatalEnrollmentRejection(com.mdm.agent.api.ServerHttpException(403, "IMEI no coincide")))
        assertTrue(EnrollmentManager.isFatalEnrollmentRejection(com.mdm.agent.api.ServerHttpException(404, "Dispositivo no registrado")))
        assertTrue(EnrollmentManager.isFatalEnrollmentRejection(com.mdm.agent.api.ServerHttpException(422, "Token expirado")))
        assertTrue(EnrollmentManager.isFatalEnrollmentRejection(IllegalArgumentException("Token inválido")))

        assertFalse(EnrollmentManager.isFatalEnrollmentRejection(com.mdm.agent.api.ServerHttpException(500, "Error interno")))
        assertFalse(EnrollmentManager.isFatalEnrollmentRejection(com.mdm.agent.api.ServerHttpException(503, "Servicio no disponible")))
        assertFalse(EnrollmentManager.isFatalEnrollmentRejection(java.io.IOException("Timeout de red")))
    }

    @Test
    fun shouldRequireManualCodeGate_promptsOnlyOnceForManualUnprovisionedInstalls() {
        // Manual install, no QR, no ADB Device Owner, not yet unlocked -> MUST show gate
        assertTrue(
            EnrollmentManager.shouldRequireManualCodeGate(
                isDeviceOwner = false,
                hasEnrollment = false,
                hasQrProvisioningExtras = false,
                isManualCodeUnlocked = false,
                enrolledViaQr = false
            )
        )
        // Already unlocked once -> skip gate
        assertFalse(
            EnrollmentManager.shouldRequireManualCodeGate(
                isDeviceOwner = false,
                hasEnrollment = false,
                hasQrProvisioningExtras = false,
                isManualCodeUnlocked = true
            )
        )
        // Assigned via ADB (Device Owner) -> skip gate
        assertFalse(
            EnrollmentManager.shouldRequireManualCodeGate(
                isDeviceOwner = true,
                hasEnrollment = false,
                hasQrProvisioningExtras = false,
                isManualCodeUnlocked = false
            )
        )
        // Provisioned via QR -> skip gate
        assertFalse(
            EnrollmentManager.shouldRequireManualCodeGate(
                isDeviceOwner = false,
                hasEnrollment = false,
                hasQrProvisioningExtras = true,
                isManualCodeUnlocked = false
            )
        )
        // Already enrolled -> skip gate
        assertFalse(
            EnrollmentManager.shouldRequireManualCodeGate(
                isDeviceOwner = false,
                hasEnrollment = true,
                hasQrProvisioningExtras = false,
                isManualCodeUnlocked = false
            )
        )
    }
}
