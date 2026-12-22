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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mdm.agent.api.MyMDMApi
import com.mdm.agent.console.AdbConsoleRunner
import com.mdm.agent.enrollment.EnrollmentManager
import com.mdm.agent.kiosk.KioskActivity
import com.mdm.agent.storage.SecureStorage
import com.mdm.agent.ui.components.BrandEnrollmentLoadingScreen
import com.mdm.agent.ui.theme.MdmeuTheme
import com.mdm.agent.ui.theme.PgDanger
import com.mdm.agent.ui.theme.PgLine
import com.mdm.agent.ui.theme.PgOk
import com.mdm.agent.ui.theme.PgOnAccent
import kotlin.concurrent.thread

class ProvisioningActivity : ComponentActivity() {
    private var errorText by mutableStateOf<String?>(null)
    private var isBusy by mutableStateOf(true)
    private var enrollmentComplete by mutableStateOf(false)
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
                if (errorText == null && (isBusy || enrollmentComplete)) {
                    BrandEnrollmentLoadingScreen(
                        isComplete = enrollmentComplete,
                        statusText = if (enrollmentComplete) {
                            "Inscripción completada"
                        } else {
                            "Validando inscripción en servidor…"
                        },
                        onReachedHundred = {
                            if (!isFinishing && !isDestroyed) {
                                setResult(RESULT_OK)
                                startActivity(
                                    Intent(this, KioskActivity::class.java)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                                )
                                finish()
                            }
                        },
                        bottomContent = {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .widthIn(max = 360.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        val (ok, msg) = PolicyManager(this@ProvisioningActivity).enableAdbDuringEnrollment()
                                        adbEnabled = ok || AdbConsoleRunner.verifyAdbStatus(this@ProvisioningActivity).isReadyForAdb
                                        adbMessage = msg
                                    },
                                    enabled = !adbEnabled && !enrollmentComplete,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, Color(0xFF2D3A48)),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = Color.White,
                                        disabledContentColor = Color(0xFF00E676)
                                    ),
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
                            }
                        }
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black)
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Card(
                            shape = RoundedCornerShape(22.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF12161C)),
                            border = BorderStroke(1.dp, PgLine.copy(alpha = 0.25f)),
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
                                    tint = PgDanger,
                                    modifier = Modifier.size(36.dp)
                                )
                                Text(
                                    text = "Enrollment cancelado",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = Color.White
                                )
                                Text(
                                    text = errorText.orEmpty(),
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
                        isBusy = false
                        enrollmentComplete = true
                    }
                }
            } catch (e: Exception) {
                EnrollmentManager(applicationContext).cancelFailedEnrollment()
                val clean = MyMDMApi.cleanExceptionMessage(e, "Token inválido o dispositivo no registrado.")
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        setResult(RESULT_CANCELED)
                        isBusy = false
                        enrollmentComplete = false
                        errorText = "$clean\n\nNo se aplicó ninguna configuración ni restricción en el equipo."
                    }
                }
            }
        }
    }
}
