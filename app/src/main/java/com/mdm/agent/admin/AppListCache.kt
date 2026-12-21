package com.mdm.agent.admin

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

object AppListCache {
    private const val PREFS_NAME = "app_list_cache_prefs"
    private const val KEY_CACHED_APPS = "cached_apps_v2"

    fun load(context: Context): List<ManagedAppRule> {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_CACHED_APPS, null)
            ?: return emptyList()
        return decodeJson(raw)
    }

    fun save(context: Context, apps: List<ManagedAppRule>) {
        runCatching {
            val encoded = encodeJson(apps)
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_CACHED_APPS, encoded)
                .apply()
        }
    }

    fun removePackage(context: Context, packageName: String) {
        val current = load(context)
        if (current.isEmpty()) return
        val next = current.filterNot { it.packageName == packageName }
        if (next.size != current.size) {
            save(context, next)
        }
    }

    fun updatePackageRule(
        context: Context,
        packageName: String,
        transform: (ManagedAppRule) -> ManagedAppRule
    ) {
        val current = load(context)
        if (current.isEmpty()) return
        var changed = false
        val next = current.map { rule ->
            if (rule.packageName == packageName) {
                changed = true
                transform(rule)
            } else {
                rule
            }
        }
        if (changed) {
            save(context, next)
        }
    }

    internal fun encodeJson(apps: List<ManagedAppRule>): String {
        val array = JSONArray()
        apps.forEach { app ->
            array.put(
                JSONObject().apply {
                    put("packageName", app.packageName)
                    put("label", app.label)
                    put("isSystemApp", app.isSystemApp)
                    put("blockWifi", app.blockWifi)
                    put("blockMobile", app.blockMobile)
                    put("blacklistAction", app.blacklistAction.name)
                    put("versionName", app.versionName)
                    put("sourceApkPath", app.sourceApkPath)
                    put("hasLauncherIcon", app.hasLauncherIcon)
                    put("isThreatDetected", app.isThreatDetected)
                    put("hasDeviceAdmin", app.hasDeviceAdmin)
                    put("isManualBlacklist", app.isManualBlacklist)
                    put("isProtectedCore", app.isProtectedCore)
                    put("isHiddenInOs", app.isHiddenInOs)
                    put("isSuspendedInOs", app.isSuspendedInOs)
                }
            )
        }
        return array.toString()
    }

    internal fun decodeJson(raw: String): List<ManagedAppRule> = runCatching {
        val array = JSONArray(raw)
        val result = ArrayList<ManagedAppRule>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val pkg = obj.optString("packageName").trim()
            if (pkg.isEmpty()) continue
            val action = runCatching {
                BlacklistAction.valueOf(obj.optString("blacklistAction", BlacklistAction.NONE.name))
            }.getOrDefault(BlacklistAction.NONE)
            result.add(
                ManagedAppRule(
                    packageName = pkg,
                    label = obj.optString("label", pkg).ifBlank { pkg },
                    isSystemApp = obj.optBoolean("isSystemApp", false),
                    blockWifi = obj.optBoolean("blockWifi", false),
                    blockMobile = obj.optBoolean("blockMobile", false),
                    blacklistAction = action,
                    versionName = obj.optString("versionName", ""),
                    sourceApkPath = obj.optString("sourceApkPath", ""),
                    hasLauncherIcon = obj.optBoolean("hasLauncherIcon", true),
                    isThreatDetected = obj.optBoolean("isThreatDetected", false),
                    hasDeviceAdmin = obj.optBoolean("hasDeviceAdmin", false),
                    isManualBlacklist = obj.optBoolean("isManualBlacklist", false),
                    isProtectedCore = obj.optBoolean("isProtectedCore", false),
                    isHiddenInOs = obj.optBoolean("isHiddenInOs", false),
                    isSuspendedInOs = obj.optBoolean("isSuspendedInOs", false),
                )
            )
        }
        result
    }.getOrDefault(emptyList())
}
