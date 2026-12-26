package com.mdm.agent.sync

import android.content.Context
import android.app.ActivityManager
import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.provider.Settings
import android.net.wifi.WifiManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import com.mdm.agent.admin.AdminReceiver
import com.mdm.agent.vpn.Prefs
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

object DeviceTelemetry {
    data class Snapshot(
        val batteryLevel: Int?,
        val batteryCharging: Boolean?,
        val volumeLevel: Int,
        val brightnessLevel: Int,
        val metrics: JSONObject,
    )

    fun collect(context: Context): Snapshot {
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val batteryLevel = if (level >= 0 && scale > 0) ((level * 100f) / scale).roundToInt().coerceIn(0, 100) else null
        val batteryStatus = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = if (batteryStatus >= 0) {
            batteryStatus == BatteryManager.BATTERY_STATUS_CHARGING || batteryStatus == BatteryManager.BATTERY_STATUS_FULL
        } else null
        val audio = context.getSystemService(AudioManager::class.java)
        val maxVolume = (audio?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15).coerceAtLeast(1)
        val currentVolume = audio?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
        val volume = (currentVolume * 100f / maxVolume).roundToInt().coerceIn(0, 100)
        val brightness = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)

        val memory = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(it) }
        val storage = StatFs(Environment.getDataDirectory().path)
        val display = context.resources.displayMetrics
        val wifi = runCatching { context.applicationContext.getSystemService(WifiManager::class.java)?.connectionInfo }.getOrNull()
        val serial = collectSerial()
        val isDeviceOwner = runCatching {
            context.getSystemService(DevicePolicyManager::class.java)?.isDeviceOwnerApp(context.packageName) == true
        }.getOrDefault(false)
        val isProfileOwner = runCatching {
            context.getSystemService(DevicePolicyManager::class.java)?.isProfileOwnerApp(context.packageName) == true
        }.getOrDefault(false)
        val wifiSsid = wifi?.ssid?.trim()?.takeUnless {
            it.isEmpty() || it == WifiManager.UNKNOWN_SSID || it == "<unknown ssid>"
        }?.take(255)
        val wifiRssi = wifi?.rssi?.takeUnless { it <= -127 }
        val wifiLink = wifi?.linkSpeed?.takeIf { it > 0 }
        val prefs = Prefs(context.applicationContext)
        val installedPackages = collectInstalledPackages(context, includeSystem = true, maxItems = MAX_REPORTED_APPS)
        val blockedSet = linkedSetOf<String>().apply {
            addAll(prefs.hiddenPackages())
            addAll(prefs.suspendedPackages())
            addAll(prefs.manualBlacklistPackages())
        }
        val dnsConfig = JSONObject()
            .put("mode", prefs.dnsConfigMode.name.lowercase())
            .put("primary", prefs.upstreamDnsPrimary)
            .put("secondary", prefs.upstreamDnsSecondary)
            .put("manual_server", prefs.manualDnsServer)
            .put("private_dns_mode", prefs.privateDnsModeName.lowercase())
            .put("private_dns_host", prefs.privateDnsHost)
            .put("remote_dns_enabled", prefs.remoteDnsEnabled)
            .put("remote_dns_url", prefs.remoteDnsUrl)
            .put("remote_dns_count", prefs.remoteDnsCount)
        val metrics = JSONObject()
            .put("serial", serial?.take(255) ?: JSONObject.NULL)
            .put("storage_total_bytes", storage.totalBytes.coerceAtLeast(0L))
            .put("storage_free_bytes", storage.availableBytes.coerceAtLeast(0L))
            .put("memory_total_bytes", memory.totalMem.coerceAtLeast(0L))
            .put("memory_free_bytes", memory.availMem.coerceAtLeast(0L))
            .put("uptime_seconds", (SystemClock.elapsedRealtime() / 1000).coerceAtLeast(0L))
            .put("screen_width", display.widthPixels.coerceAtLeast(0))
            .put("screen_height", display.heightPixels.coerceAtLeast(0))
            .put("screen_density_dpi", display.densityDpi.coerceAtLeast(0))
            .put("installed_app_count", installedPackages.totalCount)
            .put("installed_apps", installedPackages.items)
            .put("blocked_packages", JSONArray(blockedSet.toList().sorted()))
            .put("dns_config", dnsConfig)
            .put("wifi_ssid", wifiSsid ?: JSONObject.NULL)
            .put("wifi_rssi", wifiRssi ?: JSONObject.NULL)
            .put("wifi_link_mbps", wifiLink ?: JSONObject.NULL)
            .put("device_owner", isDeviceOwner)
            .put("profile_owner", isProfileOwner)

        return Snapshot(batteryLevel, charging, volume, (brightness * 100f / 255).roundToInt().coerceIn(0, 100), metrics)
    }

    internal data class PackageInventory(val totalCount: Int, val items: JSONArray)

    internal fun collectInstalledPackages(
        context: Context,
        includeSystem: Boolean = true,
        maxItems: Int = MAX_REPORTED_APPS,
        queryLiveDpmState: Boolean = false,
    ): PackageInventory {
        val appContext = context.applicationContext
        val pm = appContext.packageManager
        val dpm = runCatching { appContext.getSystemService(DevicePolicyManager::class.java) }.getOrNull()
        val isDo = runCatching { dpm?.isDeviceOwnerApp(appContext.packageName) == true }.getOrDefault(false)
        val admin = AdminReceiver.getComponentName(appContext)
        val prefs = Prefs(appContext)
        val wifiBlocked = prefs.wifiBlockedPackages()
        val mobileBlocked = prefs.mobileBlockedPackages()
        val hiddenSet = prefs.hiddenPackages()
        val suspendedSet = prefs.suspendedPackages()
        val manualSet = prefs.manualBlacklistPackages()
        val activeAdmins = runCatching { dpm?.activeAdmins?.map { it.packageName }.orEmpty().toSet() }.getOrDefault(emptySet())

        val flags = PackageManager.MATCH_DISABLED_COMPONENTS or if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            PackageManager.MATCH_UNINSTALLED_PACKAGES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_UNINSTALLED_PACKAGES
        }
        val rawPackages = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledPackages(flags)
            }
        }.getOrDefault(emptyList())

        val entries = rawPackages.mapNotNull { info ->
            val app = info.applicationInfo ?: return@mapNotNull null
            val pkg = info.packageName ?: return@mapNotNull null
            val isSystem = (app.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            if (!includeSystem && isSystem) return@mapNotNull null
            val label = runCatching { pm.getApplicationLabel(app).toString() }.getOrDefault(pkg).trim().take(128)
            val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
            val isHidden = pkg in hiddenSet || (queryLiveDpmState && isDo && runCatching { dpm?.isApplicationHidden(admin, pkg) == true }.getOrDefault(false))
            val isSuspended = pkg in suspendedSet || (queryLiveDpmState && isDo && runCatching { dpm?.isPackageSuspended(admin, pkg) == true }.getOrDefault(false))
            val wifiBlock = pkg in wifiBlocked
            val mobileBlock = pkg in mobileBlocked
            val isBlocked = isHidden || isSuspended || pkg in manualSet || wifiBlock || mobileBlock
            val json = JSONObject()
                .put("package_name", pkg.take(128))
                .put("label", label)
                .put("version_name", info.versionName.orEmpty().take(64))
                .put("version_code", versionCode.coerceAtLeast(0L))
                .put("is_system", isSystem)
                .put("is_hidden", isHidden)
                .put("is_suspended", isSuspended)
                .put("is_wifi_blocked", wifiBlock)
                .put("is_mobile_blocked", mobileBlock)
                .put("is_blocked", isBlocked)
                .put("has_device_admin", pkg in activeAdmins)
            Triple(!isBlocked, isSystem, label.lowercase()) to json
        }.sortedWith(
            compareBy<Pair<Triple<Boolean, Boolean, String>, JSONObject>> { it.first.first }
                .thenBy { it.first.second }
                .thenBy { it.first.third }
        )

        val arr = JSONArray()
        entries.take(maxItems.coerceAtLeast(1)).forEach { arr.put(it.second) }
        return PackageInventory(totalCount = rawPackages.size.coerceAtLeast(0), items = arr)
    }

    private const val MAX_REPORTED_APPS = 300

    fun collectSerial(): String? {
        val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { Build.getSerial() }.getOrNull()
        } else {
            @Suppress("DEPRECATION")
            runCatching { Build.SERIAL }.getOrNull()
        }
        return raw?.trim()?.takeUnless {
            it.isBlank() || it.equals(Build.UNKNOWN, ignoreCase = true)
        }?.take(255)
    }

    fun collectImeis(context: Context): Pair<String?, String?> {
        val tm = runCatching { context.getSystemService(TelephonyManager::class.java) }.getOrNull()
            ?: return null to null

        val candidates = mutableListOf<String?>()
        val slots = linkedSetOf(0, 1)

        // Include active SIM slot indices for dual-SIM/eSIM devices with non-default slot numbering.
        runCatching {
            val sm = context.getSystemService(SubscriptionManager::class.java)
            sm?.activeSubscriptionInfoList?.forEach { info ->
                if (info.simSlotIndex >= 0) slots.add(info.simSlotIndex)
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            slots.forEach { slot ->
                candidates.add(runCatching { tm.getImei(slot) }.getOrNull())
            }
            candidates.add(runCatching { tm.imei }.getOrNull())
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            slots.forEach { slot ->
                @Suppress("DEPRECATION")
                candidates.add(runCatching { tm.getDeviceId(slot) }.getOrNull())
            }
        }
        @Suppress("DEPRECATION")
        candidates.add(runCatching { tm.deviceId }.getOrNull())

        return compactDistinctImeis(candidates)
    }

    internal fun compactDistinctImeis(candidates: List<String?>): Pair<String?, String?> {
        val valid = candidates.mapNotNull { normalizeImei(it) }.distinct()
        return valid.getOrNull(0) to valid.getOrNull(1)
    }

    internal fun normalizeImei(raw: String?): String? {
        val digits = raw?.trim()?.filter(Char::isDigit).orEmpty()
        return digits.takeIf { it.length == 15 }
    }
}
