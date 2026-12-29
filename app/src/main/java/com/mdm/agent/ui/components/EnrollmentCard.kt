package com.mdm.agent.ui.components

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.EnhancedEncryption
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mdm.agent.admin.AntiResetGuard
import com.mdm.agent.admin.DeviceAdminHelper
import com.mdm.agent.admin.PermissionHelper
import com.mdm.agent.admin.PolicyManager
import com.mdm.agent.admin.ProvisioningExtrasStore
import com.mdm.agent.api.models.Policy
import com.mdm.agent.enrollment.EnrollmentManager
import com.mdm.agent.enrollment.EnrollmentRecord
import com.mdm.agent.enrollment.EnrollmentResult
import com.mdm.agent.storage.SecureStorage
import com.mdm.agent.ui.theme.JetBrainsMonoFamily
import com.mdm.agent.ui.theme.PgAccent
import com.mdm.agent.ui.theme.PgAccentSoft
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
    manualGateMode: Boolean = false
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val enrollmentManager = remember(context) { EnrollmentManager(context) }
    val secureStorage = remember(context) { SecureStorage(context) }

    val initialExtras = remember(context, record) { ProvisioningExtrasStore.load(context) }
    val isDeviceOwner = remember(context, record) { PolicyManager(context).isDeviceOwner() }
    val antiResetActive = remember(context, record) { AntiResetGuard.isAntiResetLockActive(context) }
    val hideTokenOption = remember(record, initialExtras, isDeviceOwner, antiResetActive) {
        EnrollmentManager.shouldHideTokenOption(
            isEnrolled = record != null,
            enrolledViaQr = record?.enrolledViaQr == true,
            hasQrProvisioningExtras = initialExtras != null,
            isDeviceOwner = isDeviceOwner,
            antiResetLockActive = antiResetActive,
        )
    }
    var tokenInput by remember { mutableStateOf("") }
    var showToken by remember { mutableStateOf(false) }
    var isEnrolling by remember { mutableStateOf(false) }
    var enrollComplete by remember { mutableStateOf(false) }
    var pendingSuccessMessage by remember { mutableStateOf<String?>(null) }
    var pendingEnrolledPolicy by remember { mutableStateOf<Policy?>(null) }
    var tokenError by remember { mutableStateOf<String?>(null) }
    var resultBanner by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var pendingManualCode by remember { mutableStateOf<String?>(null) }

    val adminActivationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { _ ->
        onEnrollmentChanged()
    }

    fun finishEnrollmentOrRequestAdmin(enrolledPolicy: Policy?) {
        if (!DeviceAdminHelper.isDeviceOwner(context) && !DeviceAdminHelper.isAdminActive(context)) {
            DeviceAdminHelper.recordPromptNow(context)
            val launched = runCatching {
                adminActivationLauncher.launch(
                    DeviceAdminHelper.buildActivateIntent(context, enrolledPolicy)
                )
            }.isSuccess
            if (!launched) {
                onEnrollmentChanged()
            }
        } else {
            onEnrollmentChanged()
        }
    }

    fun launchManualEnrollment(candidate: String) {
        tokenError = null
        isEnrolling = true
        enrollComplete = false
        pendingSuccessMessage = null
        pendingEnrolledPolicy = null
        resultBanner = null
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                enrollmentManager.enrollWithToken(
                    rawServerUrl = EnrollmentManager.DEFAULT_SERVER_URL,
                    rawTokenOrPayload = candidate,
                    fromProvisioning = false,
                    promptDeviceAdmin = false
                )
            }
            when (res) {
                is EnrollmentResult.Success -> {
                    secureStorage.markManualCodeUnlocked(candidate)
                    pendingSuccessMessage = res.message
                    pendingEnrolledPolicy = res.policy
                    enrollComplete = true
                }
                is EnrollmentResult.Failure -> {
                    isEnrolling = false
                    enrollComplete = false
                    resultBanner = false to res.message
                }
            }
        }
    }

    val phoneStateLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        val candidate = pendingManualCode
        pendingManualCode = null
        if (candidate != null) {
            launchManualEnrollment(candidate)
        }
    }

    if (isEnrolling) {
        BrandEnrollmentLoadingDialog(
            isComplete = enrollComplete,
            statusText = if (enrollComplete) "Enrolamiento completado" else "Enrolando dispositivo…",
            onReachedHundred = {
                val enrolledPolicy = pendingEnrolledPolicy
                isEnrolling = false
                enrollComplete = false
                resultBanner = true to pendingSuccessMessage.orEmpty()
                pendingSuccessMessage = null
                pendingEnrolledPolicy = null
                tokenInput = ""
                tokenError = null
                finishEnrollmentOrRequestAdmin(enrolledPolicy)
            }
        )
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
                        text = when {
                            hideTokenOption -> "Enrolamiento por QR"
                            manualGateMode -> "Activación inicial"
                            else -> "Enrolamiento por Token"
                        },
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

            if (record != null) {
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
                            text = "Dispositivo vinculado",
                            style = MaterialTheme.typography.bodySmall,
                            color = PgAccent,
                            fontWeight = FontWeight.Medium
                        )
                        val syncText = if (record.lastSyncMs > 0L) {
                            SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date(record.lastSyncMs))
                        } else {
                            "Pendiente"
                        }
                        Text(
                            text = "Última sincronización: $syncText",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else if (hideTokenOption && initialExtras != null) {
                Surface(
                    color = PgAccentSoft,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("qr_enrollment_pending_banner")
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Aprovisionamiento QR detectado. La opción de código manual está oculta para este dispositivo.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Button(
                    onClick = {
                        isEnrolling = true
                        enrollComplete = false
                        pendingSuccessMessage = null
                        pendingEnrolledPolicy = null
                        resultBanner = null
                        scope.launch {
                            val res = withContext(Dispatchers.IO) {
                                enrollmentManager.enrollWithToken(
                                    rawServerUrl = initialExtras.serverUrl,
                                    rawTokenOrPayload = initialExtras.enrollmentToken,
                                    fromProvisioning = true,
                                    promptDeviceAdmin = false
                                )
                            }
                            when (res) {
                                is EnrollmentResult.Success -> {
                                    pendingSuccessMessage = res.message
                                    pendingEnrolledPolicy = res.policy
                                    enrollComplete = true
                                }
                                is EnrollmentResult.Failure -> {
                                    isEnrolling = false
                                    enrollComplete = false
                                    resultBanner = false to res.message
                                }
                            }
                        }
                    },
                    enabled = !isEnrolling,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("enroll_qr_submit_button")
                ) {
                    if (isEnrolling) {
                        CircularProgressIndicator(
                            color = PgOnAccent,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Completando enrolamiento QR…")
                    } else {
                        Text("Completar enrolamiento QR")
                    }
                }
            } else {
                Text(
                    text = if (manualGateMode) {
                        "Ingresa tu código alfanumérico de 12 caracteres para acceder. Solo se solicitará esta primera vez."
                    } else {
                        "Ingresa tu código alfanumérico de 12 caracteres."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = tokenInput,
                    onValueChange = { raw ->
                        tokenError = null
                        resultBanner = null
                        tokenInput = EnrollmentManager.normalizeLicenseCode(raw)
                    },
                    label = { Text("Código de 12 caracteres") },
                    placeholder = { Text("Ej. A1B2C3D4E5F6") },
                    leadingIcon = {
                        Icon(Icons.Rounded.Key, contentDescription = null)
                    },
                    singleLine = true,
                    isError = tokenError != null,
                    supportingText = {
                        val msg = tokenError ?: "${tokenInput.length}/${EnrollmentManager.TOKEN_LENGTH} caracteres alfanuméricos"
                        Text(msg)
                    },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Ascii
                    ),
                    visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showToken = !showToken }) {
                            Icon(
                                imageVector = if (showToken) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = "Mostrar u ocultar código"
                            )
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("enroll_token_input")
                )

                Button(
                    onClick = {
                        val candidate = tokenInput.trim()
                        if (!EnrollmentManager.isValidEnrollmentToken(candidate)) {
                            val msg = "El código debe ser exactamente de 12 caracteres alfanuméricos."
                            tokenError = msg
                            resultBanner = false to msg
                            return@Button
                        }
                        if (!isDeviceOwner && !PermissionHelper.isGranted(context, Manifest.permission.READ_PHONE_STATE)) {
                            pendingManualCode = candidate
                            phoneStateLauncher.launch(Manifest.permission.READ_PHONE_STATE)
                        } else {
                            launchManualEnrollment(candidate)
                        }
                    },
                    enabled = !isEnrolling,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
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
                        Text("Validando código…")
                    } else {
                        Text(if (manualGateMode) "Activar y acceder" else "Enrolar Dispositivo")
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
}
