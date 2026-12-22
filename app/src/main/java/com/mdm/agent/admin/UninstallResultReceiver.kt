package com.mdm.agent.admin

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.widget.Toast

/**
 * Receives the result of a PackageInstaller.uninstall() request initiated from the Apps section.
 */
class UninstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pkg = intent.getStringExtra(EXTRA_PACKAGE_NAME).orEmpty()
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirmIntent != null) {
                    confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(confirmIntent) }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                if (pkg.isNotBlank()) {
                    AppListCache.removePackage(context.applicationContext, pkg)
                }
                val label = pkg.ifBlank { "Aplicación" }
                Toast.makeText(context, "Desinstalada: $label", Toast.LENGTH_SHORT).show()
            }
            PackageInstaller.STATUS_FAILURE_BLOCKED -> {
                Toast.makeText(
                    context,
                    "Desinstalación bloqueada por política del sistema${if (pkg.isNotBlank()) " ($pkg)" else ""}.",
                    Toast.LENGTH_LONG
                ).show()
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                Toast.makeText(context, "Desinstalación cancelada.", Toast.LENGTH_SHORT).show()
            }
            else -> {
                val detail = message.ifBlank { "No se pudo desinstalar $pkg." }
                Toast.makeText(context, detail, Toast.LENGTH_LONG).show()
            }
        }
    }

    companion object {
        const val EXTRA_PACKAGE_NAME = "extra_package_name"
    }
}
