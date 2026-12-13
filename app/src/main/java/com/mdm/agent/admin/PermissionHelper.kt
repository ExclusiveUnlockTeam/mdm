package com.mdm.agent.admin

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import androidx.core.content.ContextCompat
import com.mdm.agent.kiosk.ManagedScreenCaptureService
import com.mdm.agent.vpn.Prefs

enum class PermissionStep {
    FOREGROUND_RUNTIME,
    BACKGROUND_LOCATION,
    VPN,
    INSTALL_PACKAGES,
    ACCESSIBILITY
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
        add(Manifest.permission.ACCESS_COARSE_LOCATION)
        add(Manifest.permission.ACCESS_FINE_LOCATION)
        add(Manifest.permission.READ_PHONE_STATE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (includeNetwork) {
                add(Manifest.permission.NEARBY_WIFI_DEVICES)
            }
            add(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun labeledRuntimePermissions(includeNetwork: Boolean = false): List<Pair<String, String>> = buildList {
        add("Ubicación aproximada" to Manifest.permission.ACCESS_COARSE_LOCATION)
        add("Ubicación precisa" to Manifest.permission.ACCESS_FINE_LOCATION)
        add("Estado del dispositivo" to Manifest.permission.READ_PHONE_STATE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            add("Ubicación en segundo plano" to Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (includeNetwork) {
                add("Dispositivos Wi-Fi cercanos" to Manifest.permission.NEARBY_WIFI_DEVICES)
            }
            add("Notificaciones de servicio" to Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun isGranted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun missingForegroundRuntimePermissions(context: Context): List<String> =
        foregroundRuntimePermissions(includeNetwork = isNetworkOrVpnActivated(context))
            .filter { !isGranted(context, it) }

    fun hasAnyLocationPermission(context: Context): Boolean =
        isGranted(context, Manifest.permission.ACCESS_FINE_LOCATION) ||
            isGranted(context, Manifest.permission.ACCESS_COARSE_LOCATION)

    fun isBackgroundLocationGranted(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            isGranted(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION)

    fun needsBackgroundLocation(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            hasAnyLocationPermission(context) &&
            !isGranted(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION)

    fun allRuntimePermissionsGranted(context: Context): Boolean =
        missingForegroundRuntimePermissions(context).isEmpty() && isBackgroundLocationGranted(context)

    fun isInstallPackagesGranted(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    fun isAccessibilityCaptureGranted(context: Context): Boolean =
        ManagedScreenCaptureService.isEnabled(context)

    fun isVpnPrepared(context: Context): Boolean =
        VpnService.prepare(context) == null

    fun collectPermissionStatuses(context: Context, isDeviceOwner: Boolean): List<PermissionItemStatus> =
        collectPermissionStatuses(
            isDeviceOwner = isDeviceOwner,
            supportsBackgroundLocation = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q,
            foregroundRuntimeGranted = missingForegroundRuntimePermissions(context).isEmpty(),
            backgroundLocationGranted = isBackgroundLocationGranted(context),
            vpnPrepared = isVpnPrepared(context),
            installPackagesGranted = isInstallPackagesGranted(context),
            accessibilityGranted = isAccessibilityCaptureGranted(context),
            includeVpn = isNetworkOrVpnActivated(context)
        )

    internal fun collectPermissionStatuses(
        isDeviceOwner: Boolean,
        supportsBackgroundLocation: Boolean,
        foregroundRuntimeGranted: Boolean,
        backgroundLocationGranted: Boolean,
        vpnPrepared: Boolean,
        installPackagesGranted: Boolean,
        accessibilityGranted: Boolean,
        includeVpn: Boolean = false
    ): List<PermissionItemStatus> = buildList {
        if (!isDeviceOwner) {
            add(
                PermissionItemStatus(
                    step = PermissionStep.FOREGROUND_RUNTIME,
                    title = "Permisos de la app",
                    subtitle = "Ubicación, teléfono y notificaciones.",
                    granted = foregroundRuntimeGranted
                )
            )
            if (supportsBackgroundLocation) {
                add(
                    PermissionItemStatus(
                        step = PermissionStep.BACKGROUND_LOCATION,
                        title = "Ubicación en segundo plano",
                        subtitle = "Selecciona «Permitir todo el tiempo» para telemetría continua.",
                        granted = backgroundLocationGranted
                    )
                )
            }
        }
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
        add(
            PermissionItemStatus(
                step = PermissionStep.ACCESSIBILITY,
                title = "Captura / Accesibilidad remota",
                subtitle = "Necesaria para soporte remoto en segundo plano.",
                granted = accessibilityGranted
            )
        )
    }

    fun pendingStepsForBatch(context: Context, isDeviceOwner: Boolean): List<PermissionStep> =
        collectPermissionStatuses(context, isDeviceOwner)
            .filter { !it.granted }
            .map { it.step }

    internal fun pendingStepsForBatch(
        isDeviceOwner: Boolean,
        supportsBackgroundLocation: Boolean,
        foregroundRuntimeGranted: Boolean,
        backgroundLocationGranted: Boolean,
        vpnPrepared: Boolean,
        installPackagesGranted: Boolean,
        accessibilityGranted: Boolean,
        includeVpn: Boolean = false
    ): List<PermissionStep> = collectPermissionStatuses(
        isDeviceOwner = isDeviceOwner,
        supportsBackgroundLocation = supportsBackgroundLocation,
        foregroundRuntimeGranted = foregroundRuntimeGranted,
        backgroundLocationGranted = backgroundLocationGranted,
        vpnPrepared = vpnPrepared,
        installPackagesGranted = installPackagesGranted,
        accessibilityGranted = accessibilityGranted,
        includeVpn = includeVpn
    ).filter { !it.granted }.map { it.step }
}
