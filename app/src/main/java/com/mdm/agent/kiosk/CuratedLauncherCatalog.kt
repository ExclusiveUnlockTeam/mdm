package com.mdm.agent.kiosk

import android.app.Activity
import android.app.ActivityOptions
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.os.Build
import android.os.UserHandle
import android.os.UserManager
import android.provider.Settings
import com.mdm.agent.vpn.Prefs
import java.text.Normalizer

enum class LauncherAppCategory(val label: String) {
    WHATSAPP("WhatsApp"),
    BANKING("Banco"),
    PLAY_STORE("Play Store"),
    FACEBOOK("Facebook"),
    CUSTOM("Otras")
}

data class CuratedLauncherConfig(
    val enabled: Boolean = false,
    val showAllApps: Boolean = false,
    val allowWhatsapp: Boolean = true,
    val allowBanks: Boolean = true,
    val allowPlayStore: Boolean = true,
    val allowFacebook: Boolean = true,
    val extraPackages: Set<String> = emptySet(),
    val excludedPackages: Set<String> = emptySet()
)

data class InstalledLauncherCandidate(
    val packageName: String,
    val label: String,
    val isSystemApp: Boolean,
    val appCategory: Int,
    val componentName: ComponentName? = null,
    val userHandle: UserHandle? = null
)

data class CuratedLauncherApp(
    val packageName: String,
    val label: String,
    val category: LauncherAppCategory,
    val isSystemApp: Boolean,
    val componentName: ComponentName? = null,
    val userHandle: UserHandle? = null
)

enum class DeviceBrandFamily(
    val displayName: String,
    val oemLauncherNote: String
) {
    SAMSUNG(
        displayName = "Samsung (One UI)",
        oemLauncherNote = "En Samsung One UI selecciona MDM-EU en Aplicaciones predeterminadas > Aplicación de inicio."
    ),
    XIAOMI(
        displayName = "Xiaomi / Redmi / POCO (MIUI / HyperOS)",
        oemLauncherNote = "En Xiaomi/HyperOS confirma MDM-EU en Ajustes > Aplicaciones > Administrar apps > Predeterminadas > Lanzador."
    ),
    MOTOROLA(
        displayName = "Motorola (My UX / Hello UI)",
        oemLauncherNote = "En Motorola selecciona MDM-EU como app de inicio predeterminada y elige 'Siempre'."
    ),
    HONOR_HUAWEI(
        displayName = "Honor / Huawei (MagicOS / EMUI)",
        oemLauncherNote = "En Honor/Huawei ve a Ajustes > Aplicaciones > Aplicaciones predeterminadas > Selector / Inicio y elige MDM-EU."
    ),
    OPPO_REALME(
        displayName = "OPPO / Realme / OnePlus (ColorOS)",
        oemLauncherNote = "En ColorOS/Realme UI activa MDM-EU en Aplicaciones predeterminadas > Aplicación de pantalla de inicio."
    ),
    VIVO(
        displayName = "Vivo / iQOO (Funtouch / OriginOS)",
        oemLauncherNote = "En Vivo autoriza MDM-EU en Ajustes > Aplicaciones > Aplicaciones predeterminadas > Aplicación de inicio."
    ),
    GENERIC(
        displayName = "Android estándar",
        oemLauncherNote = "Selecciona MDM-EU como aplicación de inicio predeterminada para mantener solo las apps autorizadas."
    )
}

object CuratedLauncherCatalog {
    // Mirror ApplicationInfo.CATEGORY_FINANCE (= 7) as an integer constant for pure JVM unit tests.
    const val ANDROID_CATEGORY_FINANCE = 7

    val WHATSAPP_PACKAGES = setOf(
        "com.whatsapp",
        "com.whatsapp.w4b"
    )

    val PLAY_STORE_PACKAGES = setOf(
        "com.android.vending"
    )

    val FACEBOOK_PACKAGES = setOf(
        "com.facebook.katana",
        "com.facebook.lite"
    )

    val KNOWN_BANKING_PACKAGES = setOf(
        // Colombia
        "com.todo1.mobile",
        "com.bancolombia.personas.superapp",
        "com.nequi.MobileApp",
        "com.davivienda.daviplataapp",
        "com.davivienda.appdavivienda",
        "co.com.bbva.mb",
        "com.banco.bogota.bancamovil",
        "com.bancodeoccidente.app",
        "com.avvillas.app",
        "co.com.scotiabankcolpatria.mobile",
        "com.lulobank.app",
        "com.bancopopular.app",
        "com.cajasocial.app",
        "com.itau.colombia",
        // México
        "com.bbva.bbvacomermovil",
        "com.bancomer.mbanking",
        "mx.com.banamex.citibanamex",
        "com.banamex.mobile",
        "com.banorte.movil",
        "mx.hsbc.hsbcmexico",
        "com.santander.app",
        "mx.com.scotiabank.blanca",
        "com.bancoazteca.bazdigital",
        "com.femsa.oxxo.spin",
        "com.klar.app",
        "com.stori.app",
        "com.hey.banco",
        // Perú
        "com.bcp.bank.bcp",
        "com.bcp.innovacxion.yapeapp",
        "pe.com.interbank.mobilebanking",
        "com.bbva.nxt_peru",
        "pe.com.scotiabank.blpm.android",
        "com.plin.app",
        // Chile
        "cl.bancochile.mi_banco",
        "cl.bancoestado.bancoestado",
        "cl.bci.app.personas",
        "cl.santander.app",
        "cl.scotiabank.mobile",
        "cl.itau.app",
        "cl.falabella.app",
        "com.tenpo.app",
        "cl.mach.app",
        // Ecuador
        "com.pichincha.bancamovil",
        "com.bancoguayaquil.app",
        "com.produbanco.app",
        "com.pacifico.bdp",
        // Argentina
        "com.ar.bna.bnamas",
        "ar.com.galicia.app",
        "com.santander.rio.mbanking",
        "com.bbva.nxt_argentina",
        "com.macro.app",
        "ar.com.uala",
        "com.brubank.android",
        "com.naranjax.app",
        // Brasil
        "com.nu.production",
        "com.itau",
        "com.bradesco",
        "br.com.bb.android",
        "br.gov.caixa.tem",
        "br.com.intermedium",
        "com.picpay",
        // Centroamérica / Caribe
        "com.baccredomatic.bancamovil",
        "com.banrural.app",
        "pa.com.bgeneral.banca",
        "com.bhdleon.mobile",
        "com.banreservas.app",
        "do.com.popularenlinea.app",
        // España / Global / Wallets
        "es.lacaixa.mobile.android.touchapp",
        "com.bbva.bbvacontigo",
        "es.bancosantander.apps",
        "com.sabadell.wallet",
        "com.ing.mobile",
        "com.revolut.revolut",
        "com.transferwise.android",
        "de.number26.android",
        "com.paypal.android.p2pmobile",
        "com.mercadopago.wallet",
        // EE. UU. / Internacional
        "com.chase.sig.android",
        "com.infonow.bofa",
        "com.wf.wellsfargomobile",
        "com.citi.citimobile",
        "com.capitalone.mobile"
    )

    private val BANKING_PACKAGE_TOKENS = setOf(
        "banco", "bank", "banking", "banca", "mbanking", "bancamovil", "mobilebanking",
        "bancolombia", "nequi", "daviplata", "davivienda", "bbva", "santander",
        "banorte", "banamex", "citibanamex", "bancoazteca", "hsbc", "scotiabank",
        "nubank", "mercadopago", "yape", "interbank", "plin", "pichincha",
        "bancoguayaquil", "produbanco", "bancoestado", "falabella", "itau", "bradesco",
        "baccredomatic", "banrural", "banreservas", "popularenlinea", "caixabank",
        "lacaixa", "sabadell", "revolut", "paypal", "uala", "brubank", "naranjax",
        "bancochile", "bancodebogota", "bgeneral", "lulobank", "bancomer"
    )

    private val BANKING_LABEL_PHRASES = listOf(
        "banco", "banca", "bank", "nequi", "daviplata", "bancolombia", "davivienda",
        "bbva", "santander", "banorte", "citibanamex", "banamex", "hsbc", "scotiabank",
        "nubank", "mercado pago", "yape", "interbank", "plin", "pichincha",
        "produbanco", "bancoestado", "bac credomatic", "banrural", "banreservas",
        "popular en linea", "caixabank", "sabadell", "paypal", "revolut", "wise",
        "uala", "brubank", "naranja x", "picpay", "falabella"
    )

    private val NON_BANK_FALSE_POSITIVE_PACKAGES = setOf(
        "com.android.vending",
        "com.google.android.gms",
        "com.google.android.gsf",
        "com.android.settings"
    )

    fun detectBrandFamily(manufacturer: String?, brand: String?): DeviceBrandFamily {
        val combined = listOfNotNull(manufacturer, brand)
            .joinToString(" ")
            .lowercase()
        return when {
            "samsung" in combined -> DeviceBrandFamily.SAMSUNG
            "xiaomi" in combined || "redmi" in combined || "poco" in combined -> DeviceBrandFamily.XIAOMI
            "motorola" in combined || "moto" in combined -> DeviceBrandFamily.MOTOROLA
            "honor" in combined || "huawei" in combined -> DeviceBrandFamily.HONOR_HUAWEI
            "oppo" in combined || "realme" in combined || "oneplus" in combined -> DeviceBrandFamily.OPPO_REALME
            "vivo" in combined || "iqoo" in combined -> DeviceBrandFamily.VIVO
            else -> DeviceBrandFamily.GENERIC
        }
    }

    fun detectCategory(
        packageName: String,
        label: String,
        appCategory: Int,
        isSystemApp: Boolean
    ): LauncherAppCategory? {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return null
        val pkgLower = pkg.lowercase()

        if (pkgLower in WHATSAPP_PACKAGES) return LauncherAppCategory.WHATSAPP
        if (pkgLower in PLAY_STORE_PACKAGES) return LauncherAppCategory.PLAY_STORE
        if (pkgLower in FACEBOOK_PACKAGES) return LauncherAppCategory.FACEBOOK

        if (isBankingApp(pkg, label, appCategory, isSystemApp)) {
            return LauncherAppCategory.BANKING
        }
        return null
    }

    fun isBankingApp(
        packageName: String,
        label: String,
        appCategory: Int,
        isSystemApp: Boolean
    ): Boolean {
        val pkgLower = packageName.trim().lowercase()
        if (pkgLower.isEmpty() || pkgLower in NON_BANK_FALSE_POSITIVE_PACKAGES) return false
        if (pkgLower in WHATSAPP_PACKAGES || pkgLower in FACEBOOK_PACKAGES) return false
        if (KNOWN_BANKING_PACKAGES.any { it.equals(pkgLower, ignoreCase = true) }) return true

        // Trust OS finance category for user-installed apps
        if (!isSystemApp && appCategory == ANDROID_CATEGORY_FINANCE) return true

        // Avoid classifying core Android/OEM system utilities as banking apps via generic keywords
        if (isSystemApp && (pkgLower.startsWith("com.android.") || pkgLower.startsWith("android."))) {
            return false
        }

        val pkgTokens = pkgLower.split('.', '_', '-').filter { it.isNotBlank() }
        if (pkgTokens.any { it in BANKING_PACKAGE_TOKENS }) return true

        val normalizedLabel = normalizeText(label)
        val labelWords = normalizedLabel.split(' ', '-', '_', '/').filter { it.isNotBlank() }
        return BANKING_LABEL_PHRASES.any { phrase ->
            if (' ' in phrase) normalizedLabel.contains(phrase)
            else labelWords.any { word -> word == phrase || (phrase.length >= 5 && word.startsWith(phrase)) }
        }
    }

    fun resolveAllowedCategory(
        candidate: InstalledLauncherCandidate,
        config: CuratedLauncherConfig,
        ownPackageName: String
    ): LauncherAppCategory? {
        val pkg = candidate.packageName.trim()
        if (pkg.isEmpty() || pkg == ownPackageName) return null
        if (pkg in config.excludedPackages) return null

        val detected = detectCategory(
            packageName = pkg,
            label = candidate.label,
            appCategory = candidate.appCategory,
            isSystemApp = candidate.isSystemApp
        )

        if (detected != null) {
            val enabled = when (detected) {
                LauncherAppCategory.WHATSAPP -> config.allowWhatsapp
                LauncherAppCategory.BANKING -> config.allowBanks
                LauncherAppCategory.PLAY_STORE -> config.allowPlayStore
                LauncherAppCategory.FACEBOOK -> config.allowFacebook
                LauncherAppCategory.CUSTOM -> true
            }
            if (enabled) return detected
        }

        if (config.showAllApps) {
            return detected ?: LauncherAppCategory.CUSTOM
        }

        if (pkg in config.extraPackages) {
            return detected ?: LauncherAppCategory.CUSTOM
        }
        return null
    }

    fun filterAllowedApps(
        candidates: List<InstalledLauncherCandidate>,
        config: CuratedLauncherConfig,
        ownPackageName: String
    ): List<CuratedLauncherApp> {
        return candidates
            .mapNotNull { candidate ->
                val category = resolveAllowedCategory(candidate, config, ownPackageName) ?: return@mapNotNull null
                CuratedLauncherApp(
                    packageName = candidate.packageName,
                    label = candidate.label.ifBlank { candidate.packageName },
                    category = category,
                    isSystemApp = candidate.isSystemApp,
                    componentName = candidate.componentName,
                    userHandle = candidate.userHandle
                )
            }
            .sortedWith(compareBy<CuratedLauncherApp> { it.category.ordinal }.thenBy { it.label.lowercase() })
    }

    private fun normalizeText(input: String): String {
        val decomposed = Normalizer.normalize(input, Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "").lowercase()
    }
}

object MultiBrandLauncherHelper {
    const val HOME_ALIAS_CLASS = "com.mdm.agent.kiosk.KioskHomeAlias"

    fun currentBrandFamily(): DeviceBrandFamily =
        CuratedLauncherCatalog.detectBrandFamily(Build.MANUFACTURER, Build.BRAND)

    fun homeComponentName(context: Context): ComponentName =
        ComponentName(context.packageName, HOME_ALIAS_CLASS)

    fun shouldActAsHomeLauncher(kioskActive: Boolean, curatedLauncherEnabled: Boolean): Boolean =
        kioskActive || curatedLauncherEnabled

    fun isHomeComponentEnabled(context: Context): Boolean = runCatching {
        val pm = context.packageManager
        val component = homeComponentName(context)
        when (pm.getComponentEnabledSetting(component)) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER,
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED -> false
            else -> pm.getActivityInfo(component, 0).enabled
        }
    }.getOrDefault(false)

    fun syncHomeComponentEnabled(context: Context, enabled: Boolean): Boolean {
        val component = homeComponentName(context)
        val pm = context.packageManager
        if (!enabled && isDefaultHomeLauncher(context)) {
            // Never disable the component while Android still considers it the active default HOME.
            return false
        }
        val desired = if (enabled) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
        return runCatching {
            if (pm.getComponentEnabledSetting(component) != desired) {
                pm.setComponentEnabledSetting(component, desired, PackageManager.DONT_KILL_APP)
            }
            isHomeComponentEnabled(context) == enabled
        }.onFailure { err ->
            com.mdm.agent.core.MdmLogger.w("syncHomeComponentEnabled($enabled) failed: ${err.message}")
        }.getOrDefault(false)
    }

    fun findOriginalHomeIntent(context: Context): Intent? {
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val pm = context.packageManager
        val resolved = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(
                    homeIntent,
                    PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
            }
        }.getOrDefault(emptyList())
        val fallbackList = if (resolved.any { it.activityInfo?.packageName != context.packageName }) {
            resolved
        } else {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.queryIntentActivities(homeIntent, PackageManager.ResolveInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.queryIntentActivities(homeIntent, 0)
                }
            }.getOrDefault(emptyList())
        }
        val target = fallbackList.firstOrNull { it.activityInfo?.packageName != context.packageName } ?: return null
        return Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_HOME)
            .setComponent(ComponentName(target.activityInfo.packageName, target.activityInfo.name))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
    }

    fun loadConfig(prefs: Prefs): CuratedLauncherConfig = CuratedLauncherConfig(
        enabled = prefs.curatedLauncherEnabled,
        showAllApps = prefs.launcherShowAllApps,
        allowWhatsapp = prefs.launcherAllowWhatsapp,
        allowBanks = prefs.launcherAllowBanks,
        allowPlayStore = prefs.launcherAllowPlayStore,
        allowFacebook = prefs.launcherAllowFacebook,
        extraPackages = prefs.launcherExtraPackages(),
        excludedPackages = prefs.launcherExcludedPackages()
    )

    fun isDefaultHomeLauncher(context: Context): Boolean {
        if (!isHomeComponentEnabled(context)) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val held = runCatching {
                val roleManager = context.getSystemService(RoleManager::class.java)
                roleManager != null &&
                    roleManager.isRoleAvailable(RoleManager.ROLE_HOME) &&
                    roleManager.isRoleHeld(RoleManager.ROLE_HOME)
            }.getOrDefault(false)
            if (held) return true
        }
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val resolved = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.resolveActivity(
                    homeIntent,
                    PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
            }
        }.getOrNull()
        return resolved?.activityInfo?.packageName == context.packageName
    }

    fun buildDefaultHomeSetupIntent(context: Context): Intent? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleIntent = runCatching {
                val roleManager = context.getSystemService(RoleManager::class.java)
                if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_HOME)) {
                    roleManager.createRequestRoleIntent(RoleManager.ROLE_HOME)
                } else {
                    null
                }
            }.getOrNull()
            if (roleIntent != null && roleIntent.resolveActivity(context.packageManager) != null) {
                return roleIntent
            }
        }
        val candidates = listOf(
            Intent(Settings.ACTION_HOME_SETTINGS),
            Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
            Intent(Settings.ACTION_SETTINGS)
        )
        return candidates.firstOrNull { it.resolveActivity(context.packageManager) != null }
    }

    fun buildHomeSettingsFallbackIntent(context: Context): Intent? {
        val candidates = listOf(
            Intent(Settings.ACTION_HOME_SETTINGS),
            Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
            Intent(Settings.ACTION_SETTINGS)
        )
        return candidates.firstOrNull { it.resolveActivity(context.packageManager) != null }
    }

    /**
     * Queries launchable apps across OEM profiles (Samsung Dual Messenger, Xiaomi Dual Apps,
     * Honor App Twin, Oppo App Cloner, Work Profiles) as well as standard PackageManager intents.
     */
    fun loadInstalledLaunchableApps(context: Context): List<InstalledLauncherCandidate> {
        val pm = context.packageManager
        val byPackage = LinkedHashMap<String, InstalledLauncherCandidate>()

        // 1. Query via LauncherApps across all active UserHandles
        runCatching {
            val launcherApps = context.getSystemService(LauncherApps::class.java)
            val userManager = context.getSystemService(UserManager::class.java)
            val profiles = userManager?.userProfiles.orEmpty()
            if (launcherApps != null) {
                profiles.forEach { profile ->
                    runCatching {
                        launcherApps.getActivityList(null, profile).forEach { info ->
                            val appInfo = info.applicationInfo
                            val pkg = appInfo.packageName
                            if (pkg != context.packageName && !byPackage.containsKey(pkg)) {
                                byPackage[pkg] = InstalledLauncherCandidate(
                                    packageName = pkg,
                                    label = info.label?.toString()?.ifBlank { pkg } ?: pkg,
                                    isSystemApp = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                                    appCategory = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) appInfo.category else -1,
                                    componentName = info.componentName,
                                    userHandle = profile
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. Supplement with PackageManager CATEGORY_LAUNCHER query for OEM ROMs that customize LauncherApps
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolveInfos = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(
                    launcherIntent,
                    PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
            }
        }.getOrDefault(emptyList())

        resolveInfos.forEach { ri ->
            val activityInfo = ri.activityInfo ?: return@forEach
            val appInfo = activityInfo.applicationInfo
            val pkg = activityInfo.packageName
            if (pkg != context.packageName && !byPackage.containsKey(pkg)) {
                val label = runCatching { ri.loadLabel(pm).toString() }.getOrNull()
                    ?.ifBlank { runCatching { pm.getApplicationLabel(appInfo).toString() }.getOrNull() }
                    ?: pkg
                byPackage[pkg] = InstalledLauncherCandidate(
                    packageName = pkg,
                    label = label,
                    isSystemApp = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                    appCategory = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) appInfo.category else -1,
                    componentName = ComponentName(pkg, activityInfo.name),
                    userHandle = null
                )
            }
        }

        return byPackage.values.sortedBy { it.label.lowercase() }
    }

    fun loadAllowedApps(context: Context, prefs: Prefs): List<CuratedLauncherApp> {
        val config = loadConfig(prefs)
        val installed = loadInstalledLaunchableApps(context)
        return CuratedLauncherCatalog.filterAllowedApps(
            candidates = installed,
            config = config,
            ownPackageName = context.packageName
        )
    }

    fun launchApp(
        context: Context,
        app: CuratedLauncherApp,
        lockTaskMode: Boolean = false
    ): Result<Unit> = runCatching {
        val bundle = if (lockTaskMode && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            ActivityOptions.makeBasic().setLockTaskEnabled(true).toBundle()
        } else {
            null
        }

        val launcherApps = context.getSystemService(LauncherApps::class.java)
        val userHandle = app.userHandle
        val component = app.componentName
        if (launcherApps != null && userHandle != null && component != null) {
            val startedViaLauncherApps = runCatching {
                launcherApps.startMainActivity(component, userHandle, null, bundle)
                true
            }.getOrDefault(false)
            if (startedViaLauncherApps) return@runCatching
        }

        val pm = context.packageManager
        val launchIntent = pm.getLaunchIntentForPackage(app.packageName)
            ?: component?.let {
                Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER)
                    .setComponent(it)
            }
            ?: error("No se pudo abrir ${app.label} en este dispositivo")

        if (context !is Activity) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        }
        context.startActivity(launchIntent, bundle)
    }
}
