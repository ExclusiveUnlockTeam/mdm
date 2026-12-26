package com.mdm.policy

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.os.Build
import android.os.UserManager
import com.mdm.devicepolicy.DpmWrites
import com.mdm.proto.CapabilityMatrix

/**
 * Capability-level contract for applying a device control policy safely across API levels.
 */
interface DeviceControl {
    val key: String
    fun isSupported(sdkInt: Int = Build.VERSION.SDK_INT): Boolean
}

interface PolicyStrategy<T> : DeviceControl {
    fun apply(value: T): Boolean
}

interface WifiPolicy : PolicyStrategy<Boolean>

class ModernWifiPolicy(
    private val dpm: DevicePolicyManager,
    private val admin: ComponentName,
) : WifiPolicy {
    override val key: String = "wifi_config_modern"

    override fun isSupported(sdkInt: Int): Boolean = sdkInt >= Build.VERSION_CODES.Q

    override fun apply(value: Boolean): Boolean =
        DpmWrites.setUserRestrictionIfChanged(dpm, admin, UserManager.DISALLOW_CONFIG_WIFI, !value)
}

class LegacyWifiPolicy(
    private val dpm: DevicePolicyManager,
    private val admin: ComponentName,
) : WifiPolicy {
    override val key: String = "wifi_config_legacy"

    override fun isSupported(sdkInt: Int): Boolean = sdkInt < Build.VERSION_CODES.Q

    override fun apply(value: Boolean): Boolean =
        DpmWrites.setUserRestrictionIfChanged(dpm, admin, UserManager.DISALLOW_CONFIG_WIFI, !value)
}

object WifiPolicyFactory {
    fun create(
        dpm: DevicePolicyManager,
        admin: ComponentName,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ): WifiPolicy = if (sdkInt >= Build.VERSION_CODES.Q) {
        ModernWifiPolicy(dpm, admin)
    } else {
        LegacyWifiPolicy(dpm, admin)
    }
}

/**
 * Registry describing which device-control capabilities are active for the current SDK.
 */
class CapabilityRegistry(private val controls: List<DeviceControl> = emptyList()) {
    fun supportedKeys(sdkInt: Int = Build.VERSION.SDK_INT): Set<String> =
        controls.filter { it.isSupported(sdkInt) }.mapTo(LinkedHashSet()) { it.key }

    fun toMatrix(
        sdkInt: Int = Build.VERSION.SDK_INT,
        deviceOwner: Boolean = false,
        profileOwner: Boolean = false,
        manufacturer: String = Build.MANUFACTURER.orEmpty(),
        model: String = Build.MODEL.orEmpty(),
    ): CapabilityMatrix = CapabilityMatrix(
        sdkInt = sdkInt,
        deviceOwner = deviceOwner,
        profileOwner = profileOwner,
        manufacturer = manufacturer,
        model = model,
        features = supportedKeys(sdkInt),
    )
}
