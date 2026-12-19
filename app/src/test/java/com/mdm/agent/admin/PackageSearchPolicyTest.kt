package com.mdm.agent.admin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PackageSearchPolicyTest {

    private val sampleApps = listOf(
        ManagedAppRule(
            packageName = "com.whatsapp",
            label = "WhatsApp",
            isSystemApp = false,
            blockWifi = false,
            blockMobile = false,
            blacklistAction = BlacklistAction.NONE,
            sourceApkPath = "/data/app/com.whatsapp/base.apk",
            hasLauncherIcon = true,
        ),
        ManagedAppRule(
            packageName = "com.samsung.android.kgclient",
            label = "Knox Guard",
            isSystemApp = true,
            blockWifi = false,
            blockMobile = false,
            blacklistAction = BlacklistAction.NONE,
            sourceApkPath = "/system/priv-app/KnoxGuard/KnoxGuard.apk",
            hasLauncherIcon = false,
            isThreatDetected = true,
            hasDeviceAdmin = true,
        ),
        ManagedAppRule(
            packageName = "com.vendor.itadmin",
            label = "IT Admin Agent",
            isSystemApp = false,
            blockWifi = true,
            blockMobile = true,
            blacklistAction = BlacklistAction.HIDE,
            sourceApkPath = "/data/app/com.vendor.itadmin/base.apk",
            hasLauncherIcon = false,
            isThreatDetected = true,
            isManualBlacklist = true,
        ),
        ManagedAppRule(
            packageName = "com.android.chrome",
            label = "Chrome",
            isSystemApp = true,
            blockWifi = true,
            blockMobile = false,
            blacklistAction = BlacklistAction.NONE,
            sourceApkPath = "/product/app/Chrome/Chrome.apk",
            hasLauncherIcon = true,
        ),
    )

    @Test
    fun normalizePackageInput_acceptsIdsPackagePrefixAndPlayStoreUrls() {
        assertEquals("com.vendor.mdm", PackageSearchPolicy.normalizePackageInput("com.vendor.mdm"))
        assertEquals("com.vendor.mdm", PackageSearchPolicy.normalizePackageInput("package:com.vendor.mdm"))
        assertEquals(
            "com.example.lockapp",
            PackageSearchPolicy.normalizePackageInput("https://play.google.com/store/apps/details?id=com.example.lockapp&hl=es")
        )
        assertNull(PackageSearchPolicy.normalizePackageInput("soloTexto"))
        assertNull(PackageSearchPolicy.normalizePackageInput("123.invalid"))
        assertNull(PackageSearchPolicy.normalizePackageInput("   "))
    }

    @Test
    fun apkFileName_extractsLastSegment() {
        assertEquals("KnoxGuard.apk", PackageSearchPolicy.apkFileName("/system/priv-app/KnoxGuard/KnoxGuard.apk"))
        assertEquals("", PackageSearchPolicy.apkFileName(""))
    }

    @Test
    fun filterAndRank_filtersCategoriesAndPrioritizesUnblockedThreatsAndApkMatches() {
        val allSorted = PackageSearchPolicy.filterAndRank(sampleApps, "", AppFilterCategory.ALL)
        assertEquals("com.samsung.android.kgclient", allSorted.first().packageName)

        val threats = PackageSearchPolicy.filterAndRank(sampleApps, "", AppFilterCategory.THREATS)
        assertEquals(listOf("com.samsung.android.kgclient", "com.vendor.itadmin"), threats.map { it.packageName })

        val services = PackageSearchPolicy.filterAndRank(sampleApps, "", AppFilterCategory.SERVICES)
        assertEquals(listOf("com.samsung.android.kgclient", "com.vendor.itadmin"), services.map { it.packageName })

        val noWifi = PackageSearchPolicy.filterAndRank(sampleApps, "", AppFilterCategory.NO_WIFI)
        assertEquals(setOf("com.vendor.itadmin", "com.android.chrome"), noWifi.map { it.packageName }.toSet())

        val byApkName = PackageSearchPolicy.filterAndRank(sampleApps, "knoxguard.apk", AppFilterCategory.ALL)
        assertEquals(listOf("com.samsung.android.kgclient"), byApkName.map { it.packageName })

        val multiToken = PackageSearchPolicy.filterAndRank(sampleApps, "samsung mdm", AppFilterCategory.ALL)
        assertEquals(listOf("com.samsung.android.kgclient"), multiToken.map { it.packageName })
    }
}
