package com.mdm.agent.enrollment

import android.app.admin.DevicePolicyManager
import android.content.Context
import com.mdm.agent.admin.AntiResetGuard
import com.mdm.agent.admin.DeviceAdminHelper
import com.mdm.agent.admin.PolicyManager
import com.mdm.agent.admin.ProvisioningExtrasStore
import com.mdm.agent.api.MyMDMApi
import com.mdm.agent.api.ServerHttpException
import com.mdm.agent.api.models.Policy
import com.mdm.agent.storage.SecureStorage
import com.mdm.agent.sync.DeviceSyncManager
import com.mdm.agent.sync.DeviceSyncService
import com.mdm.agent.sync.DeviceTelemetry
import android.os.Build
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale
import javax.net.ssl.HttpsURLConnection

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

data class LicenseServerCheckResult(
    val ok: Boolean,
    val statusCode: Int,
    val message: String,
    val license: String? = null,
    val latencyMs: Long = 0L,
)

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
        val cleanToken = token.trim()
        require(isValidCredential(cleanToken, fromProvisioning)) {
            if (fromProvisioning) INVALID_PROVISIONING_MESSAGE else INVALID_CODE_MESSAGE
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
        fromProvisioning: Boolean = false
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
            val policyManager = PolicyManager(appContext)
            if (policyManager.isDeviceOwner()) {
                policyManager.resumeKiosk()
                policyManager.apply(policy, launchKiosk = false)
                com.mdm.agent.vpn.MdmPackageDnsMonitor.scanAllPackagesAndSessionsAsync(appContext)
            } else {
                DeviceAdminHelper.ensure(appContext, policy)
            }
            ProvisioningExtrasStore.clear(appContext)
            DeviceSyncService.start(appContext)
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
            lastValidPolicyJson = storage.policyJsonFormatted() ?: "{}",
            organizationName = policy?.organizationName.orEmpty(),
            enrolledViaQr = storage.enrolledViaQr(),
        )
    }

    fun applyStoredPolicyIfPresent(): Boolean {
        val policy = storage.policy() ?: return false
        val policyManager = PolicyManager(appContext)
        if (!policyManager.isDeviceOwner()) {
            DeviceAdminHelper.ensure(appContext, policy)
            return false
        }
        policyManager.resumeKiosk()
        policyManager.apply(policy, launchKiosk = false)
        return true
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
     * Verificación independiente del servidor de licencias vía HTTPS estricto (TLS del sistema).
     * No omite validación de certificados ni descarga/ejecuta código remoto.
     */
    fun verifyLicenseServer(
        rawCode: String? = null,
        serverUrl: String = LICENSE_SERVER_URL,
    ): LicenseServerCheckResult {
        val cleanUrl = serverUrl.trim()
        if (!isSafeLicenseServerUrl(cleanUrl)) {
            return LicenseServerCheckResult(
                ok = false,
                statusCode = -1,
                message = "URL del servidor de licencias inválida (se requiere HTTPS)."
            )
        }
        val cleanCode = rawCode?.trim()?.uppercase(Locale.US)?.takeIf { it.isNotEmpty() }
        if (cleanCode != null && !isValidEnrollmentToken(cleanCode)) {
            return LicenseServerCheckResult(
                ok = false,
                statusCode = -1,
                message = INVALID_CODE_MESSAGE
            )
        }

        val action = if (cleanCode != null) "v1/activate" else "v1/enroll"
        val endpoint = "$cleanUrl?action=${URLEncoder.encode(action, StandardCharsets.UTF_8.name())}"
        val fingerprint = deviceFingerprint()
        val serial = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Build.getSerial() else ""
        }.getOrDefault("").takeUnless { it.equals(Build.UNKNOWN, ignoreCase = true) }.orEmpty()
        val model = "${Build.MANUFACTURER.orEmpty()} ${Build.MODEL.orEmpty()}".trim()

        val body = JSONObject().apply {
            if (cleanCode != null) put("code", cleanCode)
            put("fingerprint", fingerprint)
            put("serial", serial)
            put("model", model)
        }

        val startedAt = System.currentTimeMillis()
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                if (this is HttpsURLConnection) {
                    instanceFollowRedirects = false
                }
                requestMethod = "POST"
                connectTimeout = LICENSE_CONNECT_TIMEOUT_MS
                readTimeout = LICENSE_READ_TIMEOUT_MS
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
            }
            val payload = body.toString().toByteArray(StandardCharsets.UTF_8)
            conn.setFixedLengthStreamingMode(payload.size)
            conn.outputStream.use { it.write(payload) }

            val code = conn.responseCode
            val stream = if (code >= 400) conn.errorStream else conn.inputStream
            val raw = readStream(stream)
            val latency = (System.currentTimeMillis() - startedAt).coerceAtLeast(0L)

            val json = try {
                JSONObject(raw)
            } catch (_: JSONException) {
                val snippet = raw.replace(Regex("\\s+"), " ").trim().take(120).ifBlank { "sin respuesta" }
                return LicenseServerCheckResult(
                    ok = false,
                    statusCode = code,
                    message = "Servidor respondió HTTP $code: $snippet",
                    latencyMs = latency
                )
            }

            val okFlag = json.optBoolean("ok", false)
            if (code in 200..299 && okFlag) {
                val license = json.optString("license").takeIf { it.isNotBlank() && it != "null" }
                val msg = when {
                    license != null && cleanCode != null -> "Servidor verificado · Licencia válida (${latency} ms)."
                    else -> "Servidor verificado y activo (HTTP $code · ${latency} ms)."
                }
                LicenseServerCheckResult(
                    ok = true,
                    statusCode = code,
                    message = msg,
                    license = license,
                    latencyMs = latency
                )
            } else {
                val err = json.optString("error").takeIf { it.isNotBlank() && it != "null" } ?: "error desconocido"
                val statusNote = if (cleanCode == null && code in 400..499) {
                    "Servidor activo (HTTP $code · ${latency} ms): $err"
                } else {
                    "Servidor respondió HTTP $code (${latency} ms): $err"
                }
                LicenseServerCheckResult(
                    ok = false,
                    statusCode = code,
                    message = statusNote,
                    latencyMs = latency
                )
            }
        } catch (t: Throwable) {
            val latency = (System.currentTimeMillis() - startedAt).coerceAtLeast(0L)
            LicenseServerCheckResult(
                ok = false,
                statusCode = -1,
                message = MyMDMApi.cleanExceptionMessage(
                    t,
                    "No se pudo verificar el servidor de licencias."
                ),
                latencyMs = latency
            )
        } finally {
            conn?.disconnect()
        }
    }

    private fun deviceFingerprint(): String {
        val raw = "${Build.BOARD}|${Build.BRAND}|${Build.DEVICE}|${Build.MODEL}|${Build.FINGERPRINT}|${appContext.packageName}"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }

    private fun readStream(stream: InputStream?): String {
        if (stream == null) return "{}"
        return stream.use { input ->
            ByteArrayOutputStream().use { out ->
                val buffer = ByteArray(4096)
                var total = 0
                while (total < MAX_RESPONSE_BYTES) {
                    val read = input.read(buffer, 0, minOf(buffer.size, MAX_RESPONSE_BYTES - total))
                    if (read <= 0) break
                    out.write(buffer, 0, read)
                    total += read
                }
                out.toString(StandardCharsets.UTF_8.name())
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
        const val LICENSE_SERVER_URL = "https://exclusiveunlock.xyz/v1/license.php"
        const val TOKEN_LENGTH = 12
        private const val LICENSE_CONNECT_TIMEOUT_MS = 15_000
        private const val LICENSE_READ_TIMEOUT_MS = 30_000
        private const val MAX_RESPONSE_BYTES = 64 * 1024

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

        internal fun isSafeLicenseServerUrl(raw: String): Boolean = runCatching {
            val uri = URI(raw.trim())
            val scheme = uri.scheme?.lowercase(Locale.US)
            val host = uri.host?.lowercase(Locale.US)
            scheme == "https" && !host.isNullOrBlank() && uri.userInfo == null
        }.getOrDefault(false)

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
                val host = uri.host?.lowercase()
                if (host.isNullOrBlank()) return@runCatching null
                val isLoopback = host == "localhost" || host == "127.0.0.1" || host == "10.0.2.2"
                if (scheme == "https" || (scheme == "http" && isLoopback)) {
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
                val server = listOf(
                    "com.mdm.agent.SERVER_URL",
                    "server_url",
                    "serverUrl",
                    "base_url",
                    "server"
                ).firstNotNullOfOrNull { key ->
                    if (extras.has(key) && !extras.isNull(key)) {
                        extras.opt(key)?.toString()?.trim()?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
                    } else null
                }
                val token = listOf(
                    "com.mdm.agent.ENROLL_TOKEN",
                    "enrollment_token",
                    "enroll_token",
                    "enrollmentToken",
                    "token"
                ).firstNotNullOfOrNull { key ->
                    if (extras.has(key) && !extras.isNull(key)) {
                        extras.opt(key)?.toString()?.trim()?.takeIf { it.isNotBlank() && it != "null" }
                    } else null
                }
                server to token
            }.getOrDefault(null to null)
        }
    }
}
