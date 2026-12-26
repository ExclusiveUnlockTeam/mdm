package com.mdm.agent.library

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log
import com.mdm.agent.admin.PolicyManager
import com.mdm.agent.kiosk.KioskActivity
import com.mdm.agent.storage.SecureStorage

class LibraryInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val sha256 = intent.getStringExtra("sha256") ?: return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            val confirmation = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_INTENT)
            }
            if (confirmation != null) {
                PolicyManager(context).beginAgentUpdate(confirmation.component?.packageName)
                context.startActivity(confirmation.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            }
        }

        val commandId = intent.getStringExtra("command_id")
        DeviceLibraryManager(context).clearPending(sha256)
        if (status == PackageInstaller.STATUS_SUCCESS) {
            val installedPkg = intent.getStringExtra("package_name")
            installedPkg?.let { packageName ->
                val manager = DeviceLibraryManager(context)
                manager.markApplied(packageName, sha256)
                if (SecureStorage(context).policy()?.launcherAutoGrantPermissions != false) {
                    runCatching { manager.grantRuntimePermissions(packageName) }
                        .onFailure { Log.w("MDM-EU", "post-install permission grant failed: ${it.message}") }
                }
            }
            intent.getStringExtra("file_path")?.let { java.io.File(it).delete() }
            Log.i("MDM-EU", "library APK installed sha256=$sha256")
            com.mdm.agent.sync.DeviceCommandExecutor.reportCommandStatusAsync(
                context = context,
                receiver = this,
                commandId = commandId,
                status = "applied",
                error = null,
                metrics = installedPkg?.let { mapOf("package_name" to it, "sha256" to sha256) },
            )
        } else {
            val errMsg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
            Log.e("MDM-EU", "library APK install failed: $errMsg")
            com.mdm.agent.sync.DeviceCommandExecutor.reportCommandStatusAsync(
                context = context,
                receiver = this,
                commandId = commandId,
                status = "failed",
                error = errMsg.ifBlank { "Error al instalar APK remoto" },
            )
        }
        PolicyManager(context).restoreKioskPolicy(SecureStorage(context).policy())
        if (commandId.isNullOrBlank()) {
            context.startActivity(Intent(context, KioskActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        }
    }
}
