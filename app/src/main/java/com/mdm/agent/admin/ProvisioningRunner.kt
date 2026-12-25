package com.mdm.agent.admin

import android.content.Context
import com.mdm.agent.api.models.Policy
import com.mdm.agent.enrollment.EnrollmentManager
import com.mdm.agent.storage.SecureStorage
import com.mdm.agent.sync.DeviceSyncService

object ProvisioningRunner {
    @Synchronized
    fun runIfNeeded(context: Context, activateKiosk: Boolean = true): Policy? {
        val appContext = context.applicationContext
        val storage = SecureStorage(appContext)
        val policyManager = PolicyManager(appContext)
        if (!policyManager.isDeviceOwner()) error("MDM-EU is not Device Owner")

        val enrollmentManager = EnrollmentManager(appContext)
        var enableAdbRequested = false
        var newlyEnrolled = false
        val policy = if (storage.hasEnrollment()) {
            storage.policy() ?: error("Device enrolled but local policy is missing")
        } else {
            val extras = ProvisioningExtrasStore.load(appContext)
                ?: return null
            enableAdbRequested = extras.enableAdb
            // Grant READ_PHONE_STATE so serial/IMEI can be reported in POST /api/device/enroll.
            policyManager.prepareAgentPermissions()
            try {
                enrollmentManager.enroll(
                    serverUrl = extras.serverUrl,
                    token = extras.enrollmentToken,
                    fromProvisioning = true
                ).also { newlyEnrolled = true }
            } catch (e: Exception) {
                enrollmentManager.cancelFailedEnrollment()
                throw e
            }
        }

        if (enableAdbRequested) {
            policyManager.enableAdbDuringEnrollment()
        }
        AntiResetGuard.activateBasicRestrictionsOnly(appContext)
        if (activateKiosk) {
            enrollmentManager.applyEnrolledPolicyAndStartSync(
                policy = policy,
                launchKiosk = true,
                applyAntiResetAndWatchdog = true,
                scanPackagesAsync = false,
                forceImmediateSync = newlyEnrolled,
            )
        } else if (newlyEnrolled) {
            DeviceSyncService.start(appContext, forceImmediate = true)
        }
        ProvisioningExtrasStore.clear(appContext)
        return policy
    }
}
