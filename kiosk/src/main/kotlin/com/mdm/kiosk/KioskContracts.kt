package com.mdm.kiosk

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import com.mdm.devicepolicy.DpmWrites

/**
 * Contract for COSU / lock-task kiosk lifecycle management.
 */
interface KioskController {
    val isActive: Boolean
    fun enterLockTask(activity: Activity, allowedPackages: List<String>): Boolean
    fun exitLockTask(activity: Activity): Boolean
}

class LockTaskKioskController(
    private val dpm: DevicePolicyManager,
    private val admin: ComponentName,
) : KioskController {
    @Volatile
    override var isActive: Boolean = false
        private set

    override fun enterLockTask(activity: Activity, allowedPackages: List<String>): Boolean {
        val packages = (listOf(activity.packageName) + allowedPackages).distinct()
        return runCatching {
            DpmWrites.setLockTaskPackagesIfChanged(dpm, admin, packages)
            activity.startLockTask()
            isActive = true
            true
        }.getOrDefault(false)
    }

    override fun exitLockTask(activity: Activity): Boolean = runCatching {
        activity.stopLockTask()
        DpmWrites.setLockTaskPackagesIfChanged(dpm, admin, emptyList())
        isActive = false
        true
    }.getOrDefault(false)
}

class StubKioskController : KioskController {
    override var isActive: Boolean = false
        private set

    override fun enterLockTask(activity: Activity, allowedPackages: List<String>): Boolean {
        isActive = true
        return true
    }

    override fun exitLockTask(activity: Activity): Boolean {
        isActive = false
        return true
    }
}

/**
 * Tracks repeated crashes inside a rolling window so a kiosk launcher can fail safely.
 */
class CrashLoopGuard(
    private val maxCrashes: Int = 3,
    private val windowMs: Long = 60_000L,
) {
    private val timestamps = ArrayDeque<Long>()

    @Synchronized
    fun recordCrashAndCheckLoop(nowMs: Long): Boolean {
        prune(nowMs)
        timestamps.addLast(nowMs)
        return timestamps.size >= maxCrashes
    }

    @Synchronized
    fun reset() {
        timestamps.clear()
    }

    private fun prune(nowMs: Long) {
        val cutoff = nowMs - windowMs
        while (timestamps.isNotEmpty() && timestamps.first() < cutoff) {
            timestamps.removeFirst()
        }
    }
}

/**
 * Simple gate delegating exit-PIN verification to the caller's PBKDF2 verifier.
 */
fun interface ExitPinGate {
    fun verify(pin: String): Boolean
}
