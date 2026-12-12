package com.mdm.agent.ui.components

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EnhancedEncryption
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mdm.agent.admin.ProvisioningExtrasStore
import com.mdm.agent.enrollment.EnrollmentManager
import com.mdm.agent.enrollment.EnrollmentRecord
import com.mdm.agent.enrollment.EnrollmentResult
import com.mdm.agent.ui.theme.JetBrainsMonoFamily
import com.mdm.agent.ui.theme.PgAccent
import com.mdm.agent.ui.theme.PgAccentSoft
import com.mdm.agent.ui.theme.PgDanger
import com.mdm.agent.ui.theme.PgLine
import com.mdm.agent.ui.theme.PgOk
import com.mdm.agent.ui.theme.PgOkSoft
import com.mdm.agent.ui.theme.PgOnAccent
import com.mdm.agent.ui.theme.PgSurface
import com.mdm.agent.ui.theme.PgWarn
import com.mdm.agent.ui.theme.PgWarnSoft
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun EnrollmentCard(
    record: EnrollmentRecord?,
    onEnrollmentChanged: () -> Unit,
    modifier: Modifier = Modifier,
    forceExpandForm: Boolean = false
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val enrollmentManager = remember(context) { EnrollmentManager(context) }

    val initialExtras = remember { ProvisioningExtrasStore.load(context) }
    var parsedQrServerUrl by remember { mutableStateOf(initialExtras?.serverUrl) }
    var isProvisioningInput by remember { mutableStateOf(initialExtras != null) }
    var tokenInput by remember {
        mutableStateOf(initialExtras?.enrollmentToken.orEmpty())
    }
    var showToken by remember { mutableStateOf(false) }
    var isEnrolling by remember { mutableStateOf(false) }
    var tokenError by remember { mutableStateOf<String?>(null) }
    var resultBanner by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var showPolicyDialog by remember { mutableStateOf(false) }
    var showUnlinkDialog by remember { mutableStateOf(false) }
    var showReenrollForm by remember(record, forceExpandForm) {
        mutableStateOf(record == null || forceExpandForm)
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = PgSurface),
        border = BorderStroke(1.dp, if (record != null) PgOk.copy(alpha = 0.35f) else PgLine),
        shape = RoundedCornerShape(18.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (record != null) Icons.Rounded.CloudDone else Icons.Rounded.CloudQueue,
                        contentDescription = null,
                        tint = if (record != null) PgOk else PgAccent,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Enrolamiento por Token",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    color = if (record != null) PgOkSoft else PgAccentSoft,
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.EnhancedEncryption,
                            contentDescription = null,
                            tint = if (record != null) PgOk else PgAccent,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (record != null) "AES-256-GCM" else "Sin vincular",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (record != null) PgOk else PgAccent,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            if (record != null && !showReenrollForm) {
                Surface(
                    color = PgAccentSoft,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Device ID: ${record.deviceId}",
                            fontFamily = JetBrainsMonoFamily,
                            style = MaterialTheme.typography.bodySmall,
                            color = PgAccent,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "Servidor: ${record.serverUrl}",
                            fontFamily = JetBrainsMonoFamily,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val syncText = if (record.lastSyncMs > 0L) {
                            SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date(record.lastSyncMs))
                        } else {
                            "Pendiente"
                        }
                        Text(
                            text = "Política guardada: Revisión ${record.policyRevision} · Última sync: $syncText",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Enrolamientos registrados: ${record.tokenUsageCount}",
                            style = MaterialTheme.typography.labelSmall,
                            color = PgOk
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { showPolicyDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("view_stored_policy_button")
                    ) {
                        Text("Ver Política")
                    }
                    OutlinedButton(
                        onClick = {
                            val ok = enrollmentManager.applyStoredPolicyIfPresent()
                            Toast.makeText(
                                context,
                                if (ok) "Última política válida reaplicada" else "Requiere Device Owner o política válida",
                                Toast.LENGTH_SHORT
                            ).show()
                            onEnrollmentChanged()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("reapply_policy_button")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Reaplicar")
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        onClick = { showReenrollForm = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("reenroll_with_token_button")
                    ) {
                        Text("Re-enrolar con token")
                    }
                    TextButton(
                        onClick = { showUnlinkDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("unlink_device_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            tint = PgDanger,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Desvincular", color = PgDanger)
                    }
                }
            }

            if (showReenrollForm) {
                Text(
                    text = "Ingresa tu token numérico de 6 dígitos o pega el JSON del código QR.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = tokenInput,
                    onValueChange = { raw ->
                        tokenError = null
                        resultBanner = null
                        val (parsedServer, parsedToken) = EnrollmentManager.parseProvisioningPayload(raw)
                        if (parsedToken != null) {
                            parsedQrServerUrl = parsedServer
                            isProvisioningInput = true
                            tokenInput = parsedToken.trim()
                            if (!EnrollmentManager.isValidProvisioningToken(parsedToken)) {
                                tokenError = "El token del QR no es válido"
                            }
                        } else if (raw.trimStart().startsWith("{")) {
                            isProvisioningInput = true
                            tokenInput = raw
                        } else {
                            parsedQrServerUrl = null
                            isProvisioningInput = false
                            tokenInput = raw.filter { it.isDigit() }.take(EnrollmentManager.TOKEN_LENGTH)
                        }
                    },
                    label = { Text("Token de 6 dígitos") },
                    placeholder = { Text("Ej. 123456") },
                    leadingIcon = {
                        Icon(Icons.Rounded.Key, contentDescription = null)
                    },
                    singleLine = true,
                    isError = tokenError != null,
                    supportingText = {
                        val msg = tokenError ?: if (isProvisioningInput) {
                            "Token de aprovisionamiento QR (${tokenInput.length} caracteres)"
                        } else {
                            "${tokenInput.length}/${EnrollmentManager.TOKEN_LENGTH} dígitos"
                        }
                        Text(msg)
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showToken = !showToken }) {
                            Icon(
                                imageVector = if (showToken) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = "Mostrar u ocultar token"
                            )
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("enroll_token_input")
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (record != null) {
                        OutlinedButton(
                            onClick = {
                                showReenrollForm = false
                                tokenError = null
                                resultBanner = null
                            },
                            modifier = Modifier
                                .weight(0.75f)
                                .height(50.dp)
                        ) {
                            Text("Cancelar")
                        }
                    }
                    Button(
                        onClick = {
                            val (_, parsedToken) = EnrollmentManager.parseProvisioningPayload(tokenInput)
                            val fromQr = isProvisioningInput || parsedToken != null
                            val candidate = (parsedToken ?: tokenInput).trim()
                            if (!EnrollmentManager.isValidCredential(candidate, fromProvisioning = fromQr)) {
                                val msg = if (fromQr) {
                                    "El token del QR no es válido."
                                } else {
                                    "El token debe ser exactamente de 6 dígitos numéricos."
                                }
                                tokenError = msg
                                resultBanner = false to msg
                                return@Button
                            }
                            tokenError = null
                            isEnrolling = true
                            resultBanner = null
                            scope.launch {
                                val res = withContext(Dispatchers.IO) {
                                    enrollmentManager.enrollWithToken(
                                        rawServerUrl = parsedQrServerUrl ?: EnrollmentManager.DEFAULT_SERVER_URL,
                                        rawTokenOrPayload = candidate,
                                        fromProvisioning = fromQr
                                    )
                                }
                                isEnrolling = false
                                when (res) {
                                    is EnrollmentResult.Success -> {
                                        resultBanner = true to res.message
                                        parsedQrServerUrl = null
                                        tokenInput = ""
                                        tokenError = null
                                        showReenrollForm = false
                                        onEnrollmentChanged()
                                    }
                                    is EnrollmentResult.Failure -> {
                                        resultBanner = false to res.message
                                    }
                                }
                            }
                        },
                        enabled = !isEnrolling,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1.25f)
                            .height(50.dp)
                            .testTag("enroll_submit_button")
                    ) {
                        if (isEnrolling) {
                            CircularProgressIndicator(
                                color = PgOnAccent,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Validando token…")
                        } else {
                            Text("Enrolar Dispositivo")
                        }
                    }
                }
            }

            if (resultBanner != null) {
                val (ok, msg) = resultBanner!!
                Surface(
                    color = if (ok) PgOkSoft else PgWarnSoft,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (ok) PgOk else PgWarn,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }
    }

    if (showPolicyDialog && record != null) {
        AlertDialog(
            onDismissRequest = { showPolicyDialog = false },
            title = { Text("Última política válida (Rev. ${record.policyRevision})") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = record.lastValidPolicyJson,
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showPolicyDialog = false }) {
                    Text("Cerrar")
                }
            }
        )
    }

    if (showUnlinkDialog) {
        AlertDialog(
            onDismissRequest = { showUnlinkDialog = false },
            title = { Text("¿Desvincular dispositivo?") },
            text = {
                Text(
                    "Se eliminarán las credenciales locales y la política guardada. Podrás volver a enrolar con un nuevo token.",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            dismissButton = {
                TextButton(onClick = { showUnlinkDialog = false }) {
                    Text("Cancelar")
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showUnlinkDialog = false
                        enrollmentManager.clearEnrollment()
                        resultBanner = null
                        onEnrollmentChanged()
                    }
                ) {
                    Text("Desvincular", color = PgDanger)
                }
            }
        )
    }
}
