package org.mymdm.agent.kiosk

import com.mdm.agent.kiosk.CuratedLauncherCatalog
import com.mdm.agent.kiosk.CuratedLauncherConfig
import com.mdm.agent.kiosk.DeviceBrandFamily
import com.mdm.agent.kiosk.InstalledLauncherCandidate
import com.mdm.agent.kiosk.LauncherAppCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CuratedLauncherCatalogTest {

    @Test
    fun `filterAllowedApps permits only whatsapp banks play store and facebook`() {
        val installed = listOf(
            InstalledLauncherCandidate("com.whatsapp", "WhatsApp", isSystemApp = false, appCategory = 3),
            InstalledLauncherCandidate("com.whatsapp.w4b", "WhatsApp Business", isSystemApp = false, appCategory = 3),
            InstalledLauncherCandidate("com.nequi.MobileApp", "Nequi", isSystemApp = false, appCategory = 7),
            InstalledLauncherCandidate("com.bbva.bbvacomermovil", "BBVA México", isSystemApp = false, appCategory = 7),
            InstalledLauncherCandidate("com.regional.wallet", "Cooperativa Mi Banco", isSystemApp = false, appCategory = -1),
            InstalledLauncherCandidate("com.fintech.caja", "Caja Digital", isSystemApp = false, appCategory = CuratedLauncherCatalog.ANDROID_CATEGORY_FINANCE),
            InstalledLauncherCandidate("com.android.vending", "Google Play Store", isSystemApp = true, appCategory = -1),
            InstalledLauncherCandidate("com.facebook.katana", "Facebook", isSystemApp = false, appCategory = 3),
            InstalledLauncherCandidate("com.facebook.lite", "Facebook Lite", isSystemApp = false, appCategory = 3),
            InstalledLauncherCandidate("com.google.android.youtube", "YouTube", isSystemApp = false, appCategory = 1),
            InstalledLauncherCandidate("com.zhiliaoapp.musically", "TikTok", isSystemApp = false, appCategory = 3),
            InstalledLauncherCandidate("com.android.chrome", "Chrome", isSystemApp = true, appCategory = -1),
            InstalledLauncherCandidate("com.mdm.agent", "MDM-EU", isSystemApp = false, appCategory = -1)
        )

        val result = CuratedLauncherCatalog.filterAllowedApps(
            candidates = installed,
            config = CuratedLauncherConfig(enabled = true),
            ownPackageName = "com.mdm.agent"
        )

        val allowedPackages = result.map { it.packageName }.toSet()
        assertEquals(
            setOf(
                "com.whatsapp",
                "com.whatsapp.w4b",
                "com.nequi.MobileApp",
                "com.bbva.bbvacomermovil",
                "com.regional.wallet",
                "com.fintech.caja",
                "com.android.vending",
                "com.facebook.katana",
                "com.facebook.lite"
            ),
            allowedPackages
        )
        assertFalse("com.google.android.youtube" in allowedPackages)
        assertFalse("com.zhiliaoapp.musically" in allowedPackages)
        assertFalse("com.android.chrome" in allowedPackages)
        assertFalse("com.mdm.agent" in allowedPackages)

        val byPkg = result.associateBy { it.packageName }
        assertEquals(LauncherAppCategory.WHATSAPP, byPkg["com.whatsapp"]?.category)
        assertEquals(LauncherAppCategory.BANKING, byPkg["com.nequi.MobileApp"]?.category)
        assertEquals(LauncherAppCategory.BANKING, byPkg["com.regional.wallet"]?.category)
        assertEquals(LauncherAppCategory.BANKING, byPkg["com.fintech.caja"]?.category)
        assertEquals(LauncherAppCategory.PLAY_STORE, byPkg["com.android.vending"]?.category)
        assertEquals(LauncherAppCategory.FACEBOOK, byPkg["com.facebook.katana"]?.category)
    }

    @Test
    fun `category toggles and manual extra or excluded packages are respected`() {
        val installed = listOf(
            InstalledLauncherCandidate("com.whatsapp", "WhatsApp", isSystemApp = false, appCategory = -1),
            InstalledLauncherCandidate("com.android.vending", "Play Store", isSystemApp = true, appCategory = -1),
            InstalledLauncherCandidate("com.facebook.katana", "Facebook", isSystemApp = false, appCategory = -1),
            InstalledLauncherCandidate("com.nequi.MobileApp", "Nequi", isSystemApp = false, appCategory = 7),
            InstalledLauncherCandidate("coop.local.app", "Coop Crédito", isSystemApp = false, appCategory = -1)
        )

        val config = CuratedLauncherConfig(
            enabled = true,
            allowWhatsapp = true,
            allowBanks = true,
            allowPlayStore = false,
            allowFacebook = false,
            extraPackages = setOf("coop.local.app"),
            excludedPackages = setOf("com.nequi.MobileApp")
        )

        val result = CuratedLauncherCatalog.filterAllowedApps(installed, config, "com.mdm.agent")
        val pkgs = result.map { it.packageName }.toSet()

        assertEquals(setOf("com.whatsapp", "coop.local.app"), pkgs)
        assertEquals(LauncherAppCategory.CUSTOM, result.first { it.packageName == "coop.local.app" }.category)
    }

    @Test
    fun `detectBrandFamily classifies major OEM brands accurately`() {
        assertEquals(DeviceBrandFamily.SAMSUNG, CuratedLauncherCatalog.detectBrandFamily("samsung", "samsung"))
        assertEquals(DeviceBrandFamily.XIAOMI, CuratedLauncherCatalog.detectBrandFamily("Xiaomi", "Redmi"))
        assertEquals(DeviceBrandFamily.XIAOMI, CuratedLauncherCatalog.detectBrandFamily("Xiaomi", "POCO"))
        assertEquals(DeviceBrandFamily.MOTOROLA, CuratedLauncherCatalog.detectBrandFamily("motorola", "motorola"))
        assertEquals(DeviceBrandFamily.HONOR_HUAWEI, CuratedLauncherCatalog.detectBrandFamily("HONOR", "HONOR"))
        assertEquals(DeviceBrandFamily.HONOR_HUAWEI, CuratedLauncherCatalog.detectBrandFamily("HUAWEI", "HUAWEI"))
        assertEquals(DeviceBrandFamily.OPPO_REALME, CuratedLauncherCatalog.detectBrandFamily("OPPO", "OPPO"))
        assertEquals(DeviceBrandFamily.OPPO_REALME, CuratedLauncherCatalog.detectBrandFamily("realme", "realme"))
        assertEquals(DeviceBrandFamily.VIVO, CuratedLauncherCatalog.detectBrandFamily("vivo", "vivo"))
        assertEquals(DeviceBrandFamily.GENERIC, CuratedLauncherCatalog.detectBrandFamily("Google", "Pixel"))
        assertTrue(DeviceBrandFamily.XIAOMI.oemLauncherNote.isNotBlank())
    }
}
