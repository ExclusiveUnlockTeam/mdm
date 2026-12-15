package com.mdm.agent.admin

import android.app.admin.DevicePolicyManager
import android.os.Bundle
import android.os.UserManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mdm.agent.api.MyMDMApi
import com.mdm.agent.ui.theme.PgDangerSoft
import com.mdm.agent.ui.theme.MdmeuTheme
import com.mdm.agent.ui.theme.PgAccent
import com.mdm.agent.ui.theme.PgBg
import com.mdm.agent.ui.theme.PgDanger
import com.mdm.agent.ui.theme.PgLine
import com.mdm.agent.ui.theme.PgOk
import com.mdm.agent.ui.theme.PgOkSoft
import com.mdm.agent.ui.theme.PgSurface
import com.mdm.agent.vpn.Prefs
import kotlin.concurrent.thread

class AdminPolicyComplianceActivity : ComponentActivity() {
    private var statusText by mutableStateOf("Bloqueando restablecimiento e inscribiendo dispositivo en MDM-EU…")
    private var errorText by mutableStateOf<String?>(null)
    private var isBusy by mutableStateOf(true)
    private var enrollmentReady by mutableStateOf(false)
    private var adbChoiceConfirmed by mutableStateOf(false)
    private var adbEnabled by mutableStateOf(false)
    private var adbStatusMessage by mutableStateOf<String?>(null)
    private var adbErrorMessage by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setFinishOnTouchOutside(false)
        ProvisioningExtrasStore.fromIntent(intent)?.let { ProvisioningExtrasStore.save(this, it) }
        // Lock down core anti-reset restrictions immediately without blocking UI thread or Setup Wizard helpers.
        AntiResetGuard.activateBasicRestrictionsOnly(this)

        setContent {
            MdmeuTheme {
                BackHandler(enabled = true) {
                    // Never allow Back during ADMIN_POLICY_COMPLIANCE: returning RESULT_CANCELED triggers OEM factory reset.
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(PgBg)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = PgSurface),
                        border = BorderStroke(1.dp, PgLine),
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 460.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = PgAccent,
                                modifier = Modifier.size(36.dp)
                            )
                            Text("Configuración MDM-EU", style = MaterialTheme.typography.titleLarge)
                            if (isBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(30.dp))
                            }
                            Text(
                                text = errorText ?: statusText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (errorText != null) PgDanger else MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )

                            Surface(
                                color = PgBg,
                                shape = RoundedCornerShape(16.dp),
                                border = BorderStroke(1.dp, PgLine),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Terminal,
                                            contentDescription = null,
                                            tint = PgAccent,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = "Opción de depuración ADB",
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                    }
                                    Text(
                                        text = "Puedes activar ADB antes de finalizar o presionar SKIP para continuar con el enrollment.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )

                                    if (adbStatusMessage != null) {
                                        Surface(
                                            color = PgOkSoft,
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                text = adbStatusMessage!!,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = PgOk,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                            )
                                        }
                                    }
                                    if (adbErrorMessage != null) {
                                        Surface(
                                            color = PgDangerSoft,
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                text = adbErrorMessage!!,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = PgDanger,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                            )
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Button(
                                            onClick = { enableAdbAndContinue() },
                                            enabled = !adbEnabled,
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .minimumInteractiveComponentSize()
                                                .testTag("compliance_enable_adb_button")
                                        ) {
                                            Text(
                                                text = "ENABLE ADB",
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        OutlinedButton(
                                            onClick = { skipAdbAndContinue() },
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .minimumInteractiveComponentSize()
                                                .testTag("compliance_skip_adb_button")
                                        ) {
                                            Text(
                                                text = "SKIP",
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }

                            if (!isBusy && errorText != null) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Button(
                                    onClick = { enroll() },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .minimumInteractiveComponentSize()
                                ) {
                                    Text("Reintentar")
                                }
                                OutlinedButton(
                                    onClick = { completeCompliance() },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .minimumInteractiveComponentSize()
                                ) {
                                    Text("Continuar y enrolar después")
                                }
                            }
                        }
                    }
                }
            }
        }

        enroll()
    }

    private fun enableAdbAndContinue() {
        val dpm = getSystemService(DevicePolicyManager::class.java)
        val adminDeLaApp = AdminReceiver.getComponentName(this)
        val result = runCatching {
            check(dpm != null && dpm.isDeviceOwnerApp(packageName)) {
                "MDM-EU debe ser Device Owner para habilitar ADB."
            }
            dpm.clearUserRestriction(adminDeLaApp, UserManager.DISALLOW_DEBUGGING_FEATURES)
            Prefs(this).setRestrictionEnabled(UserManager.DISALLOW_DEBUGGING_FEATURES, false)
            dpm.setGlobalSetting(adminDeLaApp, "adb_enabled", "1")
        }
        result.onSuccess {
            adbEnabled = true
            adbErrorMessage = null
            adbStatusMessage = "ADB habilitado (adb_enabled = 1)."
            adbChoiceConfirmed = true
            if (enrollmentReady) {
                completeCompliance()
            } else if (errorText == null) {
                statusText = "ADB habilitado. Completando inscripción en MDM-EU…"
            }
        }.onFailure { err ->
            adbErrorMessage = err.message ?: "No se pudo habilitar ADB."
        }
    }

    private fun skipAdbAndContinue() {
        adbChoiceConfirmed = true
        if (!adbEnabled && adbStatusMessage == null) {
            adbStatusMessage = "Opción ADB omitida."
        }
        if (enrollmentReady) {
            completeCompliance()
        } else if (errorText == null) {
            statusText = "Continuando inscripción en MDM-EU…"
        }
    }

    private fun completeCompliance() {
        val appContext = applicationContext
        AntiResetGuard.activateBasicRestrictionsOnly(appContext)
        thread {
            val storage = com.mdm.agent.storage.SecureStorage(appContext)
            if (storage.hasEnrollment()) {
                storage.policy()?.let { PolicyManager(appContext).apply(it, launchKiosk = false) }
                com.mdm.agent.sync.DeviceSyncService.start(appContext)
            }
            AntiResetGuard.activateQrAntiResetLock(appContext)
            AntiBypassManager.enforce(appContext)
        }
        if (!isFinishing && !isDestroyed) {
            setResult(RESULT_OK)
            finish()
        }
    }

    private fun enroll() {
        isBusy = true
        errorText = null
        enrollmentReady = false
        statusText = "Protegiendo dispositivo contra restablecimiento e inscribiendo en MDM-EU…"
        thread {
            try {
                AntiResetGuard.activateBasicRestrictionsOnly(applicationContext)
                // Retry briefly in case post-QR Wi-Fi connection is still completing DHCP/DNS.
                val enrolledPolicy = try {
                    ProvisioningRunner.runIfNeeded(applicationContext, activateKiosk = false)
                } catch (_: Exception) {
                    Thread.sleep(2000L)
                    ProvisioningRunner.runIfNeeded(applicationContext, activateKiosk = false)
                }
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        isBusy = false
                        enrollmentReady = true
                        if (adbChoiceConfirmed) {
                            completeCompliance()
                        } else {
                            statusText = if (enrolledPolicy != null) {
                                "Dispositivo inscrito. Presiona ENABLE ADB o SKIP para continuar."
                            } else {
                                "Listo para finalizar. Presiona ENABLE ADB o SKIP para continuar."
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                AntiResetGuard.activateBasicRestrictionsOnly(applicationContext)
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        isBusy = false
                        val clean = MyMDMApi.cleanExceptionMessage(e, "No se pudo completar la inscripción.")
                        errorText = "Error de inscripción: $clean\n\nLa protección anti-restablecimiento ya quedó activa. Puedes reintentar o continuar."
                    }
                }
            }
        }
    }
}
