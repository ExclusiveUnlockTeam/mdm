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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.WorkOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mdm.agent.R
import com.mdm.agent.api.MyMDMApi
import com.mdm.agent.console.AdbConsoleRunner
import com.mdm.agent.core.Outcome
import com.mdm.agent.enrollment.EnrollmentManager
import com.mdm.agent.storage.SecureStorage
import com.mdm.agent.sync.DeviceSyncService
import com.mdm.agent.ui.components.BrandEnrollmentLoadingScreen
import com.mdm.agent.ui.theme.MdmeuTheme
import com.mdm.agent.ui.theme.PgAccent
import com.mdm.agent.ui.theme.PgDanger
import com.mdm.agent.ui.theme.PgDangerSoft
import com.mdm.agent.ui.theme.PgLine
import com.mdm.agent.ui.theme.PgOk
import com.mdm.agent.ui.theme.PgOkSoft
import com.mdm.agent.ui.theme.PgOnAccent
import com.mdm.agent.vpn.MdmPackageDnsMonitor
import kotlin.concurrent.thread

class AdminPolicyComplianceActivity : ComponentActivity() {
    private var statusText by mutableStateOf("Validando inscripción en MDM-EU…")
    private var errorText by mutableStateOf<String?>(null)
    private var canRetry by mutableStateOf(false)
    private var isBusy by mutableStateOf(true)
    private var enrollmentReady by mutableStateOf(false)
    private var adbChoiceConfirmed by mutableStateOf(false)
    private var adbEnabled by mutableStateOf(false)
    private var adbStatusMessage by mutableStateOf<String?>(null)
    private var adbErrorMessage by mutableStateOf<String?>(null)
    private var inMemoryExtras: ProvisioningExtras? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setFinishOnTouchOutside(false)
        inMemoryExtras = ProvisioningExtrasStore.fromIntent(intent) ?: ProvisioningExtrasStore.load(this)
        inMemoryExtras?.let { ProvisioningExtrasStore.save(this, it) }

        val initialAdb = AdbConsoleRunner.verifyAdbStatus(this)
        if (initialAdb.isReadyForAdb) {
            adbEnabled = true
            adbStatusMessage = "ADB ya verificado activo (adb_enabled = 1)."
        }

        setContent {
            MdmeuTheme {
                BackHandler(enabled = true) {
                    if (!isBusy && errorText != null) {
                        cancelEnrollmentAndFinish()
                    }
                }
                if (errorText == null) {
                    BrandEnrollmentLoadingScreen(
                        isComplete = enrollmentReady,
                        statusText = statusText,
                        bottomContent = {
                            Surface(
                                color = Color(0xFF12161C),
                                shape = RoundedCornerShape(16.dp),
                                border = BorderStroke(1.dp, Color(0xFF232C36)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .widthIn(max = 440.dp)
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
                                            tint = Color(0xFF00D2B8),
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = stringResource(R.string.provisioning_options_title),
                                            style = MaterialTheme.typography.titleSmall,
                                            color = Color.White
                                        )
                                    }
                                    Text(
                                        text = stringResource(R.string.provisioning_options_subtitle),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color(0xFFB0BEC5)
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

                                    Button(
                                        onClick = { enableAdbAndContinue() },
                                        enabled = !adbEnabled,
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = PgAccent,
                                            contentColor = PgOnAccent
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .minimumInteractiveComponentSize()
                                            .testTag("compliance_enable_adb_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Terminal,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.size(8.dp))
                                        Text(
                                            text = stringResource(if (adbEnabled) R.string.provisioning_adb_active else R.string.provisioning_enable_adb),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = { openWorkProfileSetup() },
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, PgAccent.copy(alpha = 0.75f)),
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            contentColor = Color.White
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .minimumInteractiveComponentSize()
                                            .testTag("compliance_work_profile_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.WorkOutline,
                                            contentDescription = null,
                                            tint = PgAccent,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.size(8.dp))
                                        Text(
                                            text = stringResource(R.string.provisioning_work_profile),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Button(
                                        onClick = { skipAdbAndContinue() },
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = Color(0xFF1F2A36),
                                            contentColor = Color.White
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .minimumInteractiveComponentSize()
                                            .testTag("compliance_skip_adb_button")
                                    ) {
                                        Text(
                                            text = stringResource(R.string.provisioning_skip_normal),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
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
                                    text = stringResource(R.string.provisioning_cancelled_title),
                                    style = MaterialTheme.typography.titleLarge,
                                    color = Color.White
                                )
                                Text(
                                    text = errorText.orEmpty(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = PgDanger,
                                    textAlign = TextAlign.Center
                                )
                                if (!isBusy) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Button(
                                        onClick = { cancelEnrollmentAndFinish() },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = PgDanger,
                                            contentColor = PgOnAccent
                                        ),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .minimumInteractiveComponentSize()
                                            .testTag("compliance_cancel_enrollment_button")
                                    ) {
                                        Text(stringResource(R.string.action_cancel_enrollment))
                                    }
                                    if (canRetry) {
                                        OutlinedButton(
                                            onClick = { enroll() },
                                            shape = RoundedCornerShape(14.dp),
                                            border = BorderStroke(1.dp, Color(0xFF34414F)),
                                            colors = ButtonDefaults.outlinedButtonColors(
                                                contentColor = Color.White
                                            ),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .minimumInteractiveComponentSize()
                                                .testTag("compliance_retry_enrollment_button")
                                        ) {
                                            Text(stringResource(R.string.action_retry_connection))
                                        }
                                    }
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
        val (ok, message) = PolicyManager(this).enableAdbDuringEnrollment()
        if (ok) {
            adbEnabled = true
            adbErrorMessage = null
            adbStatusMessage = message
            adbChoiceConfirmed = true
            if (enrollmentReady) {
                completeCompliance()
            } else if (errorText == null) {
                statusText = "ADB habilitado y verificado. Completando inscripción en MDM-EU…"
            }
        } else {
            adbEnabled = AdbConsoleRunner.verifyAdbStatus(this).isReadyForAdb
            adbErrorMessage = message
        }
    }

    private fun openWorkProfileSetup() {
        when (val result = WorkProfileHelper.tryLaunchWorkProfileSetup(this)) {
            is Outcome.Success -> {
                adbErrorMessage = null
                adbStatusMessage = result.value
            }
            is Outcome.Failure -> {
                adbErrorMessage = result.reason
            }
        }
    }

    private fun skipAdbAndContinue() {
        adbChoiceConfirmed = true
        if (!adbEnabled && adbStatusMessage == null) {
            adbStatusMessage = "Continuando con configuración normal."
        }
        if (enrollmentReady) {
            completeCompliance()
        } else if (errorText == null) {
            statusText = "Continuando configuración normal en MDM-EU…"
        }
    }

    private fun cancelEnrollmentAndFinish() {
        val appContext = applicationContext
        thread {
            EnrollmentManager(appContext).cancelFailedEnrollment()
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    setResult(RESULT_CANCELED)
                    finish()
                }
            }
        }
    }

    private fun completeCompliance() {
        val appContext = applicationContext
        val storage = SecureStorage(appContext)
        if (!storage.hasEnrollment()) {
            cancelEnrollmentAndFinish()
            return
        }
        AntiResetGuard.activateBasicRestrictionsOnly(appContext)
        thread {
            val policy = storage.policy()
            if (policy != null) {
                EnrollmentManager(appContext).applyEnrolledPolicyAndStartSync(
                    policy = policy,
                    launchKiosk = false,
                    applyAntiResetAndWatchdog = true,
                    scanPackagesAsync = false,
                    forceImmediateSync = false,
                )
            } else {
                AntiResetGuard.activateQrAntiResetLock(appContext)
                MdmPackageDnsMonitor.scanAllPackagesAndSessions(appContext)
                AntiBypassManager.enforce(appContext)
                DeviceSyncService.start(appContext, forceImmediate = false)
            }
        }
        if (!isFinishing && !isDestroyed) {
            setResult(RESULT_OK)
            finish()
        }
    }

    private fun enroll() {
        isBusy = true
        errorText = null
        canRetry = false
        enrollmentReady = false
        statusText = "Validando dispositivo y token con el servidor MDM-EU…"
        val extrasSnapshot = inMemoryExtras
        thread {
            try {
                if (extrasSnapshot != null && ProvisioningExtrasStore.load(applicationContext) == null) {
                    ProvisioningExtrasStore.save(applicationContext, extrasSnapshot)
                }
                val enrolledPolicy = try {
                    ProvisioningRunner.runIfNeeded(applicationContext, activateKiosk = false)
                } catch (firstError: Exception) {
                    if (EnrollmentManager.isFatalEnrollmentRejection(firstError)) {
                        throw firstError
                    }
                    // Retry once briefly in case post-QR Wi-Fi connection is still completing DHCP/DNS.
                    Thread.sleep(2000L)
                    if (extrasSnapshot != null && ProvisioningExtrasStore.load(applicationContext) == null) {
                        ProvisioningExtrasStore.save(applicationContext, extrasSnapshot)
                    }
                    ProvisioningRunner.runIfNeeded(applicationContext, activateKiosk = false)
                }
                val hasEnrollment = SecureStorage(applicationContext).hasEnrollment()
                if (!hasEnrollment) {
                    error("No se recibieron credenciales válidas del servidor.")
                }
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        isBusy = false
                        enrollmentReady = true
                        if (adbChoiceConfirmed) {
                            completeCompliance()
                        } else {
                            statusText = if (enrolledPolicy != null) {
                                "Dispositivo inscrito. Elige una opción o presiona Omitir (normal)."
                            } else {
                                "Listo para finalizar. Elige una opción o presiona Omitir (normal)."
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                EnrollmentManager(applicationContext).cancelFailedEnrollment()
                val fatal = EnrollmentManager.isFatalEnrollmentRejection(e)
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        setResult(RESULT_CANCELED)
                        isBusy = false
                        enrollmentReady = false
                        canRetry = !fatal && extrasSnapshot != null
                        val clean = MyMDMApi.cleanExceptionMessage(e, "Token inválido o dispositivo no registrado.")
                        errorText = "$clean\n\nEl enrollment fue cancelado y no se aplicó ninguna configuración en el equipo."
                    }
                }
            }
        }
    }
}
