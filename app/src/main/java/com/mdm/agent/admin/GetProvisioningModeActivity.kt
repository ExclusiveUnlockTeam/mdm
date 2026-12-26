package com.mdm.agent.admin

import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import com.mdm.agent.core.MdmLogger
import com.mdm.agent.ui.theme.MdmeuTheme
import com.mdm.agent.ui.theme.PgAccent
import com.mdm.agent.ui.theme.PgLine
import com.mdm.agent.ui.theme.PgOk
import com.mdm.agent.ui.theme.PgOnAccent

class GetProvisioningModeActivity : ComponentActivity() {
    private var enableAdbSelected by mutableStateOf(false)
    private var allowedModes: List<Int>? = null
    private var rawPersistableExtras: PersistableBundle? = null
    private var parsedExtras: ProvisioningExtras? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setFinishOnTouchOutside(false)

        rawPersistableExtras = ProvisioningExtrasStore.persistableFromIntent(intent)
        parsedExtras = ProvisioningExtrasStore.fromIntent(intent)?.also {
            ProvisioningExtrasStore.save(this, it)
            enableAdbSelected = it.enableAdb
        }

        allowedModes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            intent.getIntegerArrayListExtra(DevicePolicyManager.EXTRA_PROVISIONING_ALLOWED_PROVISIONING_MODES)
        } else {
            null
        }

        val preferWorkProfile = WorkProfileHelper.isWorkProfilePreferred(this)
        val showChooser = WorkProfileHelper.shouldShowModeChooser(allowedModes, preferWorkProfile)
        MdmLogger.i(
            "GetProvisioningModeActivity allowedModes=$allowedModes preferWorkProfile=$preferWorkProfile showChooser=$showChooser"
        )
        if (!showChooser) {
            val selectedMode = WorkProfileHelper.selectProvisioningMode(allowedModes, preferWorkProfile)
            if (preferWorkProfile && selectedMode == DevicePolicyManager.PROVISIONING_MODE_MANAGED_PROFILE) {
                WorkProfileHelper.setWorkProfilePreferred(this, false)
            }
            MdmLogger.i("GetProvisioningModeActivity auto-selected mode=$selectedMode")
            finishWithMode(selectedMode)
            return
        }

        setContent {
            MdmeuTheme {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                        .systemBarsPadding()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, PgLine.copy(alpha = 0.25f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 460.dp)
                            .verticalScroll(rememberScrollState())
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
                            Text(
                                text = stringResource(R.string.provisioning_mode_title),
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = stringResource(R.string.provisioning_mode_subtitle),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            OutlinedButton(
                                onClick = { enableAdbSelected = !enableAdbSelected },
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, if (enableAdbSelected) PgOk else PgLine.copy(alpha = 0.4f)),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = if (enableAdbSelected) PgOk else MaterialTheme.colorScheme.onSurface
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .testTag("mode_enable_adb_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Terminal,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.size(8.dp))
                                Text(
                                    text = stringResource(if (enableAdbSelected) R.string.provisioning_adb_active else R.string.provisioning_enable_adb),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Button(
                                onClick = {
                                    WorkProfileHelper.setWorkProfilePreferred(this@GetProvisioningModeActivity, false)
                                    finishWithMode(DevicePolicyManager.PROVISIONING_MODE_MANAGED_PROFILE)
                                },
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = PgAccent,
                                    contentColor = PgOnAccent
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .testTag("mode_work_profile_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.WorkOutline,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.size(8.dp))
                                Text(
                                    text = stringResource(R.string.provisioning_work_profile),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    WorkProfileHelper.setWorkProfilePreferred(this@GetProvisioningModeActivity, false)
                                    finishWithMode(DevicePolicyManager.PROVISIONING_MODE_FULLY_MANAGED_DEVICE)
                                },
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, PgLine.copy(alpha = 0.4f)),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.onSurface
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .testTag("mode_skip_normal_button")
                            ) {
                                Text(
                                    text = stringResource(R.string.provisioning_skip_normal_full),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun finishWithMode(selectedMode: Int) {
        val result = Intent()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            result.putExtra(DevicePolicyManager.EXTRA_PROVISIONING_MODE, selectedMode)
            result.putExtra(DevicePolicyManager.EXTRA_PROVISIONING_SKIP_EDUCATION_SCREENS, true)
            val updatedBundle = (rawPersistableExtras ?: PersistableBundle()).apply {
                putBoolean("com.mdm.agent.ENABLE_ADB", enableAdbSelected)
            }
            parsedExtras?.let {
                ProvisioningExtrasStore.save(this, it.copy(enableAdb = enableAdbSelected))
            }
            result.putExtra(DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE, updatedBundle)
        }
        setResult(RESULT_OK, result)
        finish()
    }
}
