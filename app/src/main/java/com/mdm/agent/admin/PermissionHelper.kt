package com.mdm.agent.admin

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import androidx.core.content.ContextCompat
import com.mdm.agent.kiosk.ManagedScreenCaptureService

object PermissionHelper {

    fun foregroundRuntimePermissions(): List<String> = buildList {
        add(Manifest.permission.ACCESS_COARSE_LOCATION)
        add(Manifest.permission.ACCESS_FINE_LOCATION)
        add(Manifest.permission.READ_PHONE_STATE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.NEARBY_WIFI_DEVICES)
            add(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun labeledRuntimePermissions(): List<Pair<String, String>> = buildList {
        add("Ubicación aproximada" to Manifest.permission.ACCESS_COARSE_LOCATION)
        add("Ubicación precisa" to Manifest.permission.ACCESS_FINE_LOCATION)
        add("Estado del dispositivo" to Manifest.permission.READ_PHONE_STATE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            add("Ubicación en segundo plano" to Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add("Dispositivos Wi-Fi cercanos" to Manifest.permission.NEARBY_WIFI_DEVICES)
            add("Notificaciones de servicio" to Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun isGranted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun missingForegroundRuntimePermissions(context: Context): List<String> =
        foregroundRuntimePermissions().filter { !isGranted(context, it) }

    fun hasAnyLocationPermission(context: Context): Boolean =
        isGranted(context, Manifest.permission.ACCESS_FINE_LOCATION) ||
            isGranted(context, Manifest.permission.ACCESS_COARSE_LOCATION)

    fun needsBackgroundLocation(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            hasAnyLocationPermission(context) &&
            !isGranted(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION)

    fun allRuntimePermissionsGranted(context: Context): Boolean =
        missingForegroundRuntimePermissions(context).isEmpty() && !needsBackgroundLocation(context)

    fun isInstallPackagesGranted(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    fun isAccessibilityCaptureGranted(context: Context): Boolean =
        ManagedScreenCaptureService.isEnabled(context)

    fun isVpnPrepared(context: Context): Boolean =
        VpnService.prepare(context) == null
}
