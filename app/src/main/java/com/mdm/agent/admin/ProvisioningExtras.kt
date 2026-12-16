package com.mdm.agent.admin

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Parcelable
import android.os.PersistableBundle

data class ProvisioningExtras(
    val serverUrl: String,
    val enrollmentToken: String,
    val enableAdb: Boolean = false
)

object ProvisioningExtrasStore {
    private const val PREFS = "mdm_provisioning"
    private const val SERVER_URL = "server_url"
    private const val ENROLLMENT_TOKEN = "enrollment_token"
    private const val ENABLE_ADB = "enable_adb"

    // Claves que llegan en el QR de aprovisionamiento (com.mdm.agent y variantes estándar).
    private val SERVER_URL_KEYS = listOf(
        "com.mdm.agent.SERVER_URL",
        "server_url",
        "serverUrl",
        "base_url",
        "server"
    )
    private val TOKEN_KEYS = listOf(
        "com.mdm.agent.ENROLL_TOKEN",
        "enrollment_token",
        "enroll_token",
        "enrollmentToken",
        "token"
    )
    private val ENABLE_ADB_KEYS = listOf(
        "com.mdm.agent.ENABLE_ADB",
        "enable_adb",
        "enableAdb",
        "adb_enabled"
    )

    fun fromIntent(intent: Intent): ProvisioningExtras? {
        val persistable = persistableFromIntent(intent)
        if (persistable != null) fromPersistableBundle(persistable)?.let { return it }

        val bundles = listOfNotNull(
            intent.getBundleExtra(DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE),
            intent.extras
        )
        for (bundle in bundles) {
            val direct = fromBundle(bundle)
            if (direct != null) return direct
            @Suppress("DEPRECATION")
            val directPersistable = bundle.getParcelable<Parcelable>(
                DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE
            ) as? PersistableBundle
            if (directPersistable != null) fromPersistableBundle(directPersistable)?.let { return it }
            val nested = bundle.getBundle(DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE)
            if (nested != null) fromBundle(nested)?.let { return it }
        }
        return null
    }

    @Suppress("DEPRECATION")
    fun persistableFromIntent(intent: Intent): PersistableBundle? {
        val direct = intent.getParcelableExtra<Parcelable>(
            DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE
        ) as? PersistableBundle
        if (direct != null) return direct

        val bundleExtra = intent.getBundleExtra(DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE)
            ?: return null
        return bundleToPersistable(bundleExtra)
    }

    fun save(context: Context, extras: ProvisioningExtras) {
        context.deviceProtected().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(SERVER_URL, extras.serverUrl)
            .putString(ENROLLMENT_TOKEN, extras.enrollmentToken)
            .putBoolean(ENABLE_ADB, extras.enableAdb)
            .commit()
    }

    fun load(context: Context): ProvisioningExtras? {
        val prefs = context.deviceProtected().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val serverUrl = prefs.getString(SERVER_URL, null)?.takeIf { it.isNotBlank() }
            ?: com.mdm.agent.enrollment.EnrollmentManager.DEFAULT_SERVER_URL
        val token = prefs.getString(ENROLLMENT_TOKEN, null)
        val enableAdb = prefs.getBoolean(ENABLE_ADB, false)
        return if (!token.isNullOrBlank()) ProvisioningExtras(serverUrl, token, enableAdb) else null
    }

    fun clear(context: Context) {
        context.deviceProtected().getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().commit()
    }

    internal fun fromBundle(bundle: Bundle): ProvisioningExtras? {
        val serverUrl = SERVER_URL_KEYS.firstNotNullOfOrNull { key ->
            readBundleValueAsString(bundle, key)
        } ?: com.mdm.agent.enrollment.EnrollmentManager.DEFAULT_SERVER_URL
        val token = TOKEN_KEYS.firstNotNullOfOrNull { key ->
            readBundleValueAsString(bundle, key)
        }
        val enableAdb = ENABLE_ADB_KEYS.firstNotNullOfOrNull { key ->
            readBundleValueAsString(bundle, key)?.toBooleanFlag()
        } ?: false
        return if (!token.isNullOrBlank()) ProvisioningExtras(serverUrl, token, enableAdb) else null
    }

    internal fun fromPersistableBundle(bundle: PersistableBundle): ProvisioningExtras? {
        val serverUrl = SERVER_URL_KEYS.firstNotNullOfOrNull { key ->
            readPersistableValueAsString(bundle, key)
        } ?: com.mdm.agent.enrollment.EnrollmentManager.DEFAULT_SERVER_URL
        val token = TOKEN_KEYS.firstNotNullOfOrNull { key ->
            readPersistableValueAsString(bundle, key)
        }
        val enableAdb = ENABLE_ADB_KEYS.firstNotNullOfOrNull { key ->
            readPersistableValueAsString(bundle, key)?.toBooleanFlag()
        } ?: false
        return if (!token.isNullOrBlank()) ProvisioningExtras(serverUrl, token, enableAdb) else null
    }

    private fun String.toBooleanFlag(): Boolean? = when (trim().lowercase()) {
        "1", "true", "yes", "si", "on" -> true
        "0", "false", "no", "off" -> false
        else -> null
    }

    @Suppress("DEPRECATION")
    private fun readBundleValueAsString(bundle: Bundle, key: String): String? {
        if (!bundle.containsKey(key)) return null
        val value = bundle.get(key) ?: return null
        val str = value.toString().trim()
        return str.takeIf { it.isNotBlank() && it != "null" }
    }

    @Suppress("DEPRECATION")
    private fun readPersistableValueAsString(bundle: PersistableBundle, key: String): String? {
        if (!bundle.containsKey(key)) return null
        val value = bundle.get(key) ?: return null
        val str = value.toString().trim()
        return str.takeIf { it.isNotBlank() && it != "null" }
    }

    @Suppress("DEPRECATION")
    private fun bundleToPersistable(bundle: Bundle): PersistableBundle {
        val out = PersistableBundle()
        for (key in bundle.keySet()) {
            when (val v = bundle.get(key)) {
                is String -> out.putString(key, v)
                is Int -> out.putInt(key, v)
                is Long -> out.putLong(key, v)
                is Double -> out.putDouble(key, v)
                is Boolean -> out.putBoolean(key, v)
            }
        }
        return out
    }

    private fun Context.deviceProtected(): Context = createDeviceProtectedStorageContext()
}
