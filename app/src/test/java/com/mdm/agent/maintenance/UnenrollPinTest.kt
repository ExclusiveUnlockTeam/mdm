package com.mdm.agent.maintenance

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UnenrollPinTest {

    @Test
    fun verifyUnenrollPin_acceptsDefault258013AndRejectsWrongPin() {
        assertTrue(PinVerifier.verifyUnenrollPin("258013", null))
        assertTrue(PinVerifier.verifyUnenrollPin("258013", ""))
        assertFalse(PinVerifier.verifyUnenrollPin("000000", null))
        assertFalse(PinVerifier.verifyUnenrollPin("", null))
    }

    @Test
    fun verifyUnenrollPin_customHashOverridesDefault() {
        val customHash = PinVerifier.hash("987654")
        assertTrue(PinVerifier.verifyUnenrollPin("987654", customHash))
        assertFalse(PinVerifier.verifyUnenrollPin("258013", customHash))
    }

    @Test
    fun isValidNewUnenrollPin_enforcesNumericLengthBetween4And12() {
        assertFalse(PinVerifier.isValidNewUnenrollPin("123"))
        assertFalse(PinVerifier.isValidNewUnenrollPin("12ab"))
        assertFalse(PinVerifier.isValidNewUnenrollPin("1234567890123"))
        assertTrue(PinVerifier.isValidNewUnenrollPin("1234"))
        assertTrue(PinVerifier.isValidNewUnenrollPin("258013"))
        assertTrue(PinVerifier.isValidNewUnenrollPin("123456789012"))
    }
}
