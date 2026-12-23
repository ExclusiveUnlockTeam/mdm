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
        val wifiSsid = wifi?.ssid?.trim()?.takeUnless {
            it.isEmpty() || it == WifiManager.UNKNOWN_SSID || it == "<unknown ssid>"
        }?.take(255)
        val wifiRssi = wifi?.rssi?.takeUnless { it <= -127 }
        val wifiLink = wifi?.linkSpeed?.takeIf { it > 0 }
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
            .put("installed_app_count", runCatching { context.packageManager.getInstalledApplications(0).size }.getOrDefault(0).coerceAtLeast(0))
            .put("wifi_ssid", wifiSsid ?: JSONObject.NULL)
            .put("wifi_rssi", wifiRssi ?: JSONObject.NULL)
            .put("wifi_link_mbps", wifiLink ?: JSONObject.NULL)
            .put("device_owner", isDeviceOwner)

        return Snapshot(batteryLevel, charging, volume, (brightness * 100f / 255).roundToInt().coerceIn(0, 100), metrics)
    }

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
