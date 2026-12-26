package com.mdm.agent.sync

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.admin.DevicePolicyManager
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import com.mdm.agent.admin.PolicyManager
import com.mdm.agent.api.MyMDMApi
import com.mdm.agent.api.ServerHttpException
import com.mdm.agent.api.models.Policy
import com.mdm.agent.api.models.optNonNullString
import com.mdm.agent.api.models.optNonNullStringOf
import com.mdm.agent.library.DeviceLibraryManager
import com.mdm.agent.storage.SecureStorage
import com.mdm.agent.vpn.BlocklistRepository
import com.mdm.agent.vpn.MdmVpnService
import com.mdm.agent.vpn.Prefs
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class DeviceSyncManager(private val context: Context) {
    data class Result(val attempted: Boolean, val changed: Boolean, val policy: Policy?, val error: String?)

    fun start(forceImmediate: Boolean = false) {
        val appContext = context.applicationContext
        val storage = SecureStorage(appContext)
        if (!storage.hasEnrollment()) {
            cancelScheduled(appContext)
            return
        }
        val currentPolicy = storage.policy()
        val shouldSyncNow = synchronized(lock) {
            val wasStarted = started
            started = true
            schedulerContext = appContext
            if (forceImmediate) {
                scheduleLocked(computeDelayMinutes(appContext, currentPolicy))
            } else {
                ensureScheduledLocked(currentPolicy)
            }
            com.mdm.agent.admin.AntiBypassManager.scheduleWatchdogIfEnabled(appContext, currentPolicy)
            (forceImmediate || !wasStarted) && isNetworkAvailable(appContext)
        }
        if (shouldSyncNow) {
            enqueueBackgroundSync(appContext, fromJob = false)
        }
    }

    fun ensureAliveFromWatchdog(triggerSyncIfDue: Boolean) {
        val appContext = context.applicationContext
        val storage = SecureStorage(appContext)
        if (!storage.hasEnrollment()) {
            cancelScheduled(appContext)
            return
        }
        val currentPolicy = storage.policy()
        val dueMs = TimeUnit.MINUTES.toMillis(computeDelayMinutes(appContext, currentPolicy))
        val elapsedSinceSync = System.currentTimeMillis() - storage.lastSync()
        val shouldSyncNow = triggerSyncIfDue &&
            isNetworkAvailable(appContext) &&
            (storage.lastSync() == 0L || elapsedSinceSync >= dueMs)
        registerAndRunIfRequested(appContext, currentPolicy, shouldSyncNow = shouldSyncNow, fromJob = false)
    }

    fun runScheduled() {
        val appContext = context.applicationContext
        registerAndRunIfRequested(appContext, policy = null, shouldSyncNow = true, fromJob = false)
    }

    fun syncOnce(): Result = syncOnceInternal(manual = true, fromJob = false)

    internal fun syncInBackground(fromJob: Boolean): Result =
        syncOnceInternal(manual = false, fromJob = fromJob)

    private fun syncOnceInternal(manual: Boolean, fromJob: Boolean): Result {
        val appContext = context.applicationContext
        synchronized(lock) {
            schedulerContext = appContext
        }
        val result = performSync(manual = manual, fromJob = fromJob)
        reschedule(result.policy)
        return result
    }

    private fun performSync(manual: Boolean, fromJob: Boolean): Result = synchronized(syncExecutionLock) {
        val appContext = context.applicationContext
        val storage = SecureStorage(appContext)
        val current = storage.policy()
        if (!manual && !isNetworkAvailable(appContext)) {
            Log.d("MDM-EU", "background sync skipped: network offline")
            return@synchronized Result(attempted = false, changed = false, policy = current, error = null)
        }
        val powerManager = appContext.getSystemService(PowerManager::class.java)
        val needWakeLock = !fromJob && !powerManager.isInteractive
        val wakeLock = if (needWakeLock) {
            powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MDM-EU:DeviceSync").apply {
                setReferenceCounted(false)
                acquire(WAKE_LOCK_TIMEOUT_MS)
            }
        } else {
            null
        }
        try {
            performSyncWhileAwake(powerManager)
        } finally {
            if (wakeLock != null && wakeLock.isHeld) wakeLock.release()
        }
    }

    private fun performSyncWhileAwake(powerManager: PowerManager): Result {
        val appContext = context.applicationContext
        val storage = SecureStorage(appContext)
        val server = storage.serverUrl() ?: return Result(attempted = false, changed = false, policy = storage.policy(), error = "missing server URL")
        val credential = storage.credential() ?: return Result(attempted = false, changed = false, policy = storage.policy(), error = "missing device credential")
        val current = storage.policy()
        val syncPrefs = SecureStorage.getEncryptedPrefs(
            context = appContext,
            storeName = SecureStorage.STORE_SYNC_STATE,
            legacyPlainName = SYNC_PREFS,
        )
        return try {
            val api = MyMDMApi(server, credential)
            refreshRemoteDnsIfDue(appContext)
            val telemetry = DeviceTelemetry.collect(appContext)
            val isPaused = PolicyManager(appContext).isPaused()
            val heartbeat = sendHeartbeatWithFallback<JSONObject?, JSONObject>(
                send = { metricsPayload ->
                    api.heartbeat(
                        current?.revision ?: 0,
                        current?.kioskEnabled == true && !isPaused,
                        telemetry.batteryLevel,
                        telemetry.batteryCharging,
                        telemetry.volumeLevel,
                        telemetry.brightnessLevel,
                        metricsPayload,
                    )
                },
                fullMetrics = telemetry.metrics,
                minimalMetrics = null,
                onWarn = { msg -> com.mdm.agent.core.MdmLogger.w(msg) },
            )

            if (heartbeat == null) {
                val policy = api.policy()
                val changed = current == null || policy != current
                storage.savePolicy(policy)
                clearSyncFailureState(syncPrefs)
                DeviceLibraryManager(appContext).reconcile(api, policy)
                PolicyManager(appContext).apply(policy)
                if (changed) {
                    reportPolicyApplied(api, syncPrefs, policy.revision, queueOnFailure = true)
                } else {
                    flushPendingPolicyAck(api, syncPrefs)
                }
                Log.i("MDM-EU", "policy fallback sync ok changed=$changed revision=${policy.revision}")
                return Result(attempted = true, changed = changed, policy = policy, error = null)
            }

            storage.markSynced()
            clearSyncFailureState(syncPrefs)
            flushPendingPolicyAck(api, syncPrefs)

            val resetId = extractResetId(heartbeat)
            if (resetId != null) {
                val manager = appContext.getSystemService(DevicePolicyManager::class.java)
                if (!manager.isDeviceOwnerApp(appContext.packageName)) {
                    runCatching { api.resetStatus(resetId, "failed", "MDM-EU no es Device Owner") }
                    return Result(true, false, current, "Factory reset requires Device Owner")
                }
                // Claim before invoking Android. A lost acknowledgement must never trigger a wipe.
                api.resetStatus(resetId, "dispatched")
                try {
                    com.mdm.agent.admin.AntiResetGuard.prepareAuthorizedServerWipe(appContext)
                    if (Build.VERSION.SDK_INT >= 34) manager.wipeDevice(0)
                    else {
                        @Suppress("DEPRECATION")
                        manager.wipeData(0)
                    }
                    runCatching { api.resetStatus(resetId, "completed") }
                } catch (e: Exception) {
                    com.mdm.agent.admin.AntiResetGuard.enforceIfActive(appContext)
                    runCatching { api.resetStatus(resetId, "failed", (e.message ?: e.javaClass.simpleName).take(2000)) }
                    throw e
                }
                return Result(true, false, current, null)
            }
            val organizationChanged = hasOrganizationChanged(heartbeat, current?.organizationName.orEmpty())
            val serverRevision = extractServerPolicyRevision(heartbeat, current?.revision ?: 0)
            val revisionChanged = hasRevisionChanged(serverRevision, current?.revision)
            val changed = heartbeat.optBoolean("policy_changed", false) || organizationChanged || revisionChanged
            val commands = extractCommands(heartbeat)
            if (commands.isNotEmpty()) {
                val executor = DeviceCommandExecutor(appContext)
                for (command in commands) {
                    executor.execute(command, api)
                }
            }
            Log.i("MDM-EU", "heartbeat ok changed=$changed currentRevision=${current?.revision ?: 0} commands=${commands.size}")
            if (changed || current == null) {
                val inlinePolicy = heartbeat.optJSONObject("policy")?.let {
                    runCatching { Policy.fromJson(it) }.getOrNull()
                }
                val policy = try {
                    api.policy()
                } catch (policyError: Exception) {
                    inlinePolicy ?: throw policyError
                }
                storage.savePolicy(policy)
                DeviceLibraryManager(appContext).reconcile(api, policy)
                PolicyManager(appContext).apply(policy)
                reportPolicyApplied(api, syncPrefs, policy.revision, queueOnFailure = true)
                Log.i("MDM-EU", "policy applied revision=${policy.revision} kiosk=${policy.kioskEnabled}")
                Result(attempted = true, changed = true, policy = policy, error = null)
            } else {
                DeviceLibraryManager(appContext).reconcile(api, current)
                Result(attempted = true, changed = false, policy = current, error = null)
            }
        } catch (e: Exception) {
            val failures = syncPrefs.getInt(KEY_CONSECUTIVE_FAILURES, 0) + 1
            val httpStatus = (e as? ServerHttpException)?.statusCode ?: 0
            val cleanError = if (httpStatus == 401) {
                "Credencial del dispositivo rechazada por el servidor (HTTP 401). Re-enrola el dispositivo si fue revocado."
            } else {
                MyMDMApi.cleanExceptionMessage(e, "No se pudo sincronizar con el servidor.")
            }
            syncPrefs.edit()
                .putInt(KEY_CONSECUTIVE_FAILURES, failures.coerceAtMost(10))
                .putString(KEY_LAST_SYNC_ERROR, cleanError)
                .putInt(KEY_LAST_HTTP_STATUS, httpStatus)
                .apply()
            Log.e("MDM-EU", "sync failed (attempt #$failures, http=$httpStatus): $cleanError")
            current?.let { PolicyManager(appContext).apply(it) }
            Result(
                attempted = true,
                changed = false,
                policy = current,
                error = cleanError
            )
        }
    }

    private fun clearSyncFailureState(syncPrefs: android.content.SharedPreferences) {
        syncPrefs.edit()
            .putInt(KEY_CONSECUTIVE_FAILURES, 0)
            .remove(KEY_LAST_SYNC_ERROR)
            .remove(KEY_LAST_HTTP_STATUS)
            .apply()
    }

    private fun flushPendingPolicyAck(
        api: MyMDMApi,
        syncPrefs: android.content.SharedPreferences,
    ) {
        val pendingRev = syncPrefs.getInt(KEY_PENDING_POLICY_ACK_REV, 0)
        if (pendingRev > 0) {
            reportPolicyApplied(api, syncPrefs, pendingRev, queueOnFailure = false)
        }
    }

    private fun reportPolicyApplied(
        api: MyMDMApi,
        syncPrefs: android.content.SharedPreferences,
        revision: Int,
        queueOnFailure: Boolean,
    ) {
        runCatching {
            api.postPolicyStatus(revision, "applied", null)
            syncPrefs.edit().remove(KEY_PENDING_POLICY_ACK_REV).apply()
            if (!queueOnFailure) {
                Log.i("MDM-EU", "flushed pending policy acknowledgement revision=$revision")
            }
        }.onFailure {
            if (queueOnFailure) {
                syncPrefs.edit().putInt(KEY_PENDING_POLICY_ACK_REV, revision).apply()
                Log.w("MDM-EU", "policy status report queued for retry (rev=$revision): ${it.message}")
            } else {
                Log.w("MDM-EU", "pending policy ack retry failed (rev=$revision): ${it.message}")
            }
        }
    }

    private fun refreshRemoteDnsIfDue(appContext: Context) {
        val prefs = Prefs(appContext)
        if (!prefs.remoteDnsEnabled) return
        val elapsed = System.currentTimeMillis() - prefs.remoteDnsLastSyncAt
        if (prefs.remoteDnsLastSyncAt > 0L && elapsed < REMOTE_DNS_SYNC_INTERVAL_MS) return
        runCatching {
            val res = BlocklistRepository(appContext).syncRemoteJson(prefs.remoteDnsUrl)
            if (res.ok) {
                MdmVpnService.rebuildIfActive(appContext)
                Log.i("MDM-EU", "remote dns.json synced (${res.blockedCount} blocked, ${res.allowedCount} allowed)")
            } else {
                Log.w("MDM-EU", "remote dns.json sync skipped: ${res.error}")
            }
        }
    }

    companion object {
        internal const val DEFAULT_SYNC_INTERVAL_MINUTES = 2L
        internal const val BACKGROUND_MIN_SYNC_INTERVAL_MINUTES = 2L
        internal const val LOW_BATTERY_SYNC_INTERVAL_MINUTES = 30L
        internal const val POWER_SAVE_SYNC_INTERVAL_MINUTES = 45L
        internal const val LOW_BATTERY_THRESHOLD_PERCENT = 20
        private const val MAX_FAILURE_BACKOFF_MINUTES = 120L
        private const val MAX_SYNC_INTERVAL_MINUTES = 1440L
        private const val REMOTE_DNS_SYNC_INTERVAL_MS = 30 * 60 * 1000L
        private const val SYNC_PREFS = "sync_state"
        private const val KEY_CONSECUTIVE_FAILURES = "consecutive_failures"
        private const val KEY_PENDING_POLICY_ACK_REV = "pending_policy_ack_rev"
        private const val KEY_LAST_SYNC_ERROR = "last_sync_error"
        private const val KEY_LAST_HTTP_STATUS = "last_http_status"

        private val lock = Any()
        private val syncExecutionLock = Any()
        private var started = false
        private val executor = Executors.newSingleThreadExecutor()
        private var schedulerContext: Context? = null

        private fun registerAndRunIfRequested(
            context: Context,
            policy: Policy?,
            shouldSyncNow: Boolean,
            fromJob: Boolean,
            onFinished: (() -> Unit)? = null,
        ) {
            val appContext = context.applicationContext
            synchronized(lock) {
                started = true
                schedulerContext = appContext
                if (policy != null) {
                    ensureScheduledLocked(policy)
                }
            }
            if (shouldSyncNow) {
                enqueueBackgroundSync(appContext, fromJob = fromJob, onFinished = onFinished)
            } else {
                onFinished?.invoke()
            }
        }

        private fun enqueueBackgroundSync(
            appContext: Context,
            fromJob: Boolean,
            onFinished: (() -> Unit)? = null,
        ) {
            executor.execute {
                try {
                    DeviceSyncManager(appContext).syncInBackground(fromJob = fromJob)
                } finally {
                    onFinished?.invoke()
                }
            }
        }

        internal fun runFromJob(context: Context, onFinished: () -> Unit) {
            registerAndRunIfRequested(
                context = context,
                policy = null,
                shouldSyncNow = true,
                fromJob = true,
                onFinished = onFinished,
            )
        }

        internal fun cancelScheduled(context: Context) {
            val appContext = context.applicationContext
            cancelLegacyAlarm(appContext)
            com.mdm.agent.admin.AntiBypassManager.cancelWatchdog(appContext)
            runCatching {
                appContext.getSystemService(JobScheduler::class.java)?.cancel(SYNC_JOB_ID)
            }
        }

        internal fun <M, R> sendHeartbeatWithFallback(
            send: (metrics: M) -> R,
            fullMetrics: M,
            minimalMetrics: M,
            onWarn: (String) -> Unit = {},
        ): R? {
            return try {
                send(fullMetrics)
            } catch (e: ServerHttpException) {
                if (e.statusCode !in 500..599) throw e
                onWarn("heartbeat with full metrics failed (HTTP ${e.statusCode}), retrying minimal metrics")
                try {
                    send(minimalMetrics)
                } catch (fallbackError: ServerHttpException) {
                    if (fallbackError.statusCode !in 500..599) throw fallbackError
                    onWarn("heartbeat minimal metrics failed (HTTP ${fallbackError.statusCode}), falling back to policy")
                    null
                }
            }
        }

        internal fun hasOrganizationChanged(heartbeat: JSONObject, currentOrganization: String): Boolean =
            hasOrganizationChanged(heartbeat.optNonNullString("organization_name"), currentOrganization)

        internal fun hasOrganizationChanged(serverOrganization: String?, currentOrganization: String): Boolean {
            val serverOrg = serverOrganization?.trim().orEmpty()
            if (serverOrg.isEmpty() || serverOrg.equals("null", ignoreCase = true)) {
                return false
            }
            return serverOrg != currentOrganization.trim()
        }

        internal fun hasRevisionChanged(serverRevision: Int, currentRevision: Int?): Boolean {
            if (currentRevision == null) return true
            return serverRevision > 0 && serverRevision != currentRevision
        }

        internal fun extractResetId(heartbeat: JSONObject): String? {
            val fromResetObj = heartbeat.optJSONObject("reset")?.optNonNullStringOf("id", "reset_id")
            val legacy = heartbeat.optNonNullString("factory_reset")
            return resolveResetId(fromResetObj, legacy)
        }

        internal fun resolveResetId(resetObjectId: String?, legacyFactoryReset: String?): String? {
            fun normalize(raw: String?): String? =
                raw?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
            return normalize(resetObjectId) ?: normalize(legacyFactoryReset)
        }

        internal fun extractServerPolicyRevision(heartbeat: JSONObject, fallback: Int): Int {
            val primary = if (heartbeat.has("policy_revision") && !heartbeat.isNull("policy_revision")) {
                heartbeat.optInt("policy_revision", fallback)
            } else {
                null
            }
            val legacy = if (heartbeat.has("current_policy_revision") && !heartbeat.isNull("current_policy_revision")) {
                heartbeat.optInt("current_policy_revision", fallback)
            } else {
                null
            }
            return resolveServerPolicyRevision(primary, legacy, fallback)
        }

        internal fun resolveServerPolicyRevision(policyRevision: Int?, legacyPolicyRevision: Int?, fallback: Int): Int {
            return policyRevision ?: legacyPolicyRevision ?: fallback
        }

        internal fun extractCommands(heartbeat: JSONObject): List<JSONObject> {
            val list = ArrayList<JSONObject>()
            val seenIds = HashSet<String>()
            fun addIfValid(obj: JSONObject?) {
                if (obj == null) return
                val id = obj.optNonNullString("id")
                if (id != null && !seenIds.add(id)) return
                list.add(obj)
            }
            val array = heartbeat.optJSONArray("commands")
            if (array != null) {
                for (i in 0 until array.length()) {
                    addIfValid(array.optJSONObject(i))
                }
            }
            addIfValid(heartbeat.optJSONObject("command"))
            return list
        }

        internal fun isNetworkAvailable(context: Context): Boolean {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
            val active = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(active) ?: return false
            return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }

        internal fun computeEffectiveSyncIntervalMinutes(
            policyIntervalMinutes: Int?,
            isPowerSaveMode: Boolean,
            batteryPercent: Int?,
            isCharging: Boolean,
            isInteractiveScreenOn: Boolean,
            consecutiveFailures: Int,
        ): Long {
            val requested = (policyIntervalMinutes?.toLong() ?: DEFAULT_SYNC_INTERVAL_MINUTES)
                .coerceIn(1L, MAX_SYNC_INTERVAL_MINUTES)
            var effective = requested
            if (!isCharging) {
                if (!isInteractiveScreenOn) {
                    effective = maxOf(effective, BACKGROUND_MIN_SYNC_INTERVAL_MINUTES)
                }
                if (isPowerSaveMode) {
                    effective = maxOf(effective, POWER_SAVE_SYNC_INTERVAL_MINUTES)
                } else if (batteryPercent != null && batteryPercent <= LOW_BATTERY_THRESHOLD_PERCENT) {
                    effective = maxOf(effective, LOW_BATTERY_SYNC_INTERVAL_MINUTES)
                }
            }
            if (consecutiveFailures > 0) {
                val multiplier = 1L shl consecutiveFailures.coerceAtMost(3)
                val backedOff = (effective * multiplier).coerceAtMost(maxOf(effective, MAX_FAILURE_BACKOFF_MINUTES))
                effective = maxOf(effective, backedOff)
            }
            return effective.coerceIn(1L, MAX_SYNC_INTERVAL_MINUTES)
        }

        private fun computeDelayMinutes(appContext: Context, policy: Policy?): Long {
            val powerManager = appContext.getSystemService(PowerManager::class.java)
            val batteryIntent = runCatching {
                appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            }.getOrNull()
            val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            val batteryPct = if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 100) else null
            val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
            val failures = SecureStorage.getEncryptedPrefs(
                context = appContext,
                storeName = SecureStorage.STORE_SYNC_STATE,
                legacyPlainName = SYNC_PREFS,
            ).getInt(KEY_CONSECUTIVE_FAILURES, 0)
            return computeEffectiveSyncIntervalMinutes(
                policyIntervalMinutes = policy?.syncIntervalMinutes,
                isPowerSaveMode = powerManager?.isPowerSaveMode == true,
                batteryPercent = batteryPct,
                isCharging = charging,
                isInteractiveScreenOn = powerManager?.isInteractive == true,
                consecutiveFailures = failures,
            )
        }

        private fun ensureScheduledLocked(policy: Policy?) {
            val appContext = schedulerContext ?: return
            val scheduler = appContext.getSystemService(JobScheduler::class.java) ?: return
            if (scheduler.getPendingJob(SYNC_JOB_ID) != null) return
            scheduleLocked(computeDelayMinutes(appContext, policy))
        }

        private fun scheduleLocked(delayMinutes: Long) {
            val appContext = schedulerContext ?: return
            cancelLegacyAlarm(appContext)
            val scheduler = appContext.getSystemService(JobScheduler::class.java) ?: return
            val delayMs = TimeUnit.MINUTES.toMillis(delayMinutes.coerceAtLeast(1L))
            val flexMs = (delayMs / 3L).coerceIn(
                TimeUnit.SECONDS.toMillis(30L),
                TimeUnit.MINUTES.toMillis(15L),
            )
            val job = JobInfo.Builder(
                SYNC_JOB_ID,
                ComponentName(appContext, DeviceSyncJobService::class.java),
            )
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .setMinimumLatency(delayMs)
                .setOverrideDeadline(delayMs + flexMs)
                .setBackoffCriteria(TimeUnit.MINUTES.toMillis(5L), JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                .build()
            scheduler.schedule(job)
        }

        private fun cancelLegacyAlarm(appContext: Context) {
            runCatching {
                val alarmManager = appContext.getSystemService(AlarmManager::class.java) ?: return
                val intent = Intent(appContext, DeviceSyncService::class.java).setAction(ACTION_SCHEDULED_SYNC)
                val flags = PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
                PendingIntent.getForegroundService(appContext, SYNC_ALARM_REQUEST_CODE, intent, flags)
                    ?.let { alarmManager.cancel(it); it.cancel() }
                PendingIntent.getService(appContext, SYNC_ALARM_REQUEST_CODE, intent, flags)
                    ?.let { alarmManager.cancel(it); it.cancel() }
            }
        }

        private fun reschedule(policy: Policy?) = synchronized(lock) {
            val appContext = schedulerContext ?: return@synchronized
            if (!SecureStorage(appContext).hasEnrollment()) {
                cancelScheduled(appContext)
                return@synchronized
            }
            started = true
            val delay = computeDelayMinutes(appContext, policy)
            scheduleLocked(delay)
            com.mdm.agent.admin.AntiBypassManager.scheduleWatchdogIfEnabled(appContext, policy)
            Log.i("MDM-EU", "next sync scheduled in $delay minute(s)")
        }

        internal const val ACTION_SCHEDULED_SYNC = "com.mdm.agent.action.SCHEDULED_SYNC"
        private const val SYNC_ALARM_REQUEST_CODE = 4101
        internal const val SYNC_JOB_ID = 4101
        private const val WAKE_LOCK_TIMEOUT_MS = 45 * 1000L
    }
}
