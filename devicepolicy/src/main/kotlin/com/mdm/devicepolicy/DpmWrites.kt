package com.mdm.devicepolicy

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.os.Build

/**
 * Shared DevicePolicyManager write helpers used by :policy and :kiosk.
 * Skips redundant writes when the target value is already applied on verified API levels.
 */
object DpmWrites {

    fun setLockTaskPackagesIfChanged(
        dpm: DevicePolicyManager,
        admin: ComponentName,
        packages: List<String>,
    ): Boolean {
        val desired = packages.distinct().sorted()
        val current = runCatching {
            dpm.getLockTaskPackages(admin).toList().sorted()
        }.getOrNull()
        if (current == desired) return false
        dpm.setLockTaskPackages(admin, desired.toTypedArray())
        return true
    }

    fun setUninstallBlockedIfChanged(
        dpm: DevicePolicyManager,
        admin: ComponentName,
        packageName: String,
        blocked: Boolean,
    ): Boolean {
        val current = runCatching {
            dpm.isUninstallBlocked(admin, packageName)
        }.getOrNull()
        if (current == blocked) return false
        dpm.setUninstallBlocked(admin, packageName, blocked)
        return true
    }

    fun setOrganizationNameIfChanged(
        dpm: DevicePolicyManager,
        admin: ComponentName,
        name: String?,
    ): Boolean {
        val normalized = name?.trim()?.takeIf { it.isNotEmpty() }
        val current = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { dpm.getOrganizationName(admin)?.toString() }.getOrNull()
        } else {
            null
        }
        if (current == normalized) return false
        dpm.setOrganizationName(admin, normalized)
        return true
    }

    fun setPermissionPolicyIfChanged(
        dpm: DevicePolicyManager,
        admin: ComponentName,
        policy: Int,
    ): Boolean {
        val current = runCatching { dpm.getPermissionPolicy(admin) }.getOrNull()
        if (current == policy) return false
        dpm.setPermissionPolicy(admin, policy)
        return true
    }

    fun setUserRestrictionIfChanged(
        dpm: DevicePolicyManager,
        admin: ComponentName,
        restriction: String,
        enabled: Boolean,
    ): Boolean {
        val current = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            runCatching { dpm.getUserRestrictions(admin).getBoolean(restriction, false) }.getOrNull()
        } else {
            null
        }
        if (current == enabled) return false
        if (enabled) {
            dpm.addUserRestriction(admin, restriction)
        } else {
            dpm.clearUserRestriction(admin, restriction)
        }
        return true
    }
}
