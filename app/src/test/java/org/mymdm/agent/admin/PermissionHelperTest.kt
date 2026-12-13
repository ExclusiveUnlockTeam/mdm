package com.mdm.agent.admin

import android.Manifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionHelperTest {

    @Test
    fun foregroundRuntimePermissions_excludesNearbyWifiUnlessNetworkActivated() {
        val defaultFg = PermissionHelper.foregroundRuntimePermissions()
        assertTrue(Manifest.permission.ACCESS_COARSE_LOCATION in defaultFg)
        assertTrue(Manifest.permission.ACCESS_FINE_LOCATION in defaultFg)
        assertTrue(Manifest.permission.READ_PHONE_STATE in defaultFg)
        assertFalse(Manifest.permission.ACCESS_BACKGROUND_LOCATION in defaultFg)
        assertFalse(Manifest.permission.NEARBY_WIFI_DEVICES in defaultFg)
        assertFalse(Manifest.permission.POST_NOTIFICATIONS in defaultFg)

        val networkFg = PermissionHelper.foregroundRuntimePermissions(includeNetwork = true)
        assertTrue(Manifest.permission.ACCESS_COARSE_LOCATION in networkFg)
        assertTrue(Manifest.permission.ACCESS_FINE_LOCATION in networkFg)
        assertTrue(Manifest.permission.READ_PHONE_STATE in networkFg)
        assertFalse(Manifest.permission.POST_NOTIFICATIONS in networkFg)
    }

    @Test
    fun pendingStepsForBatch_manualMode_omitsVpnUntilOptionActivated() {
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
                PermissionStep.INSTALL_PACKAGES,
                PermissionStep.ACCESSIBILITY
            ),
            steps
        )
    }

    @Test
    fun pendingStepsForBatch_includesVpnOnlyWhenActivated() {
        val steps = PermissionHelper.pendingStepsForBatch(
            isDeviceOwner = false,
            supportsBackgroundLocation = true,
            foregroundRuntimeGranted = true,
            backgroundLocationGranted = true,
            vpnPrepared = false,
            installPackagesGranted = true,
            accessibilityGranted = true,
            includeVpn = true
        )

        assertEquals(listOf(PermissionStep.VPN), steps)
    }

    @Test
    fun pendingStepsForBatch_deviceOwner_skipsRuntimePermissionsAndVpnByDefault() {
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

    @Test
    fun pendingStepsForBatch_includesBatteryUnrestrictedUntilGranted() {
        val steps = PermissionHelper.pendingStepsForBatch(
            isDeviceOwner = true,
            supportsBackgroundLocation = true,
            foregroundRuntimeGranted = true,
            backgroundLocationGranted = true,
            batteryUnrestrictedGranted = false,
            vpnPrepared = false,
            installPackagesGranted = true,
            accessibilityGranted = true
        )

        assertEquals(listOf(PermissionStep.BATTERY_UNRESTRICTED), steps)
    }
}
