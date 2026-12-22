package com.mdm.agent.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CellTower
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SignalWifiOff
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mdm.agent.admin.ApkInspectionResult
import com.mdm.agent.admin.BlacklistAction
import com.mdm.agent.admin.ManagedAppRule
import com.mdm.agent.ui.components.AppIconImage
import com.mdm.agent.ui.theme.JetBrainsMonoFamily
import com.mdm.agent.ui.theme.PgAccent
import com.mdm.agent.ui.theme.PgAccentSoft
import com.mdm.agent.ui.theme.PgDanger
import com.mdm.agent.ui.theme.PgDangerSoft
import com.mdm.agent.ui.theme.PgLine
import com.mdm.agent.ui.theme.PgOk
import com.mdm.agent.ui.theme.PgOkSoft
import com.mdm.agent.ui.theme.PgSurface
import com.mdm.agent.ui.theme.PgWarn
import com.mdm.agent.ui.theme.PgWarnSoft

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AppNetworkRuleCard(
    app: ManagedAppRule,
    isDeviceOwner: Boolean,
    enabled: Boolean,
    onToggleWifi: (Boolean) -> Unit,
    onToggleMobile: (Boolean) -> Unit,
    onBlacklistActionChange: (BlacklistAction) -> Unit,
    onForceStop: () -> Unit,
    onClearCache: () -> Unit,
    onUninstall: () -> Unit = {},
    onQuickFullBlock: () -> Unit,
    onQuickRestore: () -> Unit
) {
    val borderColor = when {
        app.isThreatDetected && !app.isFullyBlocked -> PgDanger.copy(alpha = 0.65f)
        app.hasNetworkBlock || app.isBlocked || app.isManualBlacklist -> PgDanger.copy(alpha = 0.35f)
        else -> PgLine
    }
    val containerColor = if (app.isThreatDetected && !app.isFullyBlocked) {
        PgDangerSoft.copy(alpha = 0.35f)
    } else {
        PgSurface
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(1.dp, borderColor),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 640.dp)
            .testTag("app_rule_card_${app.packageName}")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIconImage(packageName = app.packageName, contentDescription = app.label, size = 44.dp)
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = app.label,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (app.versionName.isNotBlank()) {
                            Text(
                                text = "v${app.versionName}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                    Text(
                        text = app.packageName,
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (app.apkFileName.isNotBlank()) {
                        Text(
                            text = "APK: ${app.apkFileName}",
                            fontFamily = JetBrainsMonoFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (app.isThreatDetected) {
                    AppMetaBadge("MDM / Admin", PgDanger, PgDangerSoft)
                }
                if (app.hasDeviceAdmin) {
                    AppMetaBadge("Device Admin", PgWarn, PgWarnSoft)
                }
                if (app.isManualBlacklist) {
                    AppMetaBadge("Manual", PgDanger, PgDangerSoft)
                }
                if (app.isProtectedCore) {
                    AppMetaBadge("Núcleo", PgAccent, PgAccentSoft)
                }
                if (app.isSystemApp) {
                    AppMetaBadge("Sistema", MaterialTheme.colorScheme.onSurfaceVariant, MaterialTheme.colorScheme.surfaceVariant)
                }
                if (!app.hasLauncherIcon) {
                    AppMetaBadge("Servicio", PgAccent, PgAccentSoft)
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = app.blockWifi,
                    enabled = enabled,
                    onClick = { onToggleWifi(!app.blockWifi) },
                    leadingIcon = {
                        Icon(
                            imageVector = if (app.blockWifi) Icons.Rounded.SignalWifiOff else Icons.Rounded.Wifi,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = {
                        Text(
                            text = if (app.blockWifi) "Sin Wi-Fi" else "Wi-Fi OK",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = PgDangerSoft,
                        selectedLabelColor = PgDanger,
                        selectedLeadingIconColor = PgDanger
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                )
                FilterChip(
                    selected = app.blockMobile,
                    enabled = enabled,
                    onClick = { onToggleMobile(!app.blockMobile) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.CellTower,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = {
                        Text(
                            text = if (app.blockMobile) "Sin Datos" else "Datos OK",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = PgDangerSoft,
                        selectedLabelColor = PgDanger,
                        selectedLeadingIconColor = PgDanger
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                )
            }

            if (isDeviceOwner) {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    val options = listOf(
                        BlacklistAction.NONE to "Normal",
                        BlacklistAction.SUSPEND to "Suspender",
                        BlacklistAction.HIDE to "Ocultar"
                    )
                    options.forEachIndexed { idx, (action, title) ->
                        SegmentedButton(
                            enabled = enabled,
                            selected = app.blacklistAction == action,
                            onClick = { onBlacklistActionChange(action) },
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = options.size),
                            colors = SegmentedButtonDefaults.colors(
                                activeContainerColor = if (action == BlacklistAction.NONE) PgAccentSoft else PgDangerSoft,
                                activeContentColor = if (action == BlacklistAction.NONE) PgAccent else PgDanger
                            )
                        ) {
                            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    enabled = enabled,
                    onClick = onForceStop,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("force_stop_${app.packageName}")
                ) {
                    Icon(Icons.Rounded.StopCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Detener", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (isDeviceOwner) {
                    OutlinedButton(
                        enabled = enabled,
                        onClick = onClearCache,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("clear_cache_${app.packageName}")
                    ) {
                        Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Caché", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (app.hasNetworkBlock || app.isBlocked || app.isManualBlacklist) {
                    OutlinedButton(
                        enabled = enabled,
                        onClick = onQuickRestore,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Restaurar", maxLines = 1)
                    }
                }
                if (!app.isFullyBlocked) {
                    Button(
                        enabled = enabled,
                        onClick = onQuickFullBlock,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (app.isProtectedCore) PgWarn else PgDanger,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Rounded.Block, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (isDeviceOwner) "Bloqueo total" else "Bloquear red", maxLines = 1)
                    }
                }
            }

            if (!app.isSystemApp) {
                OutlinedButton(
                    enabled = enabled,
                    onClick = onUninstall,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, PgDanger.copy(alpha = 0.55f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = PgDanger),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("uninstall_${app.packageName}")
                ) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Desinstalar", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
internal fun AppMetaBadge(text: String, textColor: Color, backgroundColor: Color) {
    Surface(
        color = backgroundColor,
        shape = RoundedCornerShape(999.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = textColor,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
internal fun HeroKpiPill(label: String, value: Int, modifier: Modifier = Modifier) {
    Surface(
        color = Color.White.copy(alpha = 0.14f),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value.toString(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.84f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ApkInspectionDialog(
    result: ApkInspectionResult,
    isDeviceOwner: Boolean,
    busy: Boolean,
    onDismiss: () -> Unit,
    onBlockApk: (BlacklistAction) -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        icon = {
            Icon(
                imageVector = if (result.isThreatDetected) Icons.Rounded.WarningAmber else Icons.Rounded.Android,
                contentDescription = null,
                tint = if (result.isThreatDetected) PgDanger else PgAccent
            )
        },
        title = { Text(text = result.label, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = result.packageName,
                    fontFamily = JetBrainsMonoFamily,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (result.versionName.isNotBlank()) {
                        AppMetaBadge("v${result.versionName}", PgAccent, PgAccentSoft)
                    }
                    AppMetaBadge(
                        text = if (result.isInstalled) "Instalada" else "No instalada",
                        textColor = if (result.isInstalled) PgOk else PgAccent,
                        backgroundColor = if (result.isInstalled) PgOkSoft else PgAccentSoft
                    )
                    if (result.hasDeviceAdmin) {
                        AppMetaBadge("Device Admin", PgWarn, PgWarnSoft)
                    }
                    if (result.isThreatDetected) {
                        AppMetaBadge("MDM / IT Admin", PgDanger, PgDangerSoft)
                    }
                    if (result.isProtectedCore) {
                        AppMetaBadge("Núcleo", PgAccent, PgAccentSoft)
                    }
                }
                if (result.extractedDomains.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.AdminPanelSettings, contentDescription = null, tint = PgDanger, modifier = Modifier.size(16.dp))
                        Text(
                            text = "Dominios MDM detectados (${result.extractedDomains.size}):",
                            style = MaterialTheme.typography.labelMedium,
                            color = PgDanger
                        )
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = result.extractedDomains.take(12).joinToString("\n") +
                                if (result.extractedDomains.size > 12) "\n… (+${result.extractedDomains.size - 12} más)" else "",
                            fontFamily = JetBrainsMonoFamily,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.Shield, contentDescription = null, tint = PgOk, modifier = Modifier.size(16.dp))
                        Text(
                            text = "Sin dominios MDM conocidos en el APK. Puedes bloquear su paquete preventivamente.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !busy,
                onClick = { onBlockApk(if (isDeviceOwner) BlacklistAction.HIDE else BlacklistAction.NONE) },
                colors = ButtonDefaults.buttonColors(containerColor = PgDanger, contentColor = Color.White),
                modifier = Modifier.testTag("confirm_block_apk_button")
            ) {
                Text(if (result.extractedDomains.isNotEmpty()) "Bloquear APK y DNS" else "Bloquear APK")
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) {
                Text("Cerrar")
            }
        }
    )
}
