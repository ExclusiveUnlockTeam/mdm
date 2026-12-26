package com.mdm.agent.sync

import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.provider.Settings
import com.mdm.agent.admin.AdminReceiver
import com.mdm.agent.admin.BlacklistAction
import com.mdm.agent.admin.LocalPolicyController
import com.mdm.agent.api.MyMDMApi
import com.mdm.agent.api.models.optNonNullString
import com.mdm.agent.api.models.optNonNullStringAt
import com.mdm.agent.api.models.optNonNullStringOf
import com.mdm.agent.core.Outcome
import com.mdm.agent.library.DeviceLibraryManager
import com.mdm.agent.storage.SecureStorage
import com.mdm.agent.update.AgentUpdateManager
import org.json.JSONArray
import org.json.JSONObject
import kotlin.concurrent.thread

class DeviceCommandExecutor(private val context: Context) {
    fun execute(command: JSONObject, api: MyMDMApi) {
        val id = command.optNonNullString("id") ?: return
        try {
            val payload = command.optJSONObject("payload") ?: JSONObject()
            val controller = LocalPolicyController(context)
            when (command.optString("type").trim().lowercase()) {
                "agent_update" -> {
                    api.commandStatus(id, "dispatched")
                    check(AgentUpdateManager(context).checkAndInstall(api, force = true, commandId = id)) {
                        "No hay actualización disponible"
                    }
                }
                "set_volume" -> {
                    val audio = context.getSystemService(AudioManager::class.java)
                    check(!audio.isVolumeFixed) { "El volumen es fijo en este dispositivo" }
                    require(payload.has("value") && !payload.isNull("value")) { "Falta payload.value" }
                    val percent = payload.getInt("value").coerceIn(0, 100)
                    val target = DeviceControlValues.volumeIndex(percent, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC))
                    audio.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
                    api.commandStatus(id, "applied")
                }
                "set_brightness" -> {
                    val dpm = context.getSystemService(DevicePolicyManager::class.java)
                    val admin = ComponentName(context, AdminReceiver::class.java)
                    check(dpm.isDeviceOwnerApp(context.packageName)) { "MDM-EU no es Device Owner" }
                    require(payload.has("value") && !payload.isNull("value")) { "Falta payload.value" }
                    val percent = payload.getInt("value").coerceIn(0, 100)
                    val target = DeviceControlValues.brightness(percent)
                    dpm.setSystemSetting(admin, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL.toString())
                    dpm.setSystemSetting(admin, Settings.System.SCREEN_BRIGHTNESS, target.toString())
                    api.commandStatus(id, "applied")
                }
                "list_apps", "report_apps" -> {
                    val includeSystem = payload.optBoolean("include_system", true)
                    val inventory = DeviceTelemetry.collectInstalledPackages(
                        context = context,
                        includeSystem = includeSystem,
                        maxItems = payload.optInt("limit", 400).coerceIn(1, 500),
                        queryLiveDpmState = true,
                    )
                    api.commandStatus(
                        id = id,
                        status = "applied",
                        metrics = mapOf(
                            "installed_app_count" to inventory.totalCount,
                            "installed_apps" to inventory.items,
                        ),
                    )
                }
                "install_app", "install_apk" -> {
                    val url = payload.optNonNullStringOf("url", "download_url", "apk_url")
                    val sha256 = payload.optNonNullStringOf("sha256", "apk_sha256")
                    val expectedPkg = payload.optNonNullStringOf("package_name", "package")
                    api.commandStatus(id, "dispatched")
                    val pkg = DeviceLibraryManager(context).installFromRemote(
                        api = api,
                        url = url,
                        expectedSha256 = sha256,
                        expectedPackageName = expectedPkg,
                        commandId = id,
                    )
                    api.commandStatus(id, "dispatched", metrics = mapOf("package_name" to pkg))
                }
                "uninstall_app", "remove_app" -> {
                    val pkg = payload.optNonNullStringOf("package_name", "package")
                        ?: error("Falta payload.package_name")
                    val isDeviceOwner = controller.isDeviceOwner()
                    val outcome = controller.apps.uninstallApp(pkg, commandId = if (isDeviceOwner) id else null)
                    reportOutcome(api, id, outcome, successStatus = if (isDeviceOwner) "dispatched" else "applied")
                }
                "block_package", "block_app" -> {
                    val pkg = payload.optNonNullStringOf("package_name", "package")
                        ?: error("Falta payload.package_name")
                    val action = parseBlacklistAction(payload.optNonNullString("action"))
                    val domains = payload.optStringList("domains")
                    val blockWifi = payload.optBoolean("block_wifi", true)
                    val blockMobile = payload.optBoolean("block_mobile", true)
                    val outcome = controller.apps.blockPackageCompletely(
                        packageName = pkg,
                        action = action,
                        extraDomains = domains,
                        addToManualBlacklist = true,
                        rebuildVpn = true,
                        blockWifi = blockWifi,
                        blockMobile = blockMobile,
                        respectProtectedCore = true,
                    )
                    reportOutcome(api, id, outcome, metrics = mapOf("package_name" to pkg, "action" to action.name.lowercase()))
                }
                "block_packages" -> {
                    val packages = payload.optStringList("packages")
                    require(packages.isNotEmpty()) { "Falta payload.packages" }
                    val action = parseBlacklistAction(payload.optNonNullString("action"))
                    val outcome = controller.apps.blockPackagesBulk(packages, action = action)
                    reportOutcome(api, id, outcome, metrics = mapOf("count" to packages.size, "action" to action.name.lowercase()))
                }
                "unblock_package", "unblock_app" -> {
                    val pkg = payload.optNonNullStringOf("package_name", "package")
                        ?: error("Falta payload.package_name")
                    val outcome = controller.apps.unblockManualPackage(pkg, rebuildVpn = true)
                    reportOutcome(api, id, outcome, metrics = mapOf("package_name" to pkg))
                }
                "unblock_packages" -> {
                    val packages = payload.optStringList("packages")
                    require(packages.isNotEmpty()) { "Falta payload.packages" }
                    val outcome = controller.apps.restorePackagesBulk(packages)
                    reportOutcome(api, id, outcome, metrics = mapOf("count" to packages.size))
                }
                "set_app_network", "firewall_app" -> {
                    val pkg = payload.optNonNullStringOf("package_name", "package")
                        ?: error("Falta payload.package_name")
                    val blockWifi = payload.optBoolean("block_wifi", false)
                    val blockMobile = payload.optBoolean("block_mobile", false)
                    controller.network.setAppNetworkRule(pkg, blockWifi, blockMobile)
                    api.commandStatus(
                        id,
                        "applied",
                        metrics = mapOf("package_name" to pkg, "block_wifi" to blockWifi, "block_mobile" to blockMobile),
                    )
                }
                "force_stop", "stop_app" -> {
                    val pkg = payload.optNonNullStringOf("package_name", "package")
                        ?: error("Falta payload.package_name")
                    reportOutcome(api, id, controller.apps.forceStopApp(pkg), metrics = mapOf("package_name" to pkg))
                }
                "clear_app_data" -> {
                    val pkg = payload.optNonNullStringOf("package_name", "package")
                        ?: error("Falta payload.package_name")
                    reportOutcome(api, id, controller.apps.clearAppCacheAndData(pkg), metrics = mapOf("package_name" to pkg))
                }
                "set_dns", "configure_dns", "sync_dns" -> {
                    val mode = payload.optNonNullString("mode")
                        ?: if (command.optString("type").trim().equals("sync_dns", ignoreCase = true)) "remote_json" else null
                    val server = payload.optNonNullStringOf("server", "primary", "private_dns_host", "dns_server")
                    val secondary = payload.optNonNullString("secondary")
                    val remoteUrl = payload.optNonNullStringOf("remote_dns_url", "url")
                    val outcome = controller.network.applyRemoteDnsConfig(
                        mode = mode,
                        server = server,
                        secondary = secondary,
                        remoteDnsUrl = remoteUrl,
                        blockedDomains = payload.optStringList("blocked_domains"),
                        allowedDomains = payload.optStringList("allowed_domains"),
                        syncRemoteUrl = true,
                    )
                    reportOutcome(
                        api,
                        id,
                        outcome,
                        metrics = mapOf("dns_config" to controller.network.currentDnsStatusJson()),
                    )
                }
                "clear_dns" -> {
                    val outcome = controller.network.applyAutoDns()
                    reportOutcome(
                        api,
                        id,
                        outcome,
                        metrics = mapOf("dns_config" to controller.network.currentDnsStatusJson()),
                    )
                }
                else -> error("Comando desconocido")
            }
        } catch (e: Exception) {
            runCatching { api.commandStatus(id, "failed", (e.message ?: e.javaClass.simpleName).take(2000)) }
        }
    }

    private fun reportOutcome(
        api: MyMDMApi,
        id: String,
        outcome: Outcome<*>,
        successStatus: String = "applied",
        metrics: Map<String, Any?>? = null,
    ) {
        when (outcome) {
            is Outcome.Success -> api.commandStatus(id, successStatus, metrics = metrics)
            is Outcome.Failure -> api.commandStatus(id, "failed", outcome.reason.take(2000), metrics = metrics)
        }
    }

    private fun parseBlacklistAction(raw: String?): BlacklistAction = when (raw?.trim()?.lowercase()) {
        "suspend", "suspended" -> BlacklistAction.SUSPEND
        "none", "network", "firewall" -> BlacklistAction.NONE
        else -> BlacklistAction.HIDE
    }

    private fun JSONObject.optStringList(key: String): List<String> {
        val arr: JSONArray = optJSONArray(key) ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optNonNullStringAt(it) }.distinct()
    }

    companion object {
        internal fun reportCommandStatusAsync(
            context: Context,
            receiver: BroadcastReceiver,
            commandId: String?,
            status: String,
            error: String?,
            metrics: Map<String, Any?>? = null,
        ) {
            val cleanId = commandId?.trim()?.takeIf { it.isNotBlank() } ?: return
            val appContext = context.applicationContext
            val pendingResult = receiver.goAsync()
            thread {
                try {
                    val storage = SecureStorage(appContext)
                    val server = storage.serverUrl() ?: return@thread
                    val credential = storage.credential() ?: return@thread
                    runCatching {
                        MyMDMApi(server, credential).commandStatus(cleanId, status, error, metrics)
                    }
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }
}
