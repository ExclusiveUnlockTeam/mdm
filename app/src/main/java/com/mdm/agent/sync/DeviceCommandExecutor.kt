package com.mdm.agent.sync

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.provider.Settings
import com.mdm.agent.admin.AdminReceiver
import com.mdm.agent.api.MyMDMApi
import com.mdm.agent.update.AgentUpdateManager
import org.json.JSONObject

class DeviceCommandExecutor(private val context: Context) {
    fun execute(command: JSONObject, api: MyMDMApi) {
        val id = if (command.has("id") && !command.isNull("id")) {
            command.opt("id")?.toString()?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
        } else {
            null
        } ?: return
        try {
            val payload = command.optJSONObject("payload")
            when (command.optString("type").trim()) {
                "agent_update" -> {
                    api.commandStatus(id, "dispatched")
                    check(AgentUpdateManager(context).checkAndInstall(api, force = true, commandId = id)) { "No hay actualización disponible" }
                }
                "set_volume" -> {
                    val audio = context.getSystemService(AudioManager::class.java)
                    check(!audio.isVolumeFixed) { "El volumen es fijo en este dispositivo" }
                    require(payload != null && payload.has("value") && !payload.isNull("value")) { "Falta payload.value" }
                    val percent = payload.getInt("value").coerceIn(0, 100)
                    val target = DeviceControlValues.volumeIndex(percent, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC))
                    audio.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
                    api.commandStatus(id, "applied")
                }
                "set_brightness" -> {
                    val dpm = context.getSystemService(DevicePolicyManager::class.java)
                    val admin = ComponentName(context, AdminReceiver::class.java)
                    check(dpm.isDeviceOwnerApp(context.packageName)) { "MDM-EU no es Device Owner" }
                    require(payload != null && payload.has("value") && !payload.isNull("value")) { "Falta payload.value" }
                    val percent = payload.getInt("value").coerceIn(0, 100)
                    val target = DeviceControlValues.brightness(percent)
                    dpm.setSystemSetting(admin, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL.toString())
                    dpm.setSystemSetting(admin, Settings.System.SCREEN_BRIGHTNESS, target.toString())
                    api.commandStatus(id, "applied")
                }
                else -> error("Comando desconocido")
            }
        } catch (e: Exception) {
            runCatching { api.commandStatus(id, "failed", (e.message ?: e.javaClass.simpleName).take(2000)) }
        }
    }
}
