package com.mdm.agent.admin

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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mdm.agent.api.MyMDMApi
import com.mdm.agent.ui.theme.MdmeuTheme
import com.mdm.agent.ui.theme.PgAccent
import com.mdm.agent.ui.theme.PgBg
import com.mdm.agent.ui.theme.PgDanger
import com.mdm.agent.ui.theme.PgLine
import com.mdm.agent.ui.theme.PgSurface
import kotlin.concurrent.thread

class AdminPolicyComplianceActivity : ComponentActivity() {
    private var statusText by mutableStateOf("Bloqueando restablecimiento e inscribiendo dispositivo en MDM-EU…")
    private var errorText by mutableStateOf<String?>(null)
    private var isBusy by mutableStateOf(true)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setFinishOnTouchOutside(false)
        ProvisioningExtrasStore.fromIntent(intent)?.let { ProvisioningExtrasStore.save(this, it) }
        // Lock down anti-reset immediately so Setup Wizard or third-party packages cannot reset the phone.
        AntiResetGuard.activateQrAntiResetLock(this)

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
                            if (!isBusy && errorText != null) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Button(
                                    onClick = { enroll() },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Reintentar")
                                }
                                OutlinedButton(
                                    onClick = {
                                        AntiResetGuard.activateQrAntiResetLock(applicationContext)
                                        setResult(RESULT_OK)
                                        finish()
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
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

    private fun enroll() {
        isBusy = true
        errorText = null
        statusText = "Protegiendo dispositivo contra restablecimiento e inscribiendo en MDM-EU…"
        thread {
            try {
                AntiResetGuard.activateQrAntiResetLock(applicationContext)
                // Brief retry in case post-QR Wi-Fi connection is still completing DHCP/DNS.
                try {
                    ProvisioningRunner.runIfNeeded(applicationContext, activateKiosk = false)
                } catch (firstError: Exception) {
                    Thread.sleep(2000L)
                    ProvisioningRunner.runIfNeeded(applicationContext, activateKiosk = false)
                }
                AntiResetGuard.activateQrAntiResetLock(applicationContext)
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        setResult(RESULT_OK)
                        finish()
                    }
                }
            } catch (e: Exception) {
                AntiResetGuard.activateQrAntiResetLock(applicationContext)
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
