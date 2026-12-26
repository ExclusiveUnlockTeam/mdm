package com.mdm.agent.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProcessControlHelperTest {

    @Test
    fun `isValidPackageName accepts valid ids and rejects injection`() {
        assertTrue(ProcessControlHelper.isValidPackageName("com.example.app"))
        assertTrue(ProcessControlHelper.isValidPackageName("com.mdm.agent_v2"))
        assertFalse(ProcessControlHelper.isValidPackageName(""))
        assertFalse(ProcessControlHelper.isValidPackageName("single"))
        assertFalse(ProcessControlHelper.isValidPackageName("com.bad;rm -rf /"))
        assertFalse(ProcessControlHelper.isValidPackageName("com.bad app"))
        assertFalse(ProcessControlHelper.isValidPackageName("123.invalid"))
    }

    @Test
    fun `isValidSystemPropertyKey accepts safe keys and rejects injection`() {
        assertTrue(ProcessControlHelper.isValidSystemPropertyKey("ro.boot.selinux"))
        assertTrue(ProcessControlHelper.isValidSystemPropertyKey("ro.build.version.release"))
        assertFalse(ProcessControlHelper.isValidSystemPropertyKey(""))
        assertFalse(ProcessControlHelper.isValidSystemPropertyKey("ro.boot;id"))
        assertFalse(ProcessControlHelper.isValidSystemPropertyKey("ro.boot && echo"))
        assertFalse(ProcessControlHelper.isValidSystemPropertyKey("a".repeat(129)))
    }
}
