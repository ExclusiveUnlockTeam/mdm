package com.mdm.agent.admin

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.mdm.agent.vpn.Prefs

enum class PermissionStep {
    FOREGROUND_RUNTIME,
    BATTERY_UNRESTRICTED,
    VPN,
    INSTALL_PACKAGES
}

data class PermissionItemStatus(
    val step: PermissionStep,
    val title: String,
    val subtitle: String,
    val granted: Boolean
)

object PermissionHelper {

    fun isNetworkOrVpnActivated(context: Context): Boolean =
        Prefs(context).vpnEnabled

    fun foregroundRuntimePermissions(includeNetwork: Boolean = false): List<String> = buildList {
        add(Manifest.permission.READ_PHONE_STATE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && includeNetwork) {
            add(Manifest.permission.NEARBY_WIFI_DEVICES)
        }
    }

    fun labeledRuntimePermissions(includeNetwork: Boolean = false): List<Pair<String, String>> = buildList {
        add("Estado del dispositivo" to Manifest.permission.READ_PHONE_STATE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && includeNetwork) {
            add("Dispositivos Wi-Fi cercanos" to Manifest.permission.NEARBY_WIFI_DEVICES)
        }
    }

    fun isGranted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun missingForegroundRuntimePermissions(context: Context): List<String> =
        foregroundRuntimePermissions(includeNetwork = isNetworkOrVpnActivated(context))
            .filter { !isGranted(context, it) }

    fun allRuntimePermissionsGranted(context: Context): Boolean =
        missingForegroundRuntimePermissions(context).isEmpty()

    fun isInstallPackagesGranted(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    fun isVpnPrepared(context: Context): Boolean =
        VpnService.prepare(context) == null

    fun isBatteryUnrestricted(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java)
            ?.isIgnoringBatteryOptimizations(context.packageName) ?: true

    fun batteryUnrestrictedIntent(context: Context): Intent? {
        val pm = context.packageManager
        val direct = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${context.packageName}")
        )
        if (direct.resolveActivity(pm) != null) return direct
        val list = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        if (list.resolveActivity(pm) != null) return list
        val details = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}")
        )
        return if (details.resolveActivity(pm) != null) details else null
    }

    fun collectPermissionStatuses(context: Context, isDeviceOwner: Boolean): List<PermissionItemStatus> =
        collectPermissionStatuses(
            isDeviceOwner = isDeviceOwner,
            foregroundRuntimeGranted = missingForegroundRuntimePermissions(context).isEmpty(),
            batteryUnrestrictedGranted = isBatteryUnrestricted(context),
            vpnPrepared = isVpnPrepared(context),
            installPackagesGranted = isInstallPackagesGranted(context),
            includeVpn = isNetworkOrVpnActivated(context)
        )

    internal fun collectPermissionStatuses(
        isDeviceOwner: Boolean,
        foregroundRuntimeGranted: Boolean,
        batteryUnrestrictedGranted: Boolean = true,
        vpnPrepared: Boolean,
        installPackagesGranted: Boolean,
        includeVpn: Boolean = false
    ): List<PermissionItemStatus> = buildList {
        if (!isDeviceOwner) {
            add(
                PermissionItemStatus(
                    step = PermissionStep.FOREGROUND_RUNTIME,
                    title = "Permisos de la app",
                    subtitle = "Estado del dispositivo para enrolamiento y sincronización.",
                    granted = foregroundRuntimeGranted
                )
            )
        }
        add(
            PermissionItemStatus(
                step = PermissionStep.BATTERY_UNRESTRICTED,
                title = "Segundo plano sin restricciones",
                subtitle = "Permiso total en Android sin consumo extra de batería.",
                granted = batteryUnrestrictedGranted
            )
        )
        if (includeVpn) {
            add(
                PermissionItemStatus(
                    step = PermissionStep.VPN,
                    title = "VPN local y Firewall por app",
                    subtitle = "Filtrado DNS y bloqueo de Wi-Fi/datos sin modo Admin.",
                    granted = vpnPrepared
                )
            )
        }
        add(
            PermissionItemStatus(
                step = PermissionStep.INSTALL_PACKAGES,
                title = "Instalación de aplicaciones (APK)",
                subtitle = "Permite instalar apps y actualizaciones enviadas por MDM-EU.",
                granted = installPackagesGranted
            )
        )
    }

    fun pendingStepsForBatch(context: Context, isDeviceOwner: Boolean): List<PermissionStep> =
        collectPermissionStatuses(context, isDeviceOwner)
            .filter { !it.granted }
            .map { it.step }

    internal fun pendingStepsForBatch(
        isDeviceOwner: Boolean,
        foregroundRuntimeGranted: Boolean,
        batteryUnrestrictedGranted: Boolean = true,
        vpnPrepared: Boolean,
        installPackagesGranted: Boolean,
        includeVpn: Boolean = false
    ): List<PermissionStep> = collectPermissionStatuses(
        isDeviceOwner = isDeviceOwner,
        foregroundRuntimeGranted = foregroundRuntimeGranted,
        batteryUnrestrictedGranted = batteryUnrestrictedGranted,
        vpnPrepared = vpnPrepared,
        installPackagesGranted = installPackagesGranted,
        includeVpn = includeVpn
    ).filter { !it.granted }.map { it.step }
}
