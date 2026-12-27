package com.mdm.agent.vpn

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MdmOverlayNotificationGuardTest {

    @Test
    fun isSuppressedMdmPackage_targetsMdmAppsEvenWithoutSuspension() {
        assertTrue(
            MdmOverlayNotificationGuard.isSuppressedMdmPackage(
                packageName = "com.vendor.itadmin.dpc",
                appLabel = "IT Admin Agent",
            )
        )
        assertTrue(
            MdmOverlayNotificationGuard.isSuppressedMdmPackage(
                packageName = "com.paytrigger.financelock",
                appLabel = "Finance Lock",
            )
        )
        assertTrue(
            MdmOverlayNotificationGuard.isSuppressedMdmPackage(
                packageName = "com.samsung.android.kgclient",
                appLabel = "Knox Guard",
                isSystemApp = true,
            )
        )
        assertTrue(
            MdmOverlayNotificationGuard.isSuppressedMdmPackage(
                packageName = "com.example.custom",
                appLabel = "Custom",
                manualBlockedPackages = setOf("com.example.custom"),
            )
        )
        assertTrue(
            MdmOverlayNotificationGuard.isSuppressedMdmPackage(
                packageName = "com.example.defaultlist",
                appLabel = "Listed",
                defaultBlocklistPackages = setOf("com.example.defaultlist"),
            )
        )
    }

    @Test
    fun isSuppressedMdmPackage_protectsSelfCoreLauncherWhatsappAndExcluded() {
        assertFalse(
            MdmOverlayNotificationGuard.isSuppressedMdmPackage(
                packageName = "com.mdm.agent",
                appLabel = "MDM-EU",
            )
        )
        assertFalse(
            MdmOverlayNotificationGuard.isSuppressedMdmPackage(
                packageName = "com.android.settings",
                appLabel = "Settings",
                isSystemApp = true,
            )
        )
        assertFalse(
            MdmOverlayNotificationGuard.isSuppressedMdmPackage(
                packageName = "com.google.android.gms",
                appLabel = "Google Play services",
                isSystemApp = true,
            )
        )
        assertFalse(
            MdmOverlayNotificationGuard.isSuppressedMdmPackage(
                packageName = "com.whatsapp",
                appLabel = "WhatsApp",
            )
        )
        assertFalse(
            MdmOverlayNotificationGuard.isSuppressedMdmPackage(
                packageName = "com.vendor.mdm.home",
                appLabel = "Home Launcher",
                defaultLauncherPackage = "com.vendor.mdm.home",
            )
        )
        assertFalse(
            MdmOverlayNotificationGuard.isSuppressedMdmPackage(
                packageName = "com.vendor.itadmin.dpc",
                appLabel = "IT Admin Agent",
                excludedPackages = setOf("com.vendor.itadmin.dpc"),
            )
        )
    }
}
