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
        AntiResetGuard.activateBasicRestrictionsOnly(appContext)
        policyManager.prepareAgentPermissions()
        val policy = if (storage.hasEnrollment()) {
            storage.policy() ?: error("Device enrolled but local policy is missing")
        } else {
            val extras = ProvisioningExtrasStore.load(appContext)
                ?: return null
            EnrollmentManager(appContext).enroll(
                serverUrl = extras.serverUrl,
                token = extras.enrollmentToken,
                fromProvisioning = true
            )
        }
        if (activateKiosk) {
            policyManager.apply(policy, launchKiosk = true)
            AntiResetGuard.activateQrAntiResetLock(appContext)
            AntiBypassManager.enforce(appContext, policy)
            DeviceSyncService.start(appContext)
        }
        ProvisioningExtrasStore.clear(appContext)
        return policy
    }
}
