package com.mdm.agent.core

import android.util.Log
import com.mdm.agent.BuildConfig

/**
 * Structured logger for MDM-EU that redacts sensitive credentials, tokens, PINs,
 * and secrets before writing to Logcat, and suppresses debug logs in release builds.
 */
object MdmLogger {
    const val DEFAULT_TAG = "MDM-EU"

    private val bearerRegex = Regex("""(?i)\bBearer\s+[A-Za-z0-9._\-~+/]+=*""")
    private val jsonSecretRegex = Regex(
        """(?i)"(enrollment_token|device_token|credential|token|password|pin|admin_pin_hash|pin_hash|secret|api_key)"\s*:\s*"([^"]*)""""
    )
    private val kvSecretRegex = Regex(
        """(?i)\b(enrollment_token|device_token|credential|token|password|pin|secret|api_key)\s*[:=]\s*[^\s,&;)]+"""
    )

    /** Redacts tokens, credentials, PINs, and secrets from a log message. */
    fun redact(message: String): String {
        if (message.isEmpty()) return message
        var sanitized = bearerRegex.replace(message, "Bearer [REDACTED]")
        sanitized = jsonSecretRegex.replace(sanitized) { match ->
            """"${match.groupValues[1]}":"[REDACTED]""""
        }
        sanitized = kvSecretRegex.replace(sanitized) { match ->
            "${match.groupValues[1]}=[REDACTED]"
        }
        return sanitized
    }

    fun d(message: String, tag: String = DEFAULT_TAG) {
        if (BuildConfig.DEBUG) {
            Log.d(tag, redact(message))
        }
    }

    fun i(message: String, tag: String = DEFAULT_TAG) {
        Log.i(tag, redact(message))
    }

    fun w(message: String, throwable: Throwable? = null, tag: String = DEFAULT_TAG) {
        val safeMessage = redact(message)
        if (throwable != null) {
            Log.w(tag, safeMessage, throwable)
        } else {
            Log.w(tag, safeMessage)
        }
    }

    fun e(message: String, throwable: Throwable? = null, tag: String = DEFAULT_TAG) {
        val safeMessage = redact(message)
        if (throwable != null) {
            Log.e(tag, safeMessage, throwable)
        } else {
            Log.e(tag, safeMessage)
        }
    }
}
