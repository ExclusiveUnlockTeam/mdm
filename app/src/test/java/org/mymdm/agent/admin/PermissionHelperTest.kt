package com.mdm.agent.admin

import android.Manifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionHelperTest {

    @Test
    fun foregroundRuntimePermissions_doesNotBundleBackgroundLocationAndIncludesCorePermissions() {
        val fg = PermissionHelper.foregroundRuntimePermissions()
        assertTrue(Manifest.permission.ACCESS_COARSE_LOCATION in fg)
        assertTrue(Manifest.permission.ACCESS_FINE_LOCATION in fg)
        assertTrue(Manifest.permission.READ_PHONE_STATE in fg)
        assertFalse(Manifest.permission.ACCESS_BACKGROUND_LOCATION in fg)
    }

    @Test
    fun pendingStepsForBatch_manualMode_includesAllStepsInUnifiedOrder() {
        val steps = PermissionHelper.pendingStepsForBatch(
            isDeviceOwner = false,
            supportsBackgroundLocation = true,
            foregroundRuntimeGranted = false,
            backgroundLocationGranted = false,
            vpnPrepared = false,
            installPackagesGranted = false,
            accessibilityGranted = false
        )

        assertEquals(
            listOf(
                PermissionStep.FOREGROUND_RUNTIME,
                PermissionStep.BACKGROUND_LOCATION,
                PermissionStep.VPN,
                PermissionStep.INSTALL_PACKAGES,
                PermissionStep.ACCESSIBILITY
            ),
            steps
        )
    }

    @Test
    fun pendingStepsForBatch_deviceOwner_skipsRuntimePermissions() {
        val steps = PermissionHelper.pendingStepsForBatch(
            isDeviceOwner = true,
            supportsBackgroundLocation = true,
            foregroundRuntimeGranted = false,
            backgroundLocationGranted = false,
            vpnPrepared = false,
            installPackagesGranted = false,
            accessibilityGranted = false
        )

        assertEquals(
            listOf(
                PermissionStep.VPN,
                PermissionStep.INSTALL_PACKAGES,
                PermissionStep.ACCESSIBILITY
            ),
            steps
        )
    }

    @Test
    fun pendingStepsForBatch_omitsAlreadyGrantedItems() {
        val steps = PermissionHelper.pendingStepsForBatch(
            isDeviceOwner = false,
            supportsBackgroundLocation = true,
            foregroundRuntimeGranted = true,
            backgroundLocationGranted = true,
            vpnPrepared = true,
            installPackagesGranted = false,
            accessibilityGranted = true
        )

        assertEquals(listOf(PermissionStep.INSTALL_PACKAGES), steps)
    }
}
