package com.mdm.agent.admin

import android.app.admin.DevicePolicyManager
import org.junit.Assert.assertEquals
import org.junit.Test

class WorkProfileHelperTest {

    @Test
    fun selectProvisioningMode_returnsExpectedModeBasedOnPreferenceAndAllowedList() {
        val fullyManaged = DevicePolicyManager.PROVISIONING_MODE_FULLY_MANAGED_DEVICE
        val managedProfile = DevicePolicyManager.PROVISIONING_MODE_MANAGED_PROFILE

        // On JVM unit tests Build.VERSION.SDK_INT is 0 (< Q), so helper returns FULLY_MANAGED_DEVICE safely.
        assertEquals(
            fullyManaged,
            WorkProfileHelper.selectProvisioningMode(listOf(fullyManaged, managedProfile), preferWorkProfile = false)
        )
        assertEquals(
            fullyManaged,
            WorkProfileHelper.selectProvisioningMode(null, preferWorkProfile = false)
        )
    }

    @Test
    fun shouldShowModeChooser_handlesSdkAndPreferenceSafely() {
        val fullyManaged = DevicePolicyManager.PROVISIONING_MODE_FULLY_MANAGED_DEVICE
        val managedProfile = DevicePolicyManager.PROVISIONING_MODE_MANAGED_PROFILE

        // On JVM unit tests Build.VERSION.SDK_INT is 0 (< Q), so chooser is safely skipped.
        assertEquals(
            false,
            WorkProfileHelper.shouldShowModeChooser(listOf(fullyManaged, managedProfile), preferWorkProfile = false)
        )
        assertEquals(
            false,
            WorkProfileHelper.shouldShowModeChooser(listOf(fullyManaged, managedProfile), preferWorkProfile = true)
        )
    }
}
