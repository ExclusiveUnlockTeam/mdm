package com.mdm.agent.storage

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.mdm.agent.api.models.Policy
import org.json.JSONObject

class SecureStorage(context: Context) {
    private val prefs = EncryptedSharedPreferences.create(
        context,
        "mymdm_secure",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    fun saveEnrollment(
        serverUrl: String,
        deviceId: String,
        credential: String,
        policy: Policy,
        enrolledViaQr: Boolean = false
    ) {
        val nextCount = tokenUsageCount() + 1
        check(prefs.edit()
            .putString("server_url", serverUrl)
            .putString("device_id", deviceId)
            .putString("credential", credential)
            .putString("policy", policy.toJson().toString())
            .putLong("last_sync", System.currentTimeMillis())
            .putInt("token_usage_count", nextCount)
            .putBoolean("enrolled_via_qr", enrolledViaQr)
            .commit()) { "Unable to persist enrollment" }
    }

    fun serverUrl(): String? = prefs.getString("server_url", null)
    fun deviceId(): String? = prefs.getString("device_id", null)
    fun credential(): String? = prefs.getString("credential", null)
    fun enrolledViaQr(): Boolean = prefs.getBoolean("enrolled_via_qr", false)
    fun tokenUsageCount(): Int = prefs.getInt("token_usage_count", if (hasEnrollment()) 1 else 0)
    fun savePolicy(policy: Policy) = prefs.edit().putString("policy", policy.toJson().toString()).putLong("last_sync", System.currentTimeMillis()).commit()
    fun policy(): Policy? = prefs.getString("policy", null)?.let { Policy.fromJson(JSONObject(it)) }
    fun policyJsonFormatted(): String? = prefs.getString("policy", null)?.let { raw ->
        runCatching { JSONObject(raw).toString(2) }.getOrDefault(raw)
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
    }
}
