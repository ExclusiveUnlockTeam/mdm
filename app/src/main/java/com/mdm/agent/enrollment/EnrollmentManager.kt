package com.mdm.agent.enrollment

import android.app.admin.DevicePolicyManager
import android.content.Context
import com.mdm.agent.admin.PolicyManager
import com.mdm.agent.admin.ProvisioningExtrasStore
import com.mdm.agent.api.MyMDMApi
import com.mdm.agent.api.models.Policy
import com.mdm.agent.storage.SecureStorage
import com.mdm.agent.sync.DeviceSyncService
import org.json.JSONObject
import java.net.URI

data class EnrollmentRecord(
    val serverUrl: String,
    val deviceId: String,
    val policyRevision: Int,
    val lastSyncMs: Long,
    val tokenUsageCount: Int,
    val lastValidPolicyJson: String,
    val organizationName: String,
)

sealed interface EnrollmentResult {
    data class Success(val policy: Policy, val message: String) : EnrollmentResult
    data class Failure(val message: String) : EnrollmentResult
}

class EnrollmentManager(private val context: Context) {
    private val appContext = context.applicationContext
    private val storage = SecureStorage(appContext)

    fun enroll(
        serverUrl: String,
        token: String,
        @Suppress("UNUSED_PARAMETER") fromProvisioning: Boolean = false
    ): Policy {
        val normalizedUrl = normalizeServerUrl(serverUrl)
            ?: throw IllegalArgumentException("URL de servidor inválida")
        val cleanToken = token.trim()
        require(isValidEnrollmentToken(cleanToken)) {
            "El token de enrolamiento debe tener exactamente $TOKEN_LENGTH dígitos numéricos"
        }
        val (deviceId, credentialAndPolicy) = MyMDMApi(normalizedUrl).enroll(cleanToken)
        val (credential, policy) = credentialAndPolicy
        storage.saveEnrollment(normalizedUrl, deviceId, credential, policy)
        return policy
    }

    fun enrollWithToken(
        rawServerUrl: String = DEFAULT_SERVER_URL,
        rawTokenOrPayload: String
    ): EnrollmentResult {
        val parsed = parseProvisioningPayload(rawTokenOrPayload)
        val effectiveServer = parsed.first?.takeIf { it.isNotBlank() }
            ?: rawServerUrl.takeIf { it.isNotBlank() }
            ?: DEFAULT_SERVER_URL
        val effectiveToken = (parsed.second?.takeIf { it.isNotBlank() } ?: rawTokenOrPayload).trim()

        val normalizedUrl = normalizeServerUrl(effectiveServer)
            ?: return EnrollmentResult.Failure("URL de servidor inválida.")
        if (!isValidEnrollmentToken(effectiveToken)) {
            return EnrollmentResult.Failure("El token de enrolamiento debe tener exactamente $TOKEN_LENGTH dígitos numéricos.")
        }

        return runCatching {
            val policy = enroll(normalizedUrl, effectiveToken)
            val policyManager = PolicyManager(appContext)
            if (policyManager.isDeviceOwner()) {
                policyManager.resumeKiosk()
                policyManager.apply(policy, launchKiosk = false)
            }
            ProvisioningExtrasStore.clear(appContext)
            DeviceSyncService.start(appContext)
            val org = policy.organizationName.takeIf { it.isNotBlank() } ?: "MDM-EU"
            EnrollmentResult.Success(
                policy = policy,
                message = "Dispositivo enrolado en $org (Política Rev. ${policy.revision})."
            )
        }.getOrElse { error ->
            EnrollmentResult.Failure(error.message ?: "No se pudo completar el enrolamiento con el servidor.")
        }
    }

    fun currentRecord(): EnrollmentRecord? {
        if (!storage.hasEnrollment()) return null
        val server = storage.serverUrl() ?: return null
        val deviceId = storage.deviceId() ?: return null
        val policy = storage.policy()
        return EnrollmentRecord(
            serverUrl = server,
            deviceId = deviceId,
            policyRevision = policy?.revision ?: 0,
            lastSyncMs = storage.lastSync(),
            tokenUsageCount = storage.tokenUsageCount(),
            lastValidPolicyJson = storage.policyJsonFormatted() ?: "{}",
            organizationName = policy?.organizationName.orEmpty(),
        )
    }

    fun applyStoredPolicyIfPresent(): Boolean {
        val policy = storage.policy() ?: return false
        val policyManager = PolicyManager(appContext)
        if (!policyManager.isDeviceOwner()) return false
        policyManager.resumeKiosk()
        policyManager.apply(policy, launchKiosk = false)
        return true
    }

    fun clearEnrollment() {
        storage.clearEnrollment()
        ProvisioningExtrasStore.clear(appContext)
    }

    companion object {
        const val DEFAULT_SERVER_URL = "https://exclusiveunlock.xyz"
        const val TOKEN_LENGTH = 6
        private val SIX_DIGIT_TOKEN_REGEX = Regex("^\\d{$TOKEN_LENGTH}$")

        fun isValidEnrollmentToken(raw: String): Boolean =
            SIX_DIGIT_TOKEN_REGEX.matches(raw.trim())

        fun normalizeServerUrl(raw: String): String? {
            val trimmed = raw.trim().trimEnd('/')
            if (trimmed.isBlank()) return null
            val candidate = if (trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true)
            ) {
                trimmed
            } else {
                "https://$trimmed"
            }
            return runCatching {
                val uri = URI(candidate)
                val scheme = uri.scheme?.lowercase()
                val host = uri.host
                if ((scheme == "http" || scheme == "https") && !host.isNullOrBlank()) {
                    candidate.trimEnd('/')
                } else {
                    null
                }
            }.getOrNull()
        }

        fun parseProvisioningPayload(raw: String): Pair<String?, String?> {
            val trimmed = raw.trim()
            if (!trimmed.startsWith("{")) return null to null
            return runCatching {
                val json = JSONObject(trimmed)
                val extras = json.optJSONObject(DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE) ?: json
                val server = listOf("com.mdmeu.agent.SERVER_URL", "server_url").firstNotNullOfOrNull { key ->
                    extras.optString(key).takeIf { it.isNotBlank() && it != "null" }
                }
                val token = listOf("com.mdmeu.agent.ENROLL_TOKEN", "enrollment_token").firstNotNullOfOrNull { key ->
                    extras.optString(key).takeIf { it.isNotBlank() && it != "null" }
                }
                server to token
            }.getOrDefault(null to null)
        }
    }
}
