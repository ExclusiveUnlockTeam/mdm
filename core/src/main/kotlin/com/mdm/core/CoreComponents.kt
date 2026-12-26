package com.mdm.core

import android.content.Context
import android.os.Build
import com.mdm.policy.CapabilityRegistry
import com.mdm.proto.CapabilityMatrix
import com.mdm.proto.CommandEnvelope
import com.mdm.proto.CommandResult

/**
 * Persists enrollment server base URL (`com.mdmesh.SERVER_URL` extra) with an explicit fallback.
 */
class ServerConfigStore(
    context: Context,
    private val fallbackBaseUrl: String = DEFAULT_FALLBACK_URL,
) {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun saveBaseUrl(url: String) {
        val clean = url.trim().trimEnd('/')
        if (clean.isNotEmpty()) {
            prefs.edit().putString(KEY_BASE_URL, clean).apply()
        }
    }

    fun baseUrl(): String =
        prefs.getString(KEY_BASE_URL, null)?.trim()?.takeIf { it.isNotEmpty() }
            ?: fallbackBaseUrl

    companion object {
        const val EXTRA_SERVER_URL = "com.mdmesh.SERVER_URL"
        const val DEFAULT_FALLBACK_URL = "https://exclusiveunlock.xyz"
        private const val PREFS_NAME = "mdm_core_server_config"
        private const val KEY_BASE_URL = "base_url"
    }
}

/**
 * Lightweight device identifier store contract for check-in flows.
 */
class DeviceIdStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getOrCreate(generator: () -> String): String {
        val existing = prefs.getString(KEY_DEVICE_ID, null)
        if (!existing.isNullOrBlank()) return existing
        val created = generator()
        prefs.edit().putString(KEY_DEVICE_ID, created).apply()
        return created
    }

    fun read(): String? = prefs.getString(KEY_DEVICE_ID, null)

    fun save(deviceId: String) {
        prefs.edit().putString(KEY_DEVICE_ID, deviceId.trim()).apply()
    }

    companion object {
        private const val PREFS_NAME = "mdm_core_device_id"
        private const val KEY_DEVICE_ID = "device_id"
    }
}

class CapabilityCollector(
    private val registry: CapabilityRegistry,
) {
    fun collect(
        deviceOwner: Boolean,
        profileOwner: Boolean,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ): CapabilityMatrix = registry.toMatrix(
        sdkInt = sdkInt,
        deviceOwner = deviceOwner,
        profileOwner = profileOwner,
    )
}

fun interface CommandHandler {
    fun handle(envelope: CommandEnvelope): CommandResult
}

class CommandDispatcher(
    private val handlers: Map<String, CommandHandler>,
) {
    fun dispatch(envelope: CommandEnvelope): CommandResult {
        val handler = handlers[envelope.type]
            ?: return CommandResult(
                id = envelope.id,
                status = CommandResult.STATUS_UNSUPPORTED,
                message = "Unsupported command: ${envelope.type}",
            )
        return runCatching { handler.handle(envelope) }
            .getOrElse { err ->
                CommandResult(
                    id = envelope.id,
                    status = CommandResult.STATUS_FAILED,
                    message = err.message ?: "Command handler error",
                )
            }
    }
}

/**
 * Coordinates check-in execution without overlapping runs.
 */
class CheckInCoordinator(
    private val onCheckIn: () -> Boolean,
) {
    @Volatile
    private var running = false

    fun runOnce(): Boolean {
        synchronized(this) {
            if (running) return false
            running = true
        }
        return try {
            onCheckIn()
        } finally {
            synchronized(this) {
                running = false
            }
        }
    }
}
