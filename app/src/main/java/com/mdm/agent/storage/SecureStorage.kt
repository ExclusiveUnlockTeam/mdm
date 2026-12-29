package com.mdm.agent.storage

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.mdm.agent.api.models.Policy
import org.json.JSONObject

class SecureStorage(context: Context) {
    private val prefs = getOrCreatePrefs(context.applicationContext)

    fun saveEnrollment(
        serverUrl: String,
        deviceId: String,
        credential: String,
        policy: Policy,
        enrolledViaQr: Boolean = false
    ) {
        val nextCount = tokenUsageCount() + 1
        val policyJson = policy.toJson().toString()
        check(prefs.edit()
            .putString("server_url", serverUrl)
            .putString("device_id", deviceId)
            .putString("credential", credential)
            .putString("policy", policyJson)
            .putLong("last_sync", System.currentTimeMillis())
            .putInt("token_usage_count", nextCount)
            .putBoolean("enrolled_via_qr", enrolledViaQr)
            .commit()) { "Unable to persist enrollment" }
        cachedPolicyRaw = policyJson
        cachedPolicy = policy
    }

    fun serverUrl(): String? = prefs.getString("server_url", null)
    fun deviceId(): String? = prefs.getString("device_id", null)
    fun credential(): String? = prefs.getString("credential", null)
    fun enrolledViaQr(): Boolean = prefs.getBoolean("enrolled_via_qr", false)
    fun tokenUsageCount(): Int = prefs.getInt("token_usage_count", if (hasEnrollment()) 1 else 0)
    fun savePolicy(policy: Policy): Boolean {
        val policyJson = policy.toJson().toString()
        val ok = prefs.edit().putString("policy", policyJson).putLong("last_sync", System.currentTimeMillis()).commit()
        if (ok) {
            cachedPolicyRaw = policyJson
            cachedPolicy = policy
        }
        return ok
    }
    fun policy(): Policy? {
        val raw = prefs.getString("policy", null) ?: run {
            cachedPolicyRaw = null
            cachedPolicy = null
            return null
        }
        val existing = cachedPolicy
        if (existing != null && cachedPolicyRaw == raw) return existing
        val parsed = Policy.fromJson(JSONObject(raw))
        cachedPolicyRaw = raw
        cachedPolicy = parsed
        return parsed
    }
    fun lastSync(): Long = prefs.getLong("last_sync", 0L)
    fun markSynced() = prefs.edit().putLong("last_sync", System.currentTimeMillis()).commit()
    fun hasEnrollment(): Boolean = serverUrl() != null && credential() != null
    fun markManualCodeUnlocked(licenseRef: String? = null) {
        val editor = prefs.edit()
            .putBoolean("manual_code_unlocked", true)
            .putLong("manual_unlocked_at", System.currentTimeMillis())
        if (!licenseRef.isNullOrBlank()) {
            editor.putString("manual_license_ref", licenseRef.trim().take(256))
        }
        check(editor.commit()) { "Unable to persist manual unlock" }
    }
    fun isManualCodeUnlocked(): Boolean = prefs.getBoolean("manual_code_unlocked", false)
    fun manualLicenseRef(): String? = prefs.getString("manual_license_ref", null)
    fun savePendingUpdateCommand(id: String?) = prefs.edit().putString("pending_update_command", id).commit()
    fun pendingUpdateCommand(): String? = prefs.getString("pending_update_command", null)
    fun unenrollPinHash(): String? = prefs.getString("unenroll_pin_hash", null)
    fun saveUnenrollPinHash(encodedHash: String): Boolean =
        prefs.edit().putString("unenroll_pin_hash", encodedHash).commit()

    fun clearEnrollment() {
        check(prefs.edit()
            .remove("server_url")
            .remove("device_id")
            .remove("credential")
            .remove("policy")
            .remove("last_sync")
            .remove("token_usage_count")
            .remove("enrolled_via_qr")
            .remove("pending_update_command")
            .commit()) { "Unable to clear enrollment" }
        cachedPolicyRaw = null
        cachedPolicy = null
    }

    companion object {
        private const val PRIMARY_STORE_NAME = "mymdm_secure"
        const val STORE_PIN_ATTEMPTS = "mdm_pin_attempts_secure"
        const val STORE_KIOSK_SESSION = "kiosk_session_secure"
        const val STORE_SYNC_STATE = "mdm_sync_secure"

        @Volatile
        private var cachedPolicyRaw: String? = null
        @Volatile
        private var cachedPolicy: Policy? = null
        @Volatile
        private var masterKey: MasterKey? = null
        private val storeCache = java.util.concurrent.ConcurrentHashMap<String, android.content.SharedPreferences>()

        private fun getOrCreateMasterKey(appContext: Context): MasterKey =
            masterKey ?: synchronized(this) {
                masterKey ?: MasterKey.Builder(appContext)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()
                    .also { masterKey = it }
            }

        private fun getOrCreatePrefs(appContext: Context): android.content.SharedPreferences =
            getEncryptedPrefs(appContext, PRIMARY_STORE_NAME)

        /**
         * Returns a cached AES256-encrypted [android.content.SharedPreferences] instance.
         * When [legacyPlainName] is supplied and contains entries, migrates them once and
         * wipes the plaintext store after successful commit.
         */
        fun getEncryptedPrefs(
            context: Context,
            storeName: String,
            legacyPlainName: String? = null,
        ): android.content.SharedPreferences {
            storeCache[storeName]?.let { return it }
            val appContext = context.applicationContext
            return synchronized(this) {
                storeCache[storeName]?.let { return it }
                val encrypted = EncryptedSharedPreferences.create(
                    appContext,
                    storeName,
                    getOrCreateMasterKey(appContext),
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
                )
                if (!legacyPlainName.isNullOrBlank()) {
                    migrateFromLegacyIfNeeded(appContext, legacyPlainName, encrypted)
                }
                storeCache[storeName] = encrypted
                encrypted
            }
        }

        private fun migrateFromLegacyIfNeeded(
            appContext: Context,
            legacyPlainName: String,
            target: android.content.SharedPreferences,
        ) {
            runCatching {
                val legacy = appContext.getSharedPreferences(legacyPlainName, Context.MODE_PRIVATE)
                val entries = legacy.all
                if (entries.isEmpty()) return
                val editor = target.edit()
                entries.forEach { (key, value) ->
                    if (!target.contains(key)) {
                        when (value) {
                            is Boolean -> editor.putBoolean(key, value)
                            is Int -> editor.putInt(key, value)
                            is Long -> editor.putLong(key, value)
                            is Float -> editor.putFloat(key, value)
                            is String -> editor.putString(key, value)
                            is Set<*> -> @Suppress("UNCHECKED_CAST") editor.putStringSet(
                                key,
                                value.filterIsInstance<String>().toSet()
                            )
                        }
                    }
                }
                if (editor.commit()) {
                    legacy.edit().clear().commit()
                }
            }.onFailure { err ->
                com.mdm.agent.core.MdmLogger.w("legacy prefs migration skipped for $legacyPlainName: ${err.message}")
            }
        }
    }
}
