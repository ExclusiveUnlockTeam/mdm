package org.mymdm.agent.admin

import com.mdm.agent.admin.AntiResetPackagePolicy
import com.mdm.agent.admin.AntiResetVerificationPolicy
import com.mdm.agent.admin.PackageInspectionInput
import com.mdm.agent.admin.ResetThreatReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AntiResetPackagePolicyTest {

    @Test
    fun `blocks retail demo, reset permissions, rival admins, and reset signatures`() {
        val ownPkg = "com.mdm.agent"

        val demoThreat = AntiResetPackagePolicy.inspect(
            PackageInspectionInput(
                packageName = "com.samsung.android.retaildemo",
                label = "Retail Demo",
                isSystemApp = true,
                requestedPermissions = emptySet(),
                isActiveDeviceAdmin = false,
                hasDeviceAdminReceiver = false
            ),
            ownPackageName = ownPkg
        )
        assertNotNull(demoThreat)
        assertEquals(ResetThreatReason.RETAIL_DEMO, demoThreat?.reason)

        val permThreat = AntiResetPackagePolicy.inspect(
            PackageInspectionInput(
                packageName = "com.rogue.cleaner",
                label = "Phone Cleaner",
                isSystemApp = false,
                requestedPermissions = setOf(AntiResetPackagePolicy.PERM_MASTER_CLEAR),
                isActiveDeviceAdmin = false,
                hasDeviceAdminReceiver = false
            ),
            ownPackageName = ownPkg
        )
        assertNotNull(permThreat)
        assertEquals(ResetThreatReason.RESET_PERMISSION, permThreat?.reason)

        val adminThreat = AntiResetPackagePolicy.inspect(
            PackageInspectionInput(
                packageName = "com.other.locker",
                label = "Other MDM",
                isSystemApp = false,
                requestedPermissions = emptySet(),
                isActiveDeviceAdmin = true,
                hasDeviceAdminReceiver = true
            ),
            ownPackageName = ownPkg
        )
        assertNotNull(adminThreat)
        assertEquals(ResetThreatReason.RIVAL_DEVICE_ADMIN, adminThreat?.reason)

        val sigThreat = AntiResetPackagePolicy.inspect(
            PackageInspectionInput(
                packageName = "com.example.factoryreset",
                label = "Factory Reset Tool",
                isSystemApp = false,
                requestedPermissions = emptySet(),
                isActiveDeviceAdmin = false,
                hasDeviceAdminReceiver = false
            ),
            ownPackageName = ownPkg
        )
        assertNotNull(sigThreat)
        assertEquals(ResetThreatReason.RESET_UTILITY_SIGNATURE, sigThreat?.reason)
    }

    @Test
    fun `never blocks core system packages, setup wizard, own agent, or allowed user apps`() {
        val ownPkg = "com.mdm.agent"
        val protectedInputs = listOf(
            PackageInspectionInput("com.mdm.agent", "MDM-EU", false, setOf(AntiResetPackagePolicy.PERM_MASTER_CLEAR), true, true),
            PackageInspectionInput("com.android.settings", "Settings", true, setOf(AntiResetPackagePolicy.PERM_MASTER_CLEAR), false, false),
            PackageInspectionInput("com.android.systemui", "System UI", true, emptySet(), false, false),
            PackageInspectionInput("com.android.managedprovisioning", "Work Setup", true, emptySet(), false, false),
            PackageInspectionInput("com.google.android.setupwizard", "Setup Wizard", true, emptySet(), false, false),
            PackageInspectionInput("com.google.android.apps.restore", "Android Restore", true, setOf(AntiResetPackagePolicy.PERM_MASTER_CLEAR), false, false),
            PackageInspectionInput("com.google.android.apps.work.clouddpc", "CloudDPC", true, setOf(AntiResetPackagePolicy.PERM_MASTER_CLEAR), true, true),
            PackageInspectionInput("com.samsung.klmsagent", "Knox Agent", true, setOf(AntiResetPackagePolicy.PERM_FACTORY_RESET), true, true),
            PackageInspectionInput("com.miui.cloudservice", "Xiaomi Cloud", true, setOf(AntiResetPackagePolicy.PERM_MASTER_CLEAR), true, true),
            PackageInspectionInput("com.android.dynsystem", "Dynamic System", true, setOf(AntiResetPackagePolicy.PERM_MASTER_CLEAR), false, false),
            PackageInspectionInput("com.google.android.gms", "Google Play Services", true, emptySet(), false, false),
            PackageInspectionInput("com.whatsapp", "WhatsApp", false, emptySet(), false, false)
        )

        protectedInputs.forEach { input ->
            assertNull("Expected ${input.packageName} to stay protected", AntiResetPackagePolicy.inspect(input, ownPkg))
        }
    }

    @Test
    fun `supports manual block and manual exclusion overrides`() {
        val ownPkg = "com.mdm.agent"
        val manualTarget = PackageInspectionInput(
            packageName = "com.carrier.autowipe.helper",
            label = "Carrier Helper",
            isSystemApp = true,
            requestedPermissions = emptySet(),
            isActiveDeviceAdmin = false,
            hasDeviceAdminReceiver = false
        )

        val blocked = AntiResetPackagePolicy.inspect(
            input = manualTarget,
            ownPackageName = ownPkg,
            manualBlockedPackages = setOf("com.carrier.autowipe.helper")
        )
        assertEquals(ResetThreatReason.MANUAL_BLOCK, blocked?.reason)

        val excluded = AntiResetPackagePolicy.inspect(
            input = manualTarget,
            ownPackageName = ownPkg,
            manualBlockedPackages = setOf("com.carrier.autowipe.helper"),
            manualExcludedPackages = setOf("com.carrier.autowipe.helper")
        )
        assertNull(excluded)
    }

    @Test
    fun `verifies full vs incomplete anti-reset protection layers`() {
        val full = AntiResetVerificationPolicy.build(
            isDeviceOwner = true,
            lockPersisted = true,
            disallowFactoryReset = true,
            disallowSafeBoot = true,
            disallowAddUser = true,
            uninstallBlocked = true,
            forceStopBlocked = true,
            blockedPackagesCount = 2,
        )
        assertTrue(full.isFullyProtected)
        assertEquals(5, full.protectedLayers)
        assertEquals(5, full.totalLayers)

        val missingForceStop = AntiResetVerificationPolicy.build(
            isDeviceOwner = true,
            lockPersisted = true,
            disallowFactoryReset = true,
            disallowSafeBoot = true,
            disallowAddUser = true,
            uninstallBlocked = true,
            forceStopBlocked = false,
            blockedPackagesCount = 0,
        )
        assertFalse(missingForceStop.isFullyProtected)
        assertEquals(4, missingForceStop.protectedLayers)
    }
}
