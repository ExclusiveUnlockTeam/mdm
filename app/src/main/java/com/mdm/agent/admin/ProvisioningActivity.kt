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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mdm.agent.kiosk.KioskActivity
import com.mdm.agent.ui.theme.MdmeuTheme
import com.mdm.agent.ui.theme.PgAccent
import com.mdm.agent.ui.theme.PgBg
import com.mdm.agent.ui.theme.PgDanger
import com.mdm.agent.ui.theme.PgLine
import com.mdm.agent.ui.theme.PgSurface
import kotlin.concurrent.thread

class ProvisioningActivity : ComponentActivity() {
    private var errorText by mutableStateOf<String?>(null)
    private var isBusy by mutableStateOf(true)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setFinishOnTouchOutside(false)
        ProvisioningExtrasStore.fromIntent(intent)?.let { ProvisioningExtrasStore.save(this, it) }
        AntiResetGuard.activateBasicRestrictionsOnly(this)

        setContent {
            MdmeuTheme {
                BackHandler(enabled = true) {}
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
                            Text("Aprovisionamiento MDM-EU", style = MaterialTheme.typography.titleLarge)
                            if (isBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(30.dp))
                                Text(
                                    text = "Aplicando perfil gestionado…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            } else if (errorText != null) {
                                Text(
                                    text = errorText!!,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = PgDanger,
                                    textAlign = TextAlign.Center
                                )
                                Button(
                                    onClick = {
                                        startActivity(Intent(this@ProvisioningActivity, KioskActivity::class.java))
                                        finish()
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Continuar al panel")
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
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        startActivity(
                            Intent(this, KioskActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        )
                        finish()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    isBusy = false
                    errorText = "Error de aprovisionamiento: ${e.message}"
                }
            }
        }
    }
}
