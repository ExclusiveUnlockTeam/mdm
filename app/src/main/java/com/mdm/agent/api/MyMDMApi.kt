package com.mdm.agent.api

import android.os.Build
import com.mdm.agent.BuildConfig
import com.mdm.agent.api.models.Policy
import com.mdm.agent.core.RetryPolicy
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.ProtocolException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import java.security.MessageDigest
import javax.net.ssl.SSLException

class ServerHttpException(
    val statusCode: Int,
    message: String,
    val retryAfterMs: Long? = null,
) : IllegalStateException(message)

data class EnrollApiResponse(
    val deviceId: String,
    val deviceToken: String,
    val policy: Policy,
    val serverMessage: String? = null
)

class MyMDMApi(private val serverUrl: String, private val credential: String? = null) {

    fun enroll(token: String): Pair<String, Pair<String, Policy>> {
        val details = enrollDetailed(token)
        return details.deviceId to (details.deviceToken to details.policy)
    }

    fun enrollDetailed(
        token: String,
        imei: String? = null,
        imei2: String? = null,
    ): EnrollApiResponse {
        val (cleanImei, cleanImei2) = com.mdm.agent.sync.DeviceTelemetry.compactDistinctImeis(
            listOf(imei, imei2)
        )
        val body = JSONObject()
            .put("enrollment_token", token.trim().take(255))
            .put("manufacturer", Build.MANUFACTURER?.trim()?.take(255).orEmpty())
            .put("model", Build.MODEL?.trim()?.take(255).orEmpty())
            .put("android_version", Build.VERSION.RELEASE?.trim()?.take(255).orEmpty())
            .put("sdk_version", Build.VERSION.SDK_INT.coerceAtLeast(0))
            .put("agent_version", BuildConfig.VERSION_NAME.trim().take(255))
            .put("version_code", BuildConfig.VERSION_CODE.coerceAtLeast(0))
            .put("serial_number", serialNumber()?.take(255) ?: JSONObject.NULL)
            .put("imei", cleanImei ?: JSONObject.NULL)
            .put("imei2", cleanImei2 ?: JSONObject.NULL)
        val json = request("POST", "/api/device/enroll", body, false)
        val deviceId = json.optString("device_id").takeIf { it.isNotBlank() && it != "null" }
            ?: json.optString("id").takeIf { it.isNotBlank() && it != "null" }
            ?: error("Respuesta de enrolamiento sin identificador de dispositivo")
        val deviceToken = json.optString("device_token").takeIf { it.isNotBlank() && it != "null" }
            ?: json.optString("token").takeIf { it.isNotBlank() && it != "null" }
            ?: error("Respuesta de enrolamiento sin credencial del dispositivo")
        val policyObj = json.optJSONObject("policy")
        val policy = if (policyObj != null) {
            Policy.fromJson(policyObj)
        } else {
            Policy(
                revision = 0,
                kioskEnabled = false,
                kioskType = "web",
                url = "",
                allowedOrigins = emptyList(),
                orientation = "auto",
                keepScreenOn = true,
                adminPinEnabled = false,
                adminPinHash = null
            )
        }
        val serverMsg = extractPrimaryText(json)
        return EnrollApiResponse(
            deviceId = deviceId,
            deviceToken = deviceToken,
            policy = policy,
            serverMessage = serverMsg
        )
    }

    fun heartbeat(
        policyRevision: Int,
        kioskActive: Boolean,
        batteryLevel: Int?,
        batteryCharging: Boolean?,
        volumeLevel: Int,
        brightnessLevel: Int,
        metrics: JSONObject?
    ): JSONObject {
        val body = JSONObject()
            .put("agent_version", BuildConfig.VERSION_NAME)
            .put("version_code", BuildConfig.VERSION_CODE.coerceAtLeast(0))
            .put("android_version", Build.VERSION.RELEASE ?: "")
            .put("sdk_version", Build.VERSION.SDK_INT)
            .put("kiosk_active", kioskActive)
            .put("policy_revision", policyRevision)
            .put("battery_level", batteryLevel?.coerceIn(0, 100) ?: JSONObject.NULL)
            .put("battery_charging", batteryCharging ?: JSONObject.NULL)
            .put("volume_level", volumeLevel.coerceIn(0, 100))
            .put("brightness_level", brightnessLevel.coerceIn(0, 100))
        if (metrics != null) {
            body.put("metrics", metrics)
        }
        return request("POST", "/api/device/heartbeat", body, true)
    }

    fun commandStatus(id: String, status: String, error: String? = null, metrics: Map<String, Any?>? = null) {
        val body = buildCommandStatusPayload(id, status, error, metrics)
        request("POST", "/api/v1/device/command/status", body, true)
    }

    fun resetStatus(id: String, status: String, error: String? = null) {
        request("POST", "/api/device/reset/status", buildResetStatusPayload(id, status, error), true)
    }

    fun policy(): Policy = Policy.fromJson(request("GET", "/api/device/policy", null, true))

    fun postPolicyStatus(revision: Int, status: String, error: String?) {
        request("POST", "/api/device/policy/status", buildPolicyStatusPayload(revision, status, error), true)
    }

    fun agentUpdate(force: Boolean = false, commandId: String? = null): JSONObject {
        val version = URLEncoder.encode(BuildConfig.VERSION_NAME, "UTF-8")
        val command = commandId?.let { "&command_id=${URLEncoder.encode(it, "UTF-8")}" }.orEmpty()
        val path = "/api/v1/device/agent/update?agent_version=$version" +
            "&version_code=${BuildConfig.VERSION_CODE}&force=${if (force) 1 else 0}$command"
        return request("GET", path, null, true)
    }

    /**
     * Streams an APK directly to [destination] without buffering the full payload in memory,
     * returning the lowercase hex SHA-256 digest computed during transfer.
     */
    fun downloadToFile(url: String, destination: File): String = RetryPolicy.execute(
        maxAttempts = 3,
        shouldRetry = { e -> shouldRetryError(e, "GET") },
        delayMsForAttempt = { attempt, e -> retryDelayMs(attempt, (e as? ServerHttpException)?.retryAfterMs) },
    ) { attempt ->
        destination.parentFile?.mkdirs()
        val temporary = File(destination.parentFile, "${destination.name}.part")
        try {
            val conn = openGetFollowingRedirects(
                initialUrl = url,
                accept = "application/vnd.android.package-archive",
                auth = false,
                readTimeoutMs = DOWNLOAD_READ_TIMEOUT_MS,
                forceClose = attempt > 1
            )
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    val errStream = conn.errorStream ?: runCatching { conn.inputStream }.getOrNull()
                    val text = errStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    throw ServerHttpException(
                        code,
                        formatServerResponseMessage(code, text),
                        parseRetryAfterMs(conn.getHeaderField("Retry-After"))
                    )
                }
                val digest = MessageDigest.getInstance("SHA-256")
                conn.inputStream.use { input ->
                    FileOutputStream(temporary).use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                        }
                        output.fd.sync()
                    }
                }
                check(temporary.renameTo(destination) || runCatching {
                    temporary.copyTo(destination, overwrite = true)
                    temporary.delete()
                    true
                }.getOrDefault(false)) { "No se pudo finalizar la descarga del archivo" }
                digest.digest().joinToString("") { "%02x".format(it) }
            } finally {
                conn.disconnect()
            }
        } catch (e: Throwable) {
            temporary.delete()
            throw e
        }
    }

    fun download(url: String): ByteArray = RetryPolicy.execute(
        maxAttempts = 3,
        shouldRetry = { e -> shouldRetryError(e, "GET") },
        delayMsForAttempt = { attempt, e -> retryDelayMs(attempt, (e as? ServerHttpException)?.retryAfterMs) },
    ) { attempt ->
        val conn = openGetFollowingRedirects(
            initialUrl = url,
            accept = "application/vnd.android.package-archive",
            auth = false,
            readTimeoutMs = DOWNLOAD_READ_TIMEOUT_MS,
            forceClose = attempt > 1
        )
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                val errStream = conn.errorStream ?: runCatching { conn.inputStream }.getOrNull()
                val text = errStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                throw ServerHttpException(code, formatServerResponseMessage(code, text), parseRetryAfterMs(conn.getHeaderField("Retry-After")))
            }
            val buffer = ByteArrayOutputStream()
            conn.inputStream.use { input -> input.copyTo(buffer) }
            buffer.toByteArray()
        } finally {
            conn.disconnect()
        }
    }

    fun downloadLibrary(sha256: String, destination: File): String {
        val normalizedSha = sha256.trim().lowercase()
        require(normalizedSha.matches(Regex("^[a-f0-9]{64}$"))) { "Huella SHA-256 inválida" }
        val initialUrl = buildUrl("/api/v1/device/library/$normalizedSha")
        return RetryPolicy.execute(
            maxAttempts = 3,
            shouldRetry = { e -> shouldRetryError(e, "GET") },
            delayMsForAttempt = { attempt, e -> retryDelayMs(attempt, (e as? ServerHttpException)?.retryAfterMs) },
        ) { attempt ->
            destination.parentFile?.mkdirs()
            val temporary = File(destination.parentFile, destination.name + ".part")
            try {
                val conn = openGetFollowingRedirects(
                    initialUrl = initialUrl,
                    accept = "application/octet-stream",
                    auth = true,
                    readTimeoutMs = LIBRARY_READ_TIMEOUT_MS,
                    forceClose = attempt > 1
                )
                try {
                    val code = conn.responseCode
                    if (code !in 200..299) {
                        val errStream = conn.errorStream ?: runCatching { conn.inputStream }.getOrNull()
                        val text = errStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                        throw ServerHttpException(code, formatServerResponseMessage(code, text), parseRetryAfterMs(conn.getHeaderField("Retry-After")))
                    }
                    val digest = MessageDigest.getInstance("SHA-256")
                    conn.inputStream.use { input ->
                        FileOutputStream(temporary).use { output ->
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                digest.update(buffer, 0, read)
                            }
                            output.fd.sync()
                        }
                    }
                    check(temporary.renameTo(destination)) { "No se pudo finalizar la descarga del archivo" }
                    digest.digest().joinToString("") { "%02x".format(it) }
                } finally {
                    conn.disconnect()
                }
            } catch (e: Throwable) {
                temporary.delete()
                throw e
            }
        }
    }

    private fun openGetFollowingRedirects(
        initialUrl: String,
        accept: String,
        auth: Boolean,
        readTimeoutMs: Int,
        forceClose: Boolean = false,
    ): HttpURLConnection {
        var currentUrl = initialUrl
        val token = if (auth) (credential ?: error("Falta credencial del dispositivo")) else null
        for (hop in 0 until MAX_REDIRECTS) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = readTimeoutMs
                setRequestProperty("Accept", accept)
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("User-Agent", userAgentValue())
                setRequestProperty("X-Agent-Package", BuildConfig.APPLICATION_ID)
                if (forceClose) setRequestProperty("Connection", "close")
                if (token != null && URL(currentUrl).host.equals(URL(initialUrl).host, ignoreCase = true)) {
                    setRequestProperty("Authorization", "Bearer $token")
                }
            }
            val code = conn.responseCode
            if (code in REDIRECT_CODES) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (!location.isNullOrBlank()) {
                    currentUrl = URL(URL(currentUrl), location).toString()
                    continue
                }
            }
            return conn
        }
        error("Demasiadas redirecciones HTTP al descargar el recurso.")
    }

    private fun request(method: String, path: String, body: JSONObject?, auth: Boolean): JSONObject =
        RetryPolicy.execute(
            maxAttempts = if (method == "GET") 3 else 2,
            shouldRetry = { e -> shouldRetryError(e, method) },
            delayMsForAttempt = { attempt, e -> retryDelayMs(attempt, (e as? ServerHttpException)?.retryAfterMs) },
        ) { attempt ->
            executeSingleRequest(method, path, body, auth, forceClose = attempt > 1)
        }

    private fun shouldRetryError(error: Throwable, method: String): Boolean = when (error) {
        is ServerHttpException -> isRetryableServerStatus(error.statusCode)
        is IOException -> isRetryableTransportException(error, method)
        else -> false
    }

    private fun isRetryableTransportException(error: IOException, method: String): Boolean {
        if (error is UnknownHostException || error is SSLException) return false
        return error is EOFException ||
            error is ProtocolException ||
            error is SocketTimeoutException ||
            (method == "GET" && (error is ConnectException || error is java.net.SocketException))
    }

    private fun executeSingleRequest(
        method: String,
        path: String,
        body: JSONObject?,
        auth: Boolean,
        forceClose: Boolean = false,
    ): JSONObject {
        val initialUrl = buildUrl(path)
        var currentUrl = initialUrl
        var currentMethod = method
        var currentBody = body
        val token = if (auth) (credential ?: error("Falta credencial del dispositivo")) else null
        for (hop in 0 until MAX_REDIRECTS) {
            val payloadBytes = currentBody?.toString()?.toByteArray(Charsets.UTF_8)
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = currentMethod
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = DEFAULT_READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("User-Agent", userAgentValue())
                setRequestProperty("X-Agent-Package", BuildConfig.APPLICATION_ID)
                if (forceClose) {
                    setRequestProperty("Connection", "close")
                }
                if (token != null && URL(currentUrl).host.equals(URL(initialUrl).host, ignoreCase = true)) {
                    setRequestProperty("Authorization", "Bearer $token")
                }
                if (payloadBytes != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    outputStream.use { it.write(payloadBytes) }
                }
            }
            try {
                val code = conn.responseCode
                if (code in REDIRECT_CODES) {
                    val location = conn.getHeaderField("Location")
                    if (!location.isNullOrBlank()) {
                        currentUrl = URL(URL(currentUrl), location).toString()
                        if (code == 303) {
                            currentMethod = "GET"
                            currentBody = null
                        }
                        continue
                    }
                }
                val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: runCatching { conn.inputStream }.getOrNull())
                val rawText = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                val text = rawText.trimStart('\uFEFF').trim()
                if (code !in 200..299) {
                    throw ServerHttpException(code, formatServerResponseMessage(code, text), parseRetryAfterMs(conn.getHeaderField("Retry-After")))
                }
                if (text.isBlank()) {
                    return JSONObject()
                }
                if (isHtmlPayload(text)) {
                    error("El servidor devolvió HTML en lugar de JSON (HTTP $code). Verifica la conexión Wi-Fi o la URL del servidor.")
                }
                val json = runCatching { JSONObject(text) }.getOrNull()
                    ?: error(formatServerResponseMessage(code, text))
                val isErrorEnvelope = (json.has("ok") && !json.optBoolean("ok", true)) ||
                    (json.has("success") && !json.optBoolean("success", true)) ||
                    json.optString("status").equals("error", ignoreCase = true)
                if (isErrorEnvelope) {
                    error(formatServerResponseMessage(code, text))
                }
                return json
            } finally {
                conn.disconnect()
            }
        }
        error("Demasiadas redirecciones HTTP al conectar con el servidor.")
    }

    private fun buildUrl(path: String): String {
        val base = serverUrl.trim().trimEnd('/')
        require(base.isNotEmpty()) { "Configuración de conexión incompleta." }
        val normalizedPath = if (path.startsWith('/')) path else "/$path"
        return "$base$normalizedPath"
    }

    private fun userAgentValue(): String =
        "MDM-Agent/${BuildConfig.VERSION_NAME} (${BuildConfig.APPLICATION_ID}; Android ${Build.VERSION.RELEASE ?: ""}; SDK ${Build.VERSION.SDK_INT})"

    private fun isHtmlPayload(trimmed: String): Boolean =
        trimmed.startsWith("<") ||
            trimmed.contains("<html", ignoreCase = true) ||
            trimmed.contains("<!doctype", ignoreCase = true)

    private fun serialNumber(): String? =
        com.mdm.agent.sync.DeviceTelemetry.collectSerial()

    companion object {
        private const val CONNECT_TIMEOUT_MS = 12_000
        private const val DEFAULT_READ_TIMEOUT_MS = 25_000
        private const val DOWNLOAD_READ_TIMEOUT_MS = 60_000
        private const val LIBRARY_READ_TIMEOUT_MS = 120_000
        private const val MAX_REDIRECTS = 5
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

        internal fun parseRetryAfterMs(headerValue: String?): Long? {
            val raw = headerValue?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val seconds = raw.toLongOrNull() ?: return null
            return (seconds * 1000L).coerceIn(500L, 10_000L)
        }

        internal fun retryDelayMs(attempt: Int, retryAfterMs: Long? = null): Long {
            if (retryAfterMs != null) return retryAfterMs.coerceIn(500L, 10_000L)
            val base = (400L * (1L shl (attempt - 1).coerceIn(0, 4))).coerceAtMost(6_000L)
            val jitter = java.util.concurrent.ThreadLocalRandom.current().nextLong(50L, 250L)
            return base + jitter
        }

        internal fun isRetryableServerStatus(code: Int): Boolean =
            code == 408 || code == 429 || code == 500 || code in 502..504 || code in 520..524

        internal fun buildPolicyStatusPayload(revision: Int, status: String, error: String?): JSONObject =
            JSONObject()
                .put("revision", revision)
                .put("status", status)
                .put("error", error ?: JSONObject.NULL)

        internal fun buildResetStatusPayload(id: String, status: String, error: String?): JSONObject =
            JSONObject()
                .put("reset_id", id)
                .put("status", status)
                .put("error", error?.take(2000) ?: JSONObject.NULL)

        internal fun buildCommandStatusPayload(
            id: String,
            status: String,
            error: String? = null,
            metrics: Map<String, Any?>? = null
        ): JSONObject = JSONObject()
            .put("command_id", id)
            .put("status", status)
            .put("error", error?.take(2000) ?: JSONObject.NULL)
            .apply {
                if (metrics != null) {
                    put("metrics", JSONObject().apply {
                        metrics.forEach { (key, value) -> put(key, value ?: JSONObject.NULL) }
                    })
                }
            }

        private val MESSAGE_KEYS = listOf(
            "message",
            "error",
            "detail",
            "msg",
            "description",
            "title",
            "reason",
            "status_message"
        )

        private val GENERIC_VALIDATION_MESSAGES = setOf(
            "the given data was invalid.",
            "validation error",
            "validation failed"
        )

        fun formatServerResponseMessage(code: Int, rawBody: String): String {
            val trimmed = rawBody.trimStart('\uFEFF').trim()
            if (trimmed.isEmpty()) {
                return defaultHttpMessage(code)
            }

            if (trimmed.startsWith("{")) {
                val parsed = runCatching { com.mdm.agent.vpn.RemoteDnsJson.parseRawValue(trimmed) as? Map<*, *> }.getOrNull()
                if (parsed != null) {
                    val primary = extractPrimaryTextFromMap(parsed)
                    val details = extractErrorsListFromAny(parsed["errors"])
                    val formatted = when {
                        details.isNotEmpty() && (primary == null || primary.lowercase() in GENERIC_VALIDATION_MESSAGES) ->
                            details.joinToString(" · ")
                        primary != null && details.isNotEmpty() -> {
                            val extra = details.filterNot { it.equals(primary, ignoreCase = true) }
                            if (extra.isEmpty()) primary else "$primary: ${extra.joinToString(" · ")}"
                        }
                        primary != null -> primary
                        details.isNotEmpty() -> details.joinToString(" · ")
                        else -> null
                    }
                    if (!formatted.isNullOrBlank()) {
                        return if (code >= 500) "$formatted (HTTP $code)" else formatted
                    }
                    return defaultHttpMessage(code)
                }
            }

            if (trimmed.startsWith("[")) {
                val arr = runCatching { com.mdm.agent.vpn.RemoteDnsJson.parseRawValue(trimmed) as? List<*> }.getOrNull()
                if (arr != null) {
                    val items = extractErrorsListFromAny(arr)
                    if (items.isNotEmpty()) return items.joinToString(" · ")
                }
                return defaultHttpMessage(code)
            }

            if (trimmed.startsWith("<") ||
                trimmed.contains("<html", ignoreCase = true) ||
                trimmed.contains("<!doctype", ignoreCase = true)
            ) {
                return defaultHttpMessage(code)
            }

            val normalized = redactServerDetails(trimmed.replace(Regex("\\s+"), " ").trim())
            if (normalized.isBlank()) return defaultHttpMessage(code)
            return if (normalized.length > 220) normalized.take(217) + "…" else normalized
        }

        internal fun redactServerDetails(text: String): String = text
            .replace(Regex("https?://\\S+", RegexOption.IGNORE_CASE), "[servidor]")
            .replace(Regex("/api/(?:v\\d+/)?\\S*", RegexOption.IGNORE_CASE), "[endpoint]")
            .replace(Regex("\\bexclusiveunlock\\.xyz\\b", RegexOption.IGNORE_CASE), "[servidor]")
            .replace(Regex("\\s+"), " ")
            .trim()

        fun cleanExceptionMessage(
            error: Throwable,
            fallback: String = "No se pudo completar la operación con el servidor."
        ): String {
            return when (error) {
                is UnknownHostException -> "No se pudo encontrar el servidor. Verifica tu conexión a internet."
                is ConnectException -> "No se pudo conectar con el servidor."
                is SocketTimeoutException -> "Tiempo de espera agotado al conectar con el servidor."
                is java.net.SocketException -> "Se interrumpió la conexión con el servidor."
                is SSLException -> "Error de seguridad SSL al conectar con el servidor."
                else -> {
                    val raw = error.message?.trim().orEmpty()
                    if (raw.isBlank()) return fallback
                    val httpMatch = Regex("^MDM-EU(?:\\s+\\w+)?\\s+HTTP\\s+(\\d+):\\s*(.*)$", RegexOption.DOT_MATCHES_ALL)
                        .matchEntire(raw)
                    if (httpMatch != null) {
                        val code = httpMatch.groupValues[1].toIntOrNull() ?: 0
                        val body = httpMatch.groupValues[2].trim()
                        return formatServerResponseMessage(code, body)
                    }
                    if (raw.startsWith("{") || raw.startsWith("[") || raw.startsWith("<")) {
                        return formatServerResponseMessage(0, raw)
                    }
                    if (raw.contains("JSONException", ignoreCase = true) || raw.contains("cannot be converted to JSONObject", ignoreCase = true)) {
                        return "El servidor devolvió una respuesta no válida."
                    }
                    redactServerDetails(raw).ifBlank { fallback }
                }
            }
        }

        private fun extractPrimaryText(json: JSONObject): String? {
            for (key in MESSAGE_KEYS) {
                if (!json.has(key) || json.isNull(key)) continue
                val value = json.opt(key)
                when (value) {
                    is JSONObject -> {
                        val nested = extractPrimaryText(value)
                        if (!nested.isNullOrBlank()) return nested
                    }
                    is JSONArray -> {
                        val list = extractErrorsList(value)
                        if (list.isNotEmpty()) return list.joinToString(" · ")
                    }
                    else -> {
                        val text = value?.toString()?.trim().orEmpty()
                        if (text.isNotBlank() && !text.equals("null", ignoreCase = true)) {
                            return text
                        }
                    }
                }
            }
            return null
        }

        private fun extractPrimaryTextFromMap(map: Map<*, *>): String? {
            for (key in MESSAGE_KEYS) {
                val value = map[key] ?: continue
                when (value) {
                    is Map<*, *> -> {
                        val nested = extractPrimaryTextFromMap(value)
                        if (!nested.isNullOrBlank()) return nested
                    }
                    is List<*> -> {
                        val list = extractErrorsListFromAny(value)
                        if (list.isNotEmpty()) return list.joinToString(" · ")
                    }
                    else -> {
                        val text = value.toString().trim()
                        if (text.isNotBlank() && !text.equals("null", ignoreCase = true)) {
                            return text
                        }
                    }
                }
            }
            return null
        }

        private fun extractErrorsListFromAny(node: Any?): List<String> {
            val out = mutableListOf<String>()
            when (node) {
                is List<*> -> {
                    for (item in node) {
                        if (item is Map<*, *>) {
                            extractPrimaryTextFromMap(item)?.let(out::add)
                        } else if (item != null) {
                            val s = item.toString().trim()
                            if (s.isNotBlank() && !s.equals("null", ignoreCase = true)) out.add(s)
                        }
                    }
                }
                is Map<*, *> -> {
                    for ((_, value) in node) {
                        out.addAll(extractErrorsListFromAny(value))
                    }
                }
                is String -> {
                    val s = node.trim()
                    if (s.isNotBlank() && !s.equals("null", ignoreCase = true)) out.add(s)
                }
            }
            return out.distinct()
        }

        private fun extractErrorsList(node: Any?): List<String> {
            val out = mutableListOf<String>()
            when (node) {
                is JSONArray -> {
                    for (i in 0 until node.length()) {
                        val item = node.opt(i) ?: continue
                        if (item is JSONObject) {
                            extractPrimaryText(item)?.let(out::add)
                        } else {
                            val s = item.toString().trim()
                            if (s.isNotBlank() && !s.equals("null", ignoreCase = true)) out.add(s)
                        }
                    }
                }
                is JSONObject -> {
                    val keys = node.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        out.addAll(extractErrorsList(node.opt(key)))
                    }
                }
                is String -> {
                    val s = node.trim()
                    if (s.isNotBlank() && !s.equals("null", ignoreCase = true)) out.add(s)
                }
            }
            return out.distinct()
        }

        private fun defaultHttpMessage(code: Int): String = when (code) {
            400 -> "Solicitud inválida al servidor (HTTP 400)."
            401 -> "Credencial o token no autorizado (HTTP 401)."
            403 -> "Acceso denegado por el servidor (HTTP 403)."
            404 -> "Recurso o token no encontrado en el servidor (HTTP 404)."
            409 -> "Conflicto con el estado actual en el servidor (HTTP 409)."
            422 -> "Datos o token rechazados por el servidor (HTTP 422)."
            429 -> "Demasiadas solicitudes. Intenta de nuevo en unos segundos."
            in 500..599 -> "Error interno del servidor (HTTP $code)."
            0 -> "Respuesta no válida del servidor."
            else -> "Error del servidor (HTTP $code)."
        }
    }
}
