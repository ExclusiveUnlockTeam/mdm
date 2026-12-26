package com.mdm.agent.admin

import android.app.ActivityManager
import android.app.AlarmManager
import android.app.PendingIntent
import android.app.admin.DevicePolicyManager
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Uri
import android.net.VpnService
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import com.mdm.agent.api.models.Policy
import com.mdm.agent.kiosk.CuratedLauncherCatalog
import com.mdm.agent.kiosk.DeviceBrandFamily
import com.mdm.agent.storage.SecureStorage
import com.mdm.agent.sync.AntiBypassWatchdogReceiver
import com.mdm.agent.sync.DeviceSyncManager
import com.mdm.agent.vpn.GuardState
import com.mdm.agent.vpn.MdmVpnService
import com.mdm.agent.vpn.Prefs
import java.util.concurrent.TimeUnit

data class OemPowerComponent(
    val packageName: String,
    val className: String,
    val label: String,
)

data class AntiBypassCheckInput(
    val antiBypassEnabled: Boolean,
    val watchdogEnabled: Boolean,
    val blockForceStopEnabled: Boolean,
    val isDeviceOwner: Boolean,
    val batteryOptimizationIgnored: Boolean,
    val backgroundRestricted: Boolean,
    val dataSaverRestricted: Boolean,
    val watchdogScheduled: Boolean,
    val jobSyncScheduled: Boolean,
    val isEnrolled: Boolean,
    val userControlDisabledActive: Boolean,
)

data class AntiBypassAssessment(
    val protectedLayers: Int,
    val totalLayers: Int,
    val scorePercent: Int,
    val isFullyHardened: Boolean,
    val summary: String,
)

data class AntiBypassStatus(
    val antiBypassEnabled: Boolean,
    val watchdogEnabled: Boolean,
    val blockForceStopEnabled: Boolean,
    val isDeviceOwner: Boolean,
    val batteryOptimizationIgnored: Boolean,
    val backgroundRestricted: Boolean,
    val dataSaverRestricted: Boolean,
    val watchdogScheduled: Boolean,
    val jobSyncScheduled: Boolean,
    val isEnrolled: Boolean,
    val userControlDisabledActive: Boolean,
    val uninstallBlocked: Boolean,
    val brandFamily: DeviceBrandFamily,
    val oemInstruction: String,
    val assessment: AntiBypassAssessment,
)

object AntiBypassPolicy {
    const val MIN_WATCHDOG_INTERVAL_MINUTES = 30L
    const val CHARGING_WATCHDOG_INTERVAL_MINUTES = 20L
    const val POWER_SAVE_WATCHDOG_INTERVAL_MINUTES = 60L
    const val MAX_WATCHDOG_INTERVAL_MINUTES = 120L
    const val LOW_BATTERY_THRESHOLD_PERCENT = 20

    fun computeWatchdogIntervalMinutes(
        isPowerSaveMode: Boolean,
        batteryPercent: Int?,
        isCharging: Boolean,
        policySyncMinutes: Int?,
    ): Long {
        val baseFromPolicy = (policySyncMinutes?.toLong() ?: 15L) * 2L
        if (isCharging) {
            return baseFromPolicy.coerceIn(CHARGING_WATCHDOG_INTERVAL_MINUTES, POWER_SAVE_WATCHDOG_INTERVAL_MINUTES)
        }
        var interval = maxOf(MIN_WATCHDOG_INTERVAL_MINUTES, baseFromPolicy)
        if (isPowerSaveMode || (batteryPercent != null && batteryPercent <= LOW_BATTERY_THRESHOLD_PERCENT)) {
            interval = maxOf(interval, POWER_SAVE_WATCHDOG_INTERVAL_MINUTES)
        }
        return interval.coerceIn(MIN_WATCHDOG_INTERVAL_MINUTES, MAX_WATCHDOG_INTERVAL_MINUTES)
    }

    fun userControlDisabledPackagesFor(
        ownPackageName: String,
        isDeviceOwner: Boolean,
        antiBypassEnabled: Boolean,
        blockForceStopEnabled: Boolean,
        antiResetLockActive: Boolean,
        kioskActive: Boolean,
    ): List<String> {
        if (!isDeviceOwner || ownPackageName.isBlank()) return emptyList()
        val keepProtected = kioskActive ||
            antiResetLockActive ||
            (antiBypassEnabled && blockForceStopEnabled)
        return if (keepProtected) listOf(ownPackageName) else emptyList()
    }

    fun evaluate(input: AntiBypassCheckInput): AntiBypassAssessment {
        var passed = 0
        var total = 0

        // Layer 1: Battery optimization ignored (Doze exemption)
        total++
        if (input.batteryOptimizationIgnored) passed++

        // Layer 2: Background usage not restricted in App Info
        total++
        if (!input.backgroundRestricted) passed++

        // Layer 3: Background data unrestricted
        total++
        if (!input.dataSaverRestricted) passed++

        // Layer 4: Watchdog Keep-Alive enabled & scheduled
        total++
        if (input.antiBypassEnabled && (!input.watchdogEnabled || input.watchdogScheduled)) passed++

        // Layer 5: Enrolled sync job or Device Owner anti-force-stop protection
        if (input.isDeviceOwner) {
            total++
            if (input.userControlDisabledActive) passed++
        } else if (input.isEnrolled) {
            total++
            if (input.jobSyncScheduled) passed++
        }

        val percent = if (total == 0) 100 else (passed * 100) / total
        val full = passed == total && input.antiBypassEnabled
        val summary = when {
            !input.antiBypassEnabled -> "Protección anti-dormido desactivada."
            full -> "Blindaje activo: Android mantiene el agente despierto sin drenar batería."
            else -> "$passed de $total capas activas. Completa los ajustes pendientes para evitar suspensión."
        }
        return AntiBypassAssessment(
            protectedLayers = passed,
            totalLayers = total,
            scorePercent = percent,
            isFullyHardened = full,
            summary = summary,
        )
    }

    fun oemPowerSettingsCandidates(manufacturer: String, brand: String = ""): List<OemPowerComponent> {
        return when (CuratedLauncherCatalog.detectBrandFamily(manufacturer, brand)) {
            DeviceBrandFamily.XIAOMI -> listOf(
                OemPowerComponent(
                    packageName = "com.miui.securitycenter",
                    className = "com.miui.permcenter.autostart.AutoStartManagementActivity",
                    label = "Inicio automático MIUI/HyperOS"
                ),
                OemPowerComponent(
                    packageName = "com.miui.powerkeeper",
                    className = "com.miui.powerkeeper.ui.HiddenAppsConfigActivity",
                    label = "Ahorro de batería MIUI/HyperOS"
                ),
            )
            DeviceBrandFamily.SAMSUNG -> listOf(
                OemPowerComponent(
                    packageName = "com.samsung.android.lool",
                    className = "com.samsung.android.sm.battery.ui.BatteryActivity",
                    label = "Batería One UI / Device Care"
                ),
                OemPowerComponent(
                    packageName = "com.samsung.android.sm_cn",
                    className = "com.samsung.android.sm.battery.ui.BatteryActivity",
                    label = "Batería Samsung Device Care"
                ),
                OemPowerComponent(
                    packageName = "com.samsung.android.lool",
                    className = "com.samsung.android.sm.ui.battery.BatteryActivity",
                    label = "Batería Samsung"
                ),
            )
            DeviceBrandFamily.OPPO_REALME -> listOf(
                OemPowerComponent(
                    packageName = "com.coloros.safecenter",
                    className = "com.coloros.safecenter.permission.startup.StartupAppListActivity",
                    label = "Inicio automático ColorOS"
                ),
                OemPowerComponent(
                    packageName = "com.oplus.safecenter",
                    className = "com.oplus.safecenter.permission.startup.StartupAppListActivity",
                    label = "Inicio automático Realme / OnePlus"
                ),
                OemPowerComponent(
                    packageName = "com.oppo.safe",
                    className = "com.oppo.safe.permission.startup.StartupAppListActivity",
                    label = "Inicio automático OPPO"
                ),
                OemPowerComponent(
                    packageName = "com.coloros.oppoguardelf",
                    className = "com.coloros.powermanager.fuelgaue.PowerUsageModelActivity",
                    label = "Uso de batería ColorOS"
                ),
            )
            DeviceBrandFamily.HONOR_HUAWEI -> listOf(
                OemPowerComponent(
                    packageName = "com.hihonor.systemmanager",
                    className = "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
                    label = "Inicio de aplicaciones Honor"
                ),
                OemPowerComponent(
                    packageName = "com.huawei.systemmanager",
                    className = "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
                    label = "Inicio de aplicaciones Huawei"
                ),
                OemPowerComponent(
                    packageName = "com.huawei.systemmanager",
                    className = "com.huawei.systemmanager.optimize.process.ProtectActivity",
                    label = "Apps protegidas Huawei"
                ),
            )
            DeviceBrandFamily.VIVO -> listOf(
                OemPowerComponent(
                    packageName = "com.vivo.permissionmanager",
                    className = "com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
                    label = "Inicio en segundo plano Vivo"
                ),
                OemPowerComponent(
                    packageName = "com.iqoo.secure",
                    className = "com.iqoo.secure.ui.phoneoptimize.BgStartUpManagerActivity",
                    label = "Inicio en segundo plano iQOO"
                ),
            )
            DeviceBrandFamily.MOTOROLA, DeviceBrandFamily.GENERIC -> emptyList()
        }
    }

    fun oemInstructionFor(brandFamily: DeviceBrandFamily): String = when (brandFamily) {
        DeviceBrandFamily.SAMSUNG ->
            "Samsung One UI: en Ajustes > Aplicaciones > MDM-EU > Batería elige «No restringido», y excluye MDM-EU de «Aplicaciones en suspensión profunda»."
        DeviceBrandFamily.XIAOMI ->
            "Xiaomi / HyperOS: activa «Inicio automático», en Ahorro de batería elige «Sin restricciones» y fija MDM-EU con el candado en Recientes."
        DeviceBrandFamily.HONOR_HUAWEI ->
            "Honor / Huawei: entra en Inicio de aplicaciones, desactiva «Gestionar automáticamente» para MDM-EU y habilita los 3 permisos manuales."
        DeviceBrandFamily.OPPO_REALME ->
            "OPPO / Realme / OnePlus: activa «Permitir inicio automático» y «Permitir actividad en segundo plano»."
        DeviceBrandFamily.VIVO ->
            "Vivo / iQOO: habilita «Inicio automático» y consumo en segundo plano «Alto / Sin restricciones»."
        DeviceBrandFamily.MOTOROLA ->
            "Motorola: en Uso de batería selecciona «Sin restricciones» y desactiva «Pausar actividad de la app si no se usa»."
        DeviceBrandFamily.GENERIC ->
            "Android estándar: configura Batería en «Sin restricciones», Segundo plano permitido y Datos sin restricción."
    }

    fun recommendedAdbCommands(packageName: String): List<Pair<String, String>> = listOf(
        "Whitelist Doze (Anti-Dormido)" to "adb shell dumpsys deviceidle whitelist +$packageName",
        "Permitir segundo plano (AppOps)" to "adb shell cmd appops set $packageName RUN_ANY_IN_BACKGROUND allow",
        "Bucket activo (sin suspensión)" to "adb shell am set-standby-bucket $packageName active",
    )
}

object AntiBypassManager {
    private const val WATCHDOG_REQUEST_CODE = 4201
    internal const val ACTION_WATCHDOG = "com.mdm.agent.action.ANTI_BYPASS_WATCHDOG"

    fun currentStatus(context: Context): AntiBypassStatus {
        val appContext = context.applicationContext
        val prefs = Prefs(appContext)
        val storage = SecureStorage(appContext)
        val dpm = appContext.getSystemService(DevicePolicyManager::class.java)
        val admin = AdminReceiver.getComponentName(appContext)
        val isDo = dpm?.isDeviceOwnerApp(appContext.packageName) == true

        val batteryIgnored = PermissionHelper.isBatteryUnrestricted(appContext)
        val backgroundRestricted = isBackgroundRestricted(appContext)
        val dataSaverRestricted = isDataSaverBlockingBackground(appContext)
        val watchdogScheduled = isWatchdogScheduled(appContext)
        val jobScheduled = isSyncJobScheduled(appContext)
        val enrolled = storage.hasEnrollment()

        val userControlDisabledActive = if (isDo && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                appContext.packageName in dpm!!.getUserControlDisabledPackages(admin)
            }.getOrDefault(false)
        } else {
            false
        }
        val uninstallBlocked = if (isDo) {
            runCatching { dpm!!.isUninstallBlocked(admin, appContext.packageName) }.getOrDefault(false)
        } else {
            false
        }

        val brandFamily = CuratedLauncherCatalog.detectBrandFamily(Build.MANUFACTURER, Build.BRAND)
        val assessment = AntiBypassPolicy.evaluate(
            AntiBypassCheckInput(
                antiBypassEnabled = prefs.antiBypassEnabled,
                watchdogEnabled = prefs.antiBypassWatchdogEnabled,
                blockForceStopEnabled = prefs.antiBypassBlockForceStop,
                isDeviceOwner = isDo,
                batteryOptimizationIgnored = batteryIgnored,
                backgroundRestricted = backgroundRestricted,
                dataSaverRestricted = dataSaverRestricted,
                watchdogScheduled = watchdogScheduled,
                jobSyncScheduled = jobScheduled,
                isEnrolled = enrolled,
                userControlDisabledActive = userControlDisabledActive,
            )
        )

        return AntiBypassStatus(
            antiBypassEnabled = prefs.antiBypassEnabled,
            watchdogEnabled = prefs.antiBypassWatchdogEnabled,
            blockForceStopEnabled = prefs.antiBypassBlockForceStop,
            isDeviceOwner = isDo,
            batteryOptimizationIgnored = batteryIgnored,
            backgroundRestricted = backgroundRestricted,
            dataSaverRestricted = dataSaverRestricted,
            watchdogScheduled = watchdogScheduled,
            jobSyncScheduled = jobScheduled,
            isEnrolled = enrolled,
            userControlDisabledActive = userControlDisabledActive,
            uninstallBlocked = uninstallBlocked,
            brandFamily = brandFamily,
            oemInstruction = AntiBypassPolicy.oemInstructionFor(brandFamily),
            assessment = assessment,
        )
    }

    fun isBackgroundRestricted(context: Context): Boolean {
        val am = context.getSystemService(ActivityManager::class.java) ?: return false
        return runCatching { am.isBackgroundRestricted }.getOrDefault(false)
    }

    fun isDataSaverBlockingBackground(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        return runCatching {
            cm.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
        }.getOrDefault(false)
    }

    fun enforceOnly(context: Context, policy: Policy? = null) {
        val appContext = context.applicationContext
        val prefs = Prefs(appContext)
        val storage = SecureStorage(appContext)
        val resolvedPolicy = policy ?: storage.policy()
        val hasEnrollment = storage.hasEnrollment()
        val isPaused = PolicyManager(appContext).isPaused()

        enforceDeviceOwnerProtections(appContext, resolvedPolicy, isPaused)
        if (hasEnrollment || AntiResetGuard.isAntiResetLockActive(appContext)) {
            com.mdm.agent.vpn.MdmPackageDnsMonitor.scanAllPackagesAndSessionsAsync(appContext)
        }
        if (prefs.antiBypassEnabled && prefs.antiBypassWatchdogEnabled) {
            scheduleWatchdog(appContext, resolvedPolicy)
        } else {
            cancelWatchdog(appContext)
        }
        if (prefs.antiBypassEnabled && hasEnrollment) {
            DeviceSyncManager(appContext).ensureAliveFromWatchdog(triggerSyncIfDue = false)
        }
        if (prefs.antiBypassEnabled && prefs.vpnEnabled && !GuardState.active.get() && VpnService.prepare(appContext) == null) {
            runCatching { MdmVpnService.startOrRebuild(appContext) }
                .onFailure { Log.w("MDM-EU", "anti-bypass vpn restart skipped: ${it.message}") }
        }
    }

    fun enforce(context: Context, policy: Policy? = null): AntiBypassStatus {
        enforceOnly(context, policy)
        return currentStatus(context.applicationContext)
    }

    fun scheduleWatchdogIfEnabled(context: Context, policy: Policy? = null) {
        val appContext = context.applicationContext
        val prefs = Prefs(appContext)
        if (prefs.antiBypassEnabled && prefs.antiBypassWatchdogEnabled) {
            scheduleWatchdog(appContext, policy ?: SecureStorage(appContext).policy())
        } else {
            cancelWatchdog(appContext)
        }
    }

    fun onWatchdogTick(context: Context) {
        val appContext = context.applicationContext
        val prefs = Prefs(appContext)
        if (!prefs.antiBypassEnabled) {
            cancelWatchdog(appContext)
            return
        }
        val storage = SecureStorage(appContext)
        val policy = storage.policy()
        val isPaused = PolicyManager(appContext).isPaused()
        enforceDeviceOwnerProtections(appContext, policy, isPaused)
        if (storage.hasEnrollment() || AntiResetGuard.isAntiResetLockActive(appContext)) {
            runCatching { com.mdm.agent.vpn.MdmPackageDnsMonitor.scanAllPackagesAndSessions(appContext) }
        }

        if (storage.hasEnrollment()) {
            DeviceSyncManager(appContext).ensureAliveFromWatchdog(triggerSyncIfDue = true)
        }
        if (prefs.vpnEnabled && !GuardState.active.get() && VpnService.prepare(appContext) == null) {
            runCatching { MdmVpnService.startOrRebuild(appContext) }
                .onFailure { Log.w("MDM-EU", "watchdog vpn heal failed: ${it.message}") }
        }
        if (prefs.antiBypassWatchdogEnabled) {
            scheduleWatchdog(appContext, policy)
        }
    }

    internal fun enforceDeviceOwnerProtections(
        appContext: Context,
        policy: Policy?,
        isPaused: Boolean,
    ) {
        val dpm = appContext.getSystemService(DevicePolicyManager::class.java) ?: return
        if (!dpm.isDeviceOwnerApp(appContext.packageName)) return
        val admin = AdminReceiver.getComponentName(appContext)
        val prefs = Prefs(appContext)
        val antiResetActive = AntiResetGuard.isAntiResetLockActive(appContext)
        val kioskActive = !isPaused && policy?.kioskEnabled == true && policy.hasTarget

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val protectedPkgs = AntiBypassPolicy.userControlDisabledPackagesFor(
                ownPackageName = appContext.packageName,
                isDeviceOwner = true,
                antiBypassEnabled = prefs.antiBypassEnabled,
                blockForceStopEnabled = prefs.antiBypassBlockForceStop,
                antiResetLockActive = antiResetActive,
                kioskActive = kioskActive,
            )
            runCatching {
                dpm.setUserControlDisabledPackages(admin, protectedPkgs)
            }.onFailure { Log.w("MDM-EU", "setUserControlDisabledPackages failed: ${it.message}") }
        }

        val shouldBlockUninstall = antiResetActive || (prefs.antiBypassEnabled && prefs.antiBypassBlockForceStop)
        AntiResetGuard.syncDirectBootFlags(
            appContext,
            antiBypassProtected = shouldBlockUninstall,
        )
        if (shouldBlockUninstall) {
            runCatching {
                dpm.setUninstallBlocked(admin, appContext.packageName, true)
            }.onFailure { Log.w("MDM-EU", "setUninstallBlocked failed: ${it.message}") }
        }
    }

    fun scheduleWatchdog(context: Context, policy: Policy? = null) {
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(AlarmManager::class.java) ?: return
        val intervalMinutes = computeWatchdogMinutes(appContext, policy)
        val triggerAt = SystemClock.elapsedRealtime() + TimeUnit.MINUTES.toMillis(intervalMinutes)
        val pending = watchdogPendingIntent(appContext, create = true) ?: return
        runCatching {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                triggerAt,
                pending,
            )
            Log.d("MDM-EU", "anti-bypass watchdog scheduled in $intervalMinutes minute(s)")
        }.onFailure {
            Log.w("MDM-EU", "watchdog alarm schedule failed: ${it.message}")
        }
    }

    fun cancelWatchdog(context: Context) {
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(AlarmManager::class.java) ?: return
        val pending = watchdogPendingIntent(appContext, create = false) ?: return
        runCatching {
            alarmManager.cancel(pending)
            pending.cancel()
        }
    }

    fun isWatchdogScheduled(context: Context): Boolean =
        watchdogPendingIntent(context.applicationContext, create = false) != null

    private fun watchdogPendingIntent(context: Context, create: Boolean): PendingIntent? {
        val intent = Intent(context, AntiBypassWatchdogReceiver::class.java).setAction(ACTION_WATCHDOG)
        val flags = if (create) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        }
        return PendingIntent.getBroadcast(context, WATCHDOG_REQUEST_CODE, intent, flags)
    }

    private fun isSyncJobScheduled(context: Context): Boolean {
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return false
        return runCatching { scheduler.getPendingJob(DeviceSyncManager.SYNC_JOB_ID) != null }.getOrDefault(false)
    }

    private fun computeWatchdogMinutes(appContext: Context, policy: Policy?): Long {
        val pm = appContext.getSystemService(PowerManager::class.java)
        val batteryIntent = runCatching {
            appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val pct = if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 100) else null
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        return AntiBypassPolicy.computeWatchdogIntervalMinutes(
            isPowerSaveMode = pm?.isPowerSaveMode == true,
            batteryPercent = pct,
            isCharging = charging,
            policySyncMinutes = policy?.syncIntervalMinutes,
        )
    }

    fun dataSaverExemptionIntent(context: Context): Intent? {
        val pm = context.packageManager
        val direct = Intent(
            Settings.ACTION_IGNORE_BACKGROUND_DATA_RESTRICTIONS_SETTINGS,
            Uri.parse("package:${context.packageName}"),
        )
        if (direct.resolveActivity(pm) != null) return direct
        return appDetailsIntent(context)
    }

    fun appDetailsIntent(context: Context): Intent? {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}"),
        )
        return if (intent.resolveActivity(context.packageManager) != null) intent else null
    }

    fun oemPowerIntent(context: Context): Intent? {
        val pm = context.packageManager
        val candidates = AntiBypassPolicy.oemPowerSettingsCandidates(Build.MANUFACTURER, Build.BRAND)
        for (candidate in candidates) {
            val intent = Intent().setComponent(ComponentName(candidate.packageName, candidate.className))
            if (intent.resolveActivity(pm) != null) return intent
        }
        return PermissionHelper.batteryUnrestrictedIntent(context) ?: appDetailsIntent(context)
    }
}
