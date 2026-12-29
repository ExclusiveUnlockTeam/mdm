package com.mdm.agent.enrollment

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.os.Build
import com.mdm.agent.BuildConfig
import com.mdm.agent.admin.AdminReceiver
import com.mdm.agent.admin.AntiBypassManager
import com.mdm.agent.admin.AntiResetGuard
import com.mdm.agent.admin.DeviceAdminHelper
import com.mdm.agent.admin.PolicyManager
import com.mdm.agent.admin.ProvisioningExtrasStore
import com.mdm.agent.vpn.Prefs
import com.mdm.agent.api.MyMDMApi
import com.mdm.agent.api.ServerHttpException
import com.mdm.agent.api.models.Policy
import com.mdm.agent.api.models.optNonNullStringOf
import com.mdm.agent.storage.SecureStorage
import com.mdm.agent.sync.DeviceSyncManager
import com.mdm.agent.sync.DeviceSyncService
import com.mdm.agent.sync.DeviceTelemetry
import org.json.JSONObject
import java.net.URI
import java.util.Locale

data class EnrollmentRecord(
    val serverUrl: String,
    val deviceId: String,
    val policyRevision: Int,
    val lastSyncMs: Long,
    val tokenUsageCount: Int,
    val lastValidPolicyJson: String,
    val organizationName: String,
    val enrolledViaQr: Boolean = false,
)

sealed interface EnrollmentResult {
    data class Success(val policy: Policy, val message: String) : EnrollmentResult
    data class Failure(val message: String) : EnrollmentResult
}

class EnrollmentManager(private val context: Context) {
    private val appContext = context.applicationContext
    private val storage = SecureStorage(appContext)

    fun enroll(serverUrl: String, token: String, fromProvisioning: Boolean = false): Policy {
        return enrollDetailedInternal(serverUrl, token, fromProvisioning).first
    }

    private fun enrollDetailedInternal(
        serverUrl: String,
        token: String,
        fromProvisioning: Boolean
    ): Pair<Policy, String?> {
        val normalizedUrl = normalizeServerUrl(serverUrl)
            ?: throw IllegalArgumentException("URL de servidor inválida")
        val cleanToken = if (fromProvisioning) {
            token.trim()
        } else {
            token.trim().uppercase(Locale.US)
        }
        require(isValidCredential(cleanToken, fromProvisioning)) {
            if (fromProvisioning) INVALID_PROVISIONING_MESSAGE else INVALID_CODE_MESSAGE
        }
        val policyManager = PolicyManager(appContext)
        if (policyManager.isDeviceOwner()) {
            policyManager.prepareAgentPermissions()
        }
        val (imei1, imei2) = DeviceTelemetry.collectImeis(appContext)
        val response = MyMDMApi(normalizedUrl).enrollDetailed(
            token = cleanToken,
            imei = imei1,
            imei2 = imei2,
        )
        storage.saveEnrollment(
            serverUrl = normalizedUrl,
            deviceId = response.deviceId,
            credential = response.deviceToken,
            policy = response.policy,
            enrolledViaQr = fromProvisioning,
        )
        return response.policy to response.serverMessage
    }

    /**
     * fromProvisioning = true  -> viene del QR (extras del aprovisionamiento): acepta token largo o código de 12 caracteres.
     * fromProvisioning = false -> ingreso manual: solo código alfanumérico de 12 caracteres.
     * Si rawTokenOrPayload es un JSON de QR, se trata como aprovisionamiento.
     */
    fun enrollWithToken(
        rawServerUrl: String = DEFAULT_SERVER_URL,
        rawTokenOrPayload: String,
        fromProvisioning: Boolean = false,
        promptDeviceAdmin: Boolean = true,
    ): EnrollmentResult {
        val parsed = parseProvisioningPayload(rawTokenOrPayload)
        val fromPayload = parsed.second != null
        val provisioning = fromProvisioning || fromPayload

        val effectiveServer = parsed.first?.takeIf { it.isNotBlank() }
            ?: rawServerUrl.takeIf { it.isNotBlank() }
            ?: DEFAULT_SERVER_URL
        val effectiveToken = (parsed.second?.takeIf { it.isNotBlank() } ?: rawTokenOrPayload).trim()

        val normalizedUrl = normalizeServerUrl(effectiveServer)
        if (normalizedUrl == null) {
            if (!storage.hasEnrollment()) cancelFailedEnrollment()
            return EnrollmentResult.Failure("URL de servidor inválida.")
        }
        if (!isValidCredential(effectiveToken, provisioning)) {
            if (!storage.hasEnrollment()) cancelFailedEnrollment()
            return EnrollmentResult.Failure(
                if (provisioning) INVALID_PROVISIONING_MESSAGE else INVALID_CODE_MESSAGE
            )
        }

        val hadEnrollmentBefore = storage.hasEnrollment()
        return runCatching {
            val (policy, serverMessage) = enrollDetailedInternal(normalizedUrl, effectiveToken, provisioning)
            ProvisioningExtrasStore.clear(appContext)
            applyEnrolledPolicyAndStartSync(
                policy = policy,
                launchKiosk = false,
                resumeKiosk = true,
                applyAntiResetAndWatchdog = false,
                scanPackagesAsync = true,
                forceImmediateSync = true,
                promptDeviceAdmin = promptDeviceAdmin,
            )
            val org = policy.organizationName.takeIf { it.isNotBlank() } ?: "MDM-EU"
            val msg = serverMessage?.takeIf { it.isNotBlank() }
                ?: "Dispositivo enrolado en $org (Política Rev. ${policy.revision})."
            EnrollmentResult.Success(
                policy = policy,
                message = msg
            )
        }.getOrElse { error ->
            if (!hadEnrollmentBefore || provisioning) {
                cancelFailedEnrollment()
            }
            EnrollmentResult.Failure(
                MyMDMApi.cleanExceptionMessage(
                    error,
                    "No se pudo completar el enrolamiento con el servidor."
                )
            )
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
            lastValidPolicyJson = "{}",
            organizationName = policy?.organizationName.orEmpty(),
            enrolledViaQr = storage.enrolledViaQr(),
        )
    }

    fun applyEnrolledPolicyAndStartSync(
        policy: Policy,
        launchKiosk: Boolean = false,
        resumeKiosk: Boolean = false,
        applyAntiResetAndWatchdog: Boolean = false,
        scanPackagesAsync: Boolean = true,
        forceImmediateSync: Boolean = true,
        promptDeviceAdmin: Boolean = true,
    ) {
        val policyManager = PolicyManager(appContext)
        if (policyManager.isDeviceOwner()) {
            if (resumeKiosk) policyManager.resumeKiosk()
            if (applyAntiResetAndWatchdog) {
                AntiResetGuard.activateBasicRestrictionsOnly(appContext)
            }
            policyManager.apply(policy, launchKiosk = launchKiosk)
            if (applyAntiResetAndWatchdog) {
                AntiResetGuard.activateQrAntiResetLock(appContext)
            }
            if (scanPackagesAsync) {
                com.mdm.agent.vpn.MdmPackageDnsMonitor.scanAllPackagesAndSessionsAsync(appContext)
            } else {
                com.mdm.agent.vpn.MdmPackageDnsMonitor.scanAllPackagesAndSessions(appContext)
            }
            if (applyAntiResetAndWatchdog) {
                com.mdm.agent.admin.AntiBypassManager.enforce(appContext, policy)
            }
        } else if (promptDeviceAdmin) {
            DeviceAdminHelper.ensure(appContext, policy)
        } else {
            DeviceAdminHelper.recordPromptNow(appContext)
        }
        DeviceSyncService.start(appContext, forceImmediate = forceImmediateSync)
    }

    fun clearEnrollment() {
        storage.clearEnrollment()
        ProvisioningExtrasStore.clear(appContext)
    }

    /**
     * Cancels an unsuccessful or aborted enrollment, wiping any stored credentials,
     * provisioning extras, scheduled syncs, kiosk home state, and anti-reset restrictions.
     */
    fun cancelFailedEnrollment() {
        runCatching { storage.clearEnrollment() }
        runCatching { ProvisioningExtrasStore.clear(appContext) }
        runCatching { DeviceSyncManager.cancelScheduled(appContext) }
        runCatching { AntiResetGuard.deactivateForCancelledEnrollment(appContext) }
        runCatching { PolicyManager(appContext).clearConfigurationOnCancelledEnrollment() }
    }

    /**
     * Fully unenrolls the device after PIN authorization: clears credentials, stops sync
     * and watchdog services, disables kiosk and standalone launcher, lifts restrictions
     * and uninstall/force-stop blocks, and optionally clears Device Owner.
     */
    fun unenrollDevice(clearDeviceOwner: Boolean = false): Result<Unit> = runCatching {
        runCatching { Prefs(appContext).curatedLauncherEnabled = false }
        runCatching { storage.clearEnrollment() }
        runCatching { ProvisioningExtrasStore.clear(appContext) }
        runCatching { DeviceSyncManager.cancelScheduled(appContext) }
        runCatching { appContext.stopService(Intent(appContext, DeviceSyncService::class.java)) }
        runCatching { AntiBypassManager.cancelWatchdog(appContext) }
        runCatching { AntiResetGuard.deactivateForCancelledEnrollment(appContext) }
        runCatching { PolicyManager(appContext).clearConfigurationOnCancelledEnrollment() }
        if (clearDeviceOwner) {
            val dpm = appContext.getSystemService(DevicePolicyManager::class.java)
            if (dpm != null && dpm.isDeviceOwnerApp(appContext.packageName)) {
                val admin = AdminReceiver.getComponentName(appContext)
                runCatching { dpm.setUninstallBlocked(admin, appContext.packageName, false) }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    runCatching { dpm.setUserControlDisabledPackages(admin, emptyList()) }
                }
                @Suppress("DEPRECATION")
                dpm.clearDeviceOwnerApp(appContext.packageName)
            }
        }
    }

    companion object {
        fun isFatalEnrollmentRejection(error: Throwable): Boolean {
            if (error is IllegalArgumentException) return true
            val http = (error as? ServerHttpException)?.statusCode ?: return false
            return http in setOf(400, 401, 403, 404, 409, 410, 422)
        }
        const val DEFAULT_SERVER_URL = "https://exclusiveunlock.xyz"
        const val TOKEN_LENGTH = 12

        private const val INVALID_CODE_MESSAGE =
            "El código debe ser exactamente de 12 caracteres alfanuméricos."
        private const val INVALID_PROVISIONING_MESSAGE =
            "El token del QR no es válido."

        private val ALPHANUMERIC_CODE_REGEX = Regex("^[A-Za-z0-9]{$TOKEN_LENGTH}$")
        private val LONG_TOKEN_REGEX = Regex("^[A-Za-z0-9_.~+/=-]{16,256}$")

        fun normalizeLicenseCode(raw: String): String =
            raw.filter { it.isLetterOrDigit() }.uppercase(Locale.US).take(TOKEN_LENGTH)

        /** Ingreso manual: solo código alfanumérico de 12 caracteres. */
        fun isValidEnrollmentToken(raw: String): Boolean =
            ALPHANUMERIC_CODE_REGEX.matches(raw.trim())

        /** Aprovisionamiento por QR: token largo o código alfanumérico de 12 caracteres. */
        fun isValidProvisioningToken(raw: String): Boolean {
            val value = raw.trim()
            return ALPHANUMERIC_CODE_REGEX.matches(value) || LONG_TOKEN_REGEX.matches(value)
        }

        fun isValidCredential(raw: String, fromProvisioning: Boolean): Boolean =
            if (fromProvisioning) isValidProvisioningToken(raw) else isValidEnrollmentToken(raw)

        fun shouldHideTokenOption(
            isEnrolled: Boolean,
            enrolledViaQr: Boolean,
            hasQrProvisioningExtras: Boolean,
            isDeviceOwner: Boolean = false,
            antiResetLockActive: Boolean = false,
        ): Boolean {
            if (hasQrProvisioningExtras) return true
            return isEnrolled && (enrolledViaQr || (isDeviceOwner && antiResetLockActive))
        }

        /**
         * Shows the one-time 12-character code gate only for manual installs that were
         * not provisioned via QR or assigned as Device Owner via ADB/QR and have not
         * yet unlocked access once.
         */
        fun shouldRequireManualCodeGate(
            isDeviceOwner: Boolean,
            hasEnrollment: Boolean,
            hasQrProvisioningExtras: Boolean,
            isManualCodeUnlocked: Boolean,
            enrolledViaQr: Boolean = false,
        ): Boolean = !(isDeviceOwner || hasEnrollment || hasQrProvisioningExtras || enrolledViaQr || isManualCodeUnlocked)

        private const val OFFICIAL_HOST = "exclusiveunlock.xyz"

        fun isAllowedOfficialHost(host: String): Boolean {
            val normalized = host.lowercase(Locale.US)
            return normalized == OFFICIAL_HOST || normalized.endsWith(".$OFFICIAL_HOST")
        }

        fun normalizeServerUrl(
            raw: String,
            allowCustomHost: Boolean = BuildConfig.DEBUG
        ): String? {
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
                val scheme = uri.scheme?.lowercase(Locale.US)
                val host = uri.host?.lowercase(Locale.US)
                if (host.isNullOrBlank() || uri.userInfo != null) return@runCatching null
                val isLoopback = host == "localhost" || host == "127.0.0.1" || host == "10.0.2.2"
                val schemeAllowed = scheme == "https" || (allowCustomHost && scheme == "http" && isLoopback)
                val hostAllowed = allowCustomHost || isAllowedOfficialHost(host)
                if (schemeAllowed && hostAllowed) {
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
                val server = extras.optNonNullStringOf(
                    "com.mdm.agent.SERVER_URL", "server_url", "serverUrl", "base_url", "server"
                )
                val token = extras.optNonNullStringOf(
                    "com.mdm.agent.ENROLL_TOKEN", "enrollment_token", "enroll_token", "enrollmentToken", "token"
                )
                server to token
            }.getOrDefault(null to null)
        }
    }
}
