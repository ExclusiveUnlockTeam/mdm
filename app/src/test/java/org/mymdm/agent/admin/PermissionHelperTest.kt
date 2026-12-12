package com.mdm.agent.admin

import android.Manifest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionHelperTest {

    @Test
    fun foregroundRuntimePermissions_doesNotBundleBackgroundLocationAndIncludesCorePermissions() {
        val fg = PermissionHelper.foregroundRuntimePermissions()
        assertTrue(Manifest.permission.ACCESS_COARSE_LOCATION in fg)
        assertTrue(Manifest.permission.ACCESS_FINE_LOCATION in fg)
        assertTrue(Manifest.permission.READ_PHONE_STATE in fg)
        assertFalse(Manifest.permission.ACCESS_BACKGROUND_LOCATION in fg)
    }
}
