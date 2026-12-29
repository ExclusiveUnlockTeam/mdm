package com.mdm.agent.maintenance

import android.content.Context
import android.os.SystemClock
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlin.math.ceil

object PinVerifier {
    const val DEFAULT_ITERATIONS = 120_000
    const val DEFAULT_UNENROLL_PIN_HASH =
        "pbkdf2-sha256:120000:WLbA/og6YTHJ2dG1kF6Gsg==:gGOhHywA2DuMt6IiTtT4sn1T/PYn2rF7/jmAj+ckFXg="

    fun verify(pin: String, encoded: String): Boolean = runCatching {
        val parts = encoded.split(':')
        if (parts.size != 4 || parts[0] != "pbkdf2-sha256") return@runCatching false
        val iterations = parts[1].toIntOrNull() ?: return@runCatching false
        if (iterations !in 100000..1000000) return@runCatching false
        val salt = Base64.getDecoder().decode(parts[2])
        val expected = Base64.getDecoder().decode(parts[3])
        if (salt.size != 16 || expected.size != 32) return@runCatching false
        val key = PBEKeySpec(pin.toCharArray(), salt, iterations, 256)
        try {
            val actual = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(key).encoded
            MessageDigest.isEqual(actual, expected)
        } finally {
            key.clearPassword()
        }
    }.getOrDefault(false)

    fun hash(pin: String, iterations: Int = DEFAULT_ITERATIONS): String {
        val salt = ByteArray(16)
        SecureRandom().nextBytes(salt)
        val key = PBEKeySpec(pin.toCharArray(), salt, iterations, 256)
        val derived = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(key).encoded
        } finally {
            key.clearPassword()
        }
        val encoder = Base64.getEncoder()
        return "pbkdf2-sha256:$iterations:${encoder.encodeToString(salt)}:${encoder.encodeToString(derived)}"
    }

    /**
     * Verifies the unenroll PIN against a custom hash if configured; otherwise falls back
     * to the pre-hashed default unenroll PIN.
     */
    fun verifyUnenrollPin(pin: String, customEncodedHash: String?): Boolean {
        val clean = pin.trim()
        if (clean.isEmpty()) return false
        val target = customEncodedHash?.takeIf { it.isNotBlank() } ?: DEFAULT_UNENROLL_PIN_HASH
        return verify(clean, target)
    }

    fun isValidNewUnenrollPin(pin: String): Boolean {
        val clean = pin.trim()
        return clean.length in 4..12 && clean.all { it.isDigit() }
    }
}

data class PinAttemptState(
    val failedAttempts: Int = 0,
    val lockedUntilMs: Long = 0L,
) {
    fun isLocked(nowMs: Long): Boolean = lockedUntilMs > nowMs

    fun remainingLockMs(nowMs: Long): Long = (lockedUntilMs - nowMs).coerceAtLeast(0L)

    fun remainingAttemptsBeforeLock(): Int =
        (PinAttemptPolicy.MAX_ATTEMPTS - failedAttempts).coerceAtLeast(0)
}

object PinAttemptPolicy {
    const val MAX_ATTEMPTS = 5
    const val LOCKOUT_DURATION_MS = 5 * 60 * 1000L

    fun recordFailure(current: PinAttemptState, nowMs: Long): PinAttemptState {
        if (current.isLocked(nowMs)) return current
        val baseFailures = if (current.lockedUntilMs > 0L) 0 else current.failedAttempts
        val nextFailures = baseFailures + 1
        return if (nextFailures >= MAX_ATTEMPTS) {
            PinAttemptState(failedAttempts = nextFailures, lockedUntilMs = nowMs + LOCKOUT_DURATION_MS)
        } else {
            PinAttemptState(failedAttempts = nextFailures, lockedUntilMs = 0L)
        }
    }

    fun formatRemainingTime(remainingMs: Long): String {
        val totalSeconds = ceil(remainingMs / 1000.0).toLong().coerceAtLeast(1L)
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        return when {
            minutes > 0 && seconds > 0 -> "$minutes min $seconds s"
            minutes > 0 -> "$minutes ${if (minutes == 1L) "minuto" else "minutos"}"
            else -> "$seconds ${if (seconds == 1L) "segundo" else "segundos"}"
        }
    }
}

class PinAttemptStore(context: Context, private val scope: String) {
    private val prefs = com.mdm.agent.storage.SecureStorage.getEncryptedPrefs(
        context = context.applicationContext,
        storeName = com.mdm.agent.storage.SecureStorage.STORE_PIN_ATTEMPTS,
        legacyPlainName = "mdm_pin_attempts",
    )

    fun currentState(nowMs: Long = SystemClock.elapsedRealtime()): PinAttemptState {
        val failed = prefs.getInt("${scope}_failed", 0)
        val lockedUntil = prefs.getLong("${scope}_locked_until", 0L)
        // Reset stale lockout if elapsedRealtime() restarted after a device reboot.
        if (lockedUntil > nowMs + PinAttemptPolicy.LOCKOUT_DURATION_MS) {
            reset()
            return PinAttemptState()
        }
        val state = PinAttemptState(failed, lockedUntil)
        if (lockedUntil > 0L && !state.isLocked(nowMs)) {
            reset()
            return PinAttemptState()
        }
        return state
    }

    fun recordFailure(nowMs: Long = SystemClock.elapsedRealtime()): PinAttemptState {
        val next = PinAttemptPolicy.recordFailure(currentState(nowMs), nowMs)
        prefs.edit()
            .putInt("${scope}_failed", next.failedAttempts)
            .putLong("${scope}_locked_until", next.lockedUntilMs)
            .apply()
        return next
    }

    fun reset() {
        prefs.edit()
            .remove("${scope}_failed")
            .remove("${scope}_locked_until")
            .apply()
    }
}
