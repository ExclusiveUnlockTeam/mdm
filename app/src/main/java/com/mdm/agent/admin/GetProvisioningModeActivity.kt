package com.mdm.agent.admin

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.os.Build
import android.os.Bundle

class GetProvisioningModeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val extras = ProvisioningExtrasStore.persistableFromIntent(intent)
        ProvisioningExtrasStore.fromIntent(intent)?.let { ProvisioningExtrasStore.save(this, it) }

        val result = Intent()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val allowedModes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                intent.getIntegerArrayListExtra(DevicePolicyManager.EXTRA_PROVISIONING_ALLOWED_PROVISIONING_MODES)
            } else {
                null
            }
            val preferWorkProfile = WorkProfileHelper.isWorkProfilePreferred(this)
            val selectedMode = WorkProfileHelper.selectProvisioningMode(allowedModes, preferWorkProfile)
            if (preferWorkProfile && selectedMode == DevicePolicyManager.PROVISIONING_MODE_MANAGED_PROFILE) {
                WorkProfileHelper.setWorkProfilePreferred(this, false)
            }

            result.putExtra(DevicePolicyManager.EXTRA_PROVISIONING_MODE, selectedMode)
            result.putExtra(DevicePolicyManager.EXTRA_PROVISIONING_SKIP_EDUCATION_SCREENS, true)
            extras?.let {
                result.putExtra(DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE, it)
            }
        }
        setResult(RESULT_OK, result)
        finish()
    }
}
