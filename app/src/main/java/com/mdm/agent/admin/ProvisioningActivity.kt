package com.mdm.agent.admin

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mdm.agent.api.MyMDMApi
import com.mdm.agent.console.AdbConsoleRunner
import com.mdm.agent.enrollment.EnrollmentManager
import com.mdm.agent.kiosk.KioskActivity
import com.mdm.agent.storage.SecureStorage
import com.mdm.agent.ui.theme.MdmeuTheme
import com.mdm.agent.ui.theme.PgAccent
import com.mdm.agent.ui.theme.PgBg
import com.mdm.agent.ui.theme.PgDanger
import com.mdm.agent.ui.theme.PgLine
import com.mdm.agent.ui.theme.PgOk
import com.mdm.agent.ui.theme.PgOnAccent
import com.mdm.agent.ui.theme.PgSurface
import kotlin.concurrent.thread

class ProvisioningActivity : ComponentActivity() {
    private var errorText by mutableStateOf<String?>(null)
    private var isBusy by mutableStateOf(true)
    private var adbEnabled by mutableStateOf(false)
    private var adbMessage by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setFinishOnTouchOutside(false)
        ProvisioningExtrasStore.fromIntent(intent)?.let { ProvisioningExtrasStore.save(this, it) }
        adbEnabled = AdbConsoleRunner.verifyAdbStatus(this).isReadyForAdb

        setContent {
            MdmeuTheme {
                BackHandler(enabled = true) {
                    if (!isBusy && errorText != null) {
                        setResult(RESULT_CANCELED)
                        finish()
                    }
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
                                tint = if (errorText != null) PgDanger else PgAccent,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = if (errorText != null) "Enrollment cancelado" else "Aprovisionamiento MDM-EU",
                                style = MaterialTheme.typography.titleLarge
                            )
                            if (isBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(30.dp))
                                Text(
                                    text = "Validando inscripción en servidor…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                                OutlinedButton(
                                    onClick = {
                                        val (ok, msg) = PolicyManager(this@ProvisioningActivity).enableAdbDuringEnrollment()
                                        adbEnabled = ok || AdbConsoleRunner.verifyAdbStatus(this@ProvisioningActivity).isReadyForAdb
                                        adbMessage = msg
                                    },
                                    enabled = !adbEnabled,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .minimumInteractiveComponentSize()
                                        .testTag("provisioning_enable_adb_button")
                                ) {
                                    Text(if (adbEnabled) "ADB activo" else "ENABLE ADB")
                                }
                                if (adbMessage != null) {
                                    Text(
                                        text = adbMessage!!,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (adbEnabled) PgOk else PgDanger,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            } else if (errorText != null) {
                                Text(
                                    text = errorText!!,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = PgDanger,
                                    textAlign = TextAlign.Center
                                )
                                Button(
                                    onClick = {
                                        setResult(RESULT_CANCELED)
                                        finish()
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = PgDanger,
                                        contentColor = PgOnAccent
                                    ),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .minimumInteractiveComponentSize()
                                        .testTag("provisioning_cancel_enrollment_button")
                                ) {
                                    Text("Cancelar enrollment")
                                }
                            }
                        }
                    }
                }
            }
        }

        thread {
            try {
                ProvisioningRunner.runIfNeeded(this)
                if (!SecureStorage(this).hasEnrollment()) {
                    error("No se recibieron credenciales válidas del servidor.")
                }
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        setResult(RESULT_OK)
                        startActivity(
                            Intent(this, KioskActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        )
                        finish()
                    }
                }
            } catch (e: Exception) {
                EnrollmentManager(applicationContext).cancelFailedEnrollment()
                val clean = MyMDMApi.cleanExceptionMessage(e, "Token inválido o dispositivo no registrado.")
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        setResult(RESULT_CANCELED)
                        isBusy = false
                        errorText = "$clean\n\nNo se aplicó ninguna configuración ni restricción en el equipo."
                    }
                }
            }
        }
    }
}
