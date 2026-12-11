package com.mdm.agent.enrollment

import android.content.Context
import com.mdm.agent.api.MyMDMApi
import com.mdm.agent.api.models.Policy
import com.mdm.agent.storage.SecureStorage

class EnrollmentManager(private val context: Context) {
    fun enroll(serverUrl: String, token: String): Policy {
        val (deviceId, credentialAndPolicy) = MyMDMApi(serverUrl).enroll(token)
        val (credential, policy) = credentialAndPolicy
        SecureStorage(context).saveEnrollment(serverUrl.trimEnd('/'), deviceId, credential, policy)
        return policy
    }
}
