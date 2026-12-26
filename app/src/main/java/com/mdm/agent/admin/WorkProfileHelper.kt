package com.mdm.agent.admin

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PersistableBundle
import com.mdm.agent.core.Outcome

/**
 * Helper for Android Work Profile (Managed Profile) provisioning and status detection.
 * Uses only standard DevicePolicyManager APIs without bypassing OS restrictions.
 */
object WorkProfileHelper {
    private const val PREFS_NAME = "mdm_provisioning"
    private const val KEY_PREFER_WORK_PROFILE = "prefer_work_profile"

    fun isWorkProfileActive(context: Context): Boolean = runCatching {
        context.getSystemService(DevicePolicyManager::class.java)
            ?.isProfileOwnerApp(context.packageName) == true
    }.getOrDefault(false)

    fun isDeviceOwner(context: Context): Boolean = runCatching {
        context.getSystemService(DevicePolicyManager::class.java)
            ?.isDeviceOwnerApp(context.packageName) == true
    }.getOrDefault(false)

    fun isWorkProfileSupported(context: Context): Boolean =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_MANAGED_USERS)

    fun setWorkProfilePreferred(context: Context, preferred: Boolean) {
        context.createDeviceProtectedStorageContext()
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_PREFER_WORK_PROFILE, preferred)
            .commit()
    }

    fun isWorkProfilePreferred(context: Context): Boolean =
        context.createDeviceProtectedStorageContext()
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_PREFER_WORK_PROFILE, false)

    fun shouldShowModeChooser(allowedModes: List<Int>?, preferWorkProfile: Boolean): Boolean {
        if (preferWorkProfile || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        if (allowedModes.isNullOrEmpty()) return true
        return DevicePolicyManager.PROVISIONING_MODE_MANAGED_PROFILE in allowedModes &&
            DevicePolicyManager.PROVISIONING_MODE_FULLY_MANAGED_DEVICE in allowedModes
    }

    fun enableWorkProfile(context: Context, organizationName: String? = null): Outcome<String> {
        val dpm = context.getSystemService(DevicePolicyManager::class.java)
            ?: return Outcome.Failure("No se pudo acceder a la administración de políticas.")
        if (!dpm.isProfileOwnerApp(context.packageName)) {
            return Outcome.Failure("El perfil de trabajo no está activo.")
        }
        val admin = AdminReceiver.getComponentName(context)
        return runCatching {
            val label = organizationName?.trim()?.takeIf { it.isNotBlank() } ?: "Exclusive Unlock"
            dpm.setProfileName(admin, label)
            dpm.setProfileEnabled(admin)
            Outcome.Success("Perfil de trabajo habilitado ($label).")
        }.getOrElse { error ->
            Outcome.Failure(error.message ?: "No se pudo habilitar el perfil de trabajo.", error)
        }
    }

    fun selectProvisioningMode(allowedModes: List<Int>?, preferWorkProfile: Boolean): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return DevicePolicyManager.PROVISIONING_MODE_FULLY_MANAGED_DEVICE
        }
        return when {
            allowedModes.isNullOrEmpty() ->
                if (preferWorkProfile) {
                    DevicePolicyManager.PROVISIONING_MODE_MANAGED_PROFILE
                } else {
                    DevicePolicyManager.PROVISIONING_MODE_FULLY_MANAGED_DEVICE
                }
            preferWorkProfile && DevicePolicyManager.PROVISIONING_MODE_MANAGED_PROFILE in allowedModes ->
                DevicePolicyManager.PROVISIONING_MODE_MANAGED_PROFILE
            DevicePolicyManager.PROVISIONING_MODE_FULLY_MANAGED_DEVICE in allowedModes ->
                DevicePolicyManager.PROVISIONING_MODE_FULLY_MANAGED_DEVICE
            DevicePolicyManager.PROVISIONING_MODE_MANAGED_PROFILE in allowedModes ->
                DevicePolicyManager.PROVISIONING_MODE_MANAGED_PROFILE
            else -> allowedModes.first()
        }
    }

    fun buildProvisionManagedProfileIntent(context: Context): Intent {
        val extras = ProvisioningExtrasStore.load(context)
        return Intent(DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE).apply {
            putExtra(
                DevicePolicyManager.EXTRA_PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME,
                AdminReceiver.getComponentName(context)
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                putExtra(DevicePolicyManager.EXTRA_PROVISIONING_SKIP_EDUCATION_SCREENS, true)
            }
            if (extras != null) {
                val bundle = PersistableBundle().apply {
                    putString("com.mdm.agent.SERVER_URL", extras.serverUrl)
                    putString("com.mdm.agent.ENROLL_TOKEN", extras.enrollmentToken)
                    putBoolean("com.mdm.agent.ENABLE_ADB", extras.enableAdb)
                }
                putExtra(DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE, bundle)
            }
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    fun tryLaunchWorkProfileSetup(context: Context): Outcome<String> {
        if (isWorkProfileActive(context)) {
            return Outcome.Success("El perfil de trabajo ya está activo en este dispositivo.")
        }
        if (isDeviceOwner(context)) {
            return Outcome.Failure(
                "Este dispositivo ya está configurado como Device Owner. Android no permite crear un perfil de trabajo desde este modo."
            )
        }
        if (!isWorkProfileSupported(context)) {
            return Outcome.Failure("Este dispositivo no admite perfil de trabajo.")
        }
        val dpm = context.getSystemService(DevicePolicyManager::class.java)
            ?: return Outcome.Failure("No se pudo acceder a la administración de políticas del dispositivo.")
        if (!dpm.isProvisioningAllowed(DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE)) {
            return Outcome.Failure(
                "Android no permite iniciar un perfil de trabajo en el estado actual del dispositivo."
            )
        }

        val intent = buildProvisionManagedProfileIntent(context)
        if (intent.resolveActivity(context.packageManager) == null) {
            return Outcome.Failure("El asistente de perfil de trabajo no está disponible en este equipo.")
        }

        return runCatching {
            setWorkProfilePreferred(context, true)
            context.startActivity(intent)
            Outcome.Success("Abriendo asistente de configuración de perfil de trabajo…")
        }.getOrElse { error ->
            setWorkProfilePreferred(context, false)
            Outcome.Failure(
                "No se pudo abrir la configuración de perfil de trabajo.",
                cause = error
            )
        }
    }
}
