package com.mdm.agent.core

import android.content.Context
import com.mdm.agent.admin.LocalPolicyController
import com.mdm.agent.admin.PolicyManager
import com.mdm.agent.enrollment.EnrollmentManager
import com.mdm.agent.storage.SecureStorage
import com.mdm.agent.sync.DeviceSyncManager
import com.mdm.agent.vpn.BlocklistRepository
import com.mdm.agent.vpn.Prefs

/**
 * Lightweight manual dependency injection container scoped to the application context.
 * Centralizes creation of shared storage, policy, enrollment, VPN, and sync collaborators.
 */
class AppContainer private constructor(context: Context) {
    private val appContext = context.applicationContext

    val secureStorage: SecureStorage by lazy { SecureStorage(appContext) }
    val prefs: Prefs by lazy { Prefs(appContext) }
    val blocklistRepository: BlocklistRepository by lazy { BlocklistRepository(appContext) }
    val policyManager: PolicyManager by lazy { PolicyManager(appContext) }
    val enrollmentManager: EnrollmentManager by lazy { EnrollmentManager(appContext) }
    val localPolicyController: LocalPolicyController by lazy { LocalPolicyController(appContext) }
    val deviceSyncManager: DeviceSyncManager by lazy { DeviceSyncManager(appContext) }

    companion object {
        @Volatile
        private var instance: AppContainer? = null

        fun get(context: Context): AppContainer =
            instance ?: synchronized(this) {
                instance ?: AppContainer(context.applicationContext).also { instance = it }
            }
    }
}
