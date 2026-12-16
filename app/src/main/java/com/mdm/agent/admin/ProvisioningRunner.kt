package com.mdm.agent.admin

import android.content.Context
import com.mdm.agent.api.models.Policy
import com.mdm.agent.enrollment.EnrollmentManager
import com.mdm.agent.storage.SecureStorage
import com.mdm.agent.sync.DeviceSyncService
import com.mdm.agent.vpn.MdmPackageDnsMonitor

object ProvisioningRunner {
    @Synchronized
    fun runIfNeeded(context: Context, activateKiosk: Boolean = true): Policy? {
        val appContext = context.applicationContext
        val storage = SecureStorage(appContext)
        val policyManager = PolicyManager(appContext)
        if (!policyManager.isDeviceOwner()) error("MDM-EU is not Device Owner")

        val enrollmentManager = EnrollmentManager(appContext)
        var enableAdbRequested = false
        val policy = if (storage.hasEnrollment()) {
            storage.policy() ?: error("Device enrolled but local policy is missing")
        } else {
            val extras = ProvisioningExtrasStore.load(appContext)
                ?: return null
            enableAdbRequested = extras.enableAdb
            // Grant READ_PHONE_STATE so serial/IMEI can be reported in POST /api/v1/device/enroll.
            policyManager.prepareAgentPermissions()
            try {
                enrollmentManager.enroll(
                    serverUrl = extras.serverUrl,
                    token = extras.enrollmentToken,
                    fromProvisioning = true
                )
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
            policyManager.apply(policy, launchKiosk = true)
            AntiResetGuard.activateQrAntiResetLock(appContext)
            MdmPackageDnsMonitor.scanAllPackagesAndSessions(appContext)
            AntiBypassManager.enforce(appContext, policy)
            DeviceSyncService.start(appContext)
        }
        ProvisioningExtrasStore.clear(appContext)
        return policy
    }
}
