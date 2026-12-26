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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import com.mdm.agent.kiosk.KioskActivity
import com.mdm.agent.storage.SecureStorage
import com.mdm.agent.ui.components.BrandEnrollmentLoadingScreen
import com.mdm.agent.ui.theme.MdmeuTheme
import com.mdm.agent.ui.theme.PgAccent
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
    private var workProfileOk by mutableStateOf<Boolean?>(null)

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
                        statusText = stringResource(
                            if (enrollmentComplete) R.string.provisioning_completed else R.string.provisioning_validating_server
                        ),
                        onReachedHundred = { openKioskAndFinish() },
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
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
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
                                            text = stringResource(R.string.provisioning_options_title),
                                            style = MaterialTheme.typography.titleSmall,
                                            color = Color.White
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            val (ok, msg) = PolicyManager(this@ProvisioningActivity).enableAdbDuringEnrollment()
                                            adbEnabled = ok || AdbConsoleRunner.verifyAdbStatus(this@ProvisioningActivity).isReadyForAdb
                                            workProfileOk = null
                                            adbMessage = msg
                                        },
                                        enabled = !adbEnabled && !enrollmentComplete,
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, Color(0xFF2D3A48)),
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            contentColor = Color.White,
                                            disabledContentColor = Color(0xFF00E676)
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .minimumInteractiveComponentSize()
                                            .testTag("provisioning_enable_adb_button")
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
                                        onClick = {
                                            when (val result = WorkProfileHelper.tryLaunchWorkProfileSetup(this@ProvisioningActivity)) {
                                                is Outcome.Success -> {
                                                    workProfileOk = true
                                                    adbMessage = result.value
                                                }
                                                is Outcome.Failure -> {
                                                    workProfileOk = false
                                                    adbMessage = result.reason
                                                }
                                            }
                                        },
                                        enabled = !enrollmentComplete,
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, PgAccent.copy(alpha = 0.75f)),
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            contentColor = Color.White
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .minimumInteractiveComponentSize()
                                            .testTag("provisioning_work_profile_button")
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
                                        onClick = { if (enrollmentComplete) openKioskAndFinish() },
                                        enabled = enrollmentComplete,
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = Color(0xFF1F2A36),
                                            contentColor = Color.White
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .minimumInteractiveComponentSize()
                                            .testTag("provisioning_continue_button")
                                    ) {
                                        Text(
                                            text = stringResource(if (enrollmentComplete) R.string.provisioning_skip_normal else R.string.provisioning_completing),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (adbMessage != null) {
                                        val msgOk = workProfileOk ?: adbEnabled
                                        Text(
                                            text = adbMessage!!,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (msgOk) PgOk else PgDanger,
                                            textAlign = TextAlign.Center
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
                                    Text(stringResource(R.string.action_cancel_enrollment))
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

    private fun openKioskAndFinish() {
        if (!isFinishing && !isDestroyed) {
            setResult(RESULT_OK)
            startActivity(
                Intent(this, KioskActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            )
            finish()
        }
    }
}
