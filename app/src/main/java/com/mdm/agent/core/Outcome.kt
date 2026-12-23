package com.mdm.agent.core

import kotlinx.coroutines.delay

/**
 * Type-safe operation result replacing ad-hoc Pair<Boolean, String> returns.
 */
sealed interface Outcome<out T> {
    data class Success<T>(val value: T, val message: String = "") : Outcome<T>
    data class Failure(val reason: String, val cause: Throwable? = null) : Outcome<Nothing>

    val isSuccess: Boolean get() = this is Success
    val isFailure: Boolean get() = this is Failure

    fun messageOrReason(): String = when (this) {
        is Success -> message.ifBlank { value?.toString().orEmpty() }
        is Failure -> reason
    }

    /** Bridge helper for legacy UI callers expecting Pair<Boolean, String>. */
    fun toStatusPair(): Pair<Boolean, String> = when (this) {
        is Success -> true to message.ifBlank { value?.toString().orEmpty() }
        is Failure -> false to reason
    }

    companion object {
        fun ok(message: String): Outcome<Unit> = Success(Unit, message)
        fun fail(reason: String, cause: Throwable? = null): Outcome<Nothing> = Failure(reason, cause)

        fun fromPair(pair: Pair<Boolean, String>): Outcome<Unit> =
            if (pair.first) Success(Unit, pair.second) else Failure(pair.second)
    }
}

/**
 * Centralized retry policy supporting coroutine suspension and testable synchronous execution.
 */
object RetryPolicy {
    suspend fun <T> executeSuspending(
        maxAttempts: Int,
        shouldRetry: (Throwable) -> Boolean,
        delayMsForAttempt: (attempt: Int, error: Throwable) -> Long,
        onBeforeRetry: ((attempt: Int, error: Throwable) -> Unit)? = null,
        block: suspend (attempt: Int) -> T,
    ): T {
        require(maxAttempts >= 1) { "maxAttempts must be >= 1" }
        var lastError: Throwable? = null
        for (attempt in 1..maxAttempts) {
            try {
                return block(attempt)
            } catch (error: Throwable) {
                lastError = error
                if (attempt >= maxAttempts || !shouldRetry(error)) {
                    throw error
                }
                onBeforeRetry?.invoke(attempt, error)
                val waitMs = delayMsForAttempt(attempt, error).coerceAtLeast(0L)
                if (waitMs > 0L) delay(waitMs)
            }
        }
        throw lastError ?: IllegalStateException("Retry loop terminated without result")
    }

    fun <T> execute(
        maxAttempts: Int,
        shouldRetry: (Throwable) -> Boolean,
        delayMsForAttempt: (attempt: Int, error: Throwable) -> Long,
        onBeforeRetry: ((attempt: Int, error: Throwable) -> Unit)? = null,
        onFailureAttempt: ((attempt: Int, error: Throwable) -> Unit)? = null,
        sleepFn: (Long) -> Unit = { ms -> if (ms > 0L) Thread.sleep(ms) },
        block: (attempt: Int) -> T,
    ): T {
        require(maxAttempts >= 1) { "maxAttempts must be >= 1" }
        var lastError: Throwable? = null
        for (attempt in 1..maxAttempts) {
            try {
                return block(attempt)
            } catch (error: Throwable) {
                lastError = error
                onFailureAttempt?.invoke(attempt, error)
                if (attempt >= maxAttempts || !shouldRetry(error)) {
                    throw error
                }
                onBeforeRetry?.invoke(attempt, error)
                sleepFn(delayMsForAttempt(attempt, error).coerceAtLeast(0L))
            }
        }
        throw lastError ?: IllegalStateException("Retry loop terminated without result")
    }
}
