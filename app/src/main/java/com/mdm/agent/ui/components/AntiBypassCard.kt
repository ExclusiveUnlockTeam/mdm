package com.mdm.agent.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DataSaverOff
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.SettingsApplications
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mdm.agent.admin.AntiBypassStatus
import com.mdm.agent.ui.theme.PgAccent
import com.mdm.agent.ui.theme.PgAccentSoft
import com.mdm.agent.ui.theme.PgInk
import com.mdm.agent.ui.theme.PgLine
import com.mdm.agent.ui.theme.PgMuted
import com.mdm.agent.ui.theme.PgOk
import com.mdm.agent.ui.theme.PgOkSoft
import com.mdm.agent.ui.theme.PgSurface
import com.mdm.agent.ui.theme.PgWarn
import com.mdm.agent.ui.theme.PgWarnSoft

@Composable
fun AntiBypassCard(
    status: AntiBypassStatus,
    onToggleMaster: (Boolean) -> Unit,
    onToggleWatchdog: (Boolean) -> Unit,
    onToggleBlockForceStop: (Boolean) -> Unit,
    onApplyHardening: () -> Unit,
    onRequestBatteryUnrestricted: () -> Unit,
    onOpenAppDetails: () -> Unit,
    onOpenDataSaver: () -> Unit,
    onOpenOemPowerSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val assessment = status.assessment
    val hardened = assessment.isFullyHardened

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = PgSurface),
        border = BorderStroke(1.dp, if (hardened) PgOk.copy(alpha = 0.4f) else PgLine),
        modifier = modifier
            .fillMaxWidth()
            .testTag("anti_bypass_card"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    color = if (hardened) PgOkSoft else PgAccentSoft,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.size(42.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = "Configuración Anti-Bypass",
                            tint = if (hardened) PgOk else PgAccent,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Configuración Anti-Bypass",
                        style = MaterialTheme.typography.titleMedium,
                        color = PgInk,
                    )
                    Text(
                        text = "Evita que Android o el fabricante duerman MDM-EU sin drenar batería.",
                        style = MaterialTheme.typography.bodySmall,
                        color = PgMuted,
                    )
                }
                Surface(
                    color = if (hardened) PgOkSoft else PgWarnSoft,
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text(
                        text = "${assessment.protectedLayers}/${assessment.totalLayers} activas",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (hardened) PgOk else PgWarn,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }

            Surface(
                color = if (hardened) PgOkSoft else PgAccentSoft,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = assessment.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (hardened) PgOk else PgInk,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                )
            }

            AntiBypassToggleRow(
                title = "Modo Anti-Bypass (Anti-Dormido)",
                subtitle = "Mantiene activos sincronización, VPN y protecciones tras reiniciar o cerrar apps.",
                checked = status.antiBypassEnabled,
                enabled = true,
                testTag = "anti_bypass_master_switch",
                onCheckedChange = onToggleMaster,
            )

            AntiBypassToggleRow(
                title = "Watchdog Doze de bajo consumo",
                subtitle = "Reprograma tareas cada 30–60 min en ventana Doze (sin wake-lock permanente).",
                checked = status.watchdogEnabled,
                enabled = status.antiBypassEnabled,
                testTag = "anti_bypass_watchdog_switch",
                onCheckedChange = onToggleWatchdog,
            )

            AntiBypassToggleRow(
                title = "Bloquear Forzar Detención y Borrado",
                subtitle = if (status.isDeviceOwner) {
                    "Impide detener o limpiar datos de MDM-EU desde Ajustes."
                } else {
                    "Requiere Device Owner para bloquear Detener app desde Ajustes."
                },
                checked = status.blockForceStopEnabled,
                enabled = status.antiBypassEnabled && status.isDeviceOwner,
                testTag = "anti_bypass_forcestop_switch",
                onCheckedChange = onToggleBlockForceStop,
            )

            HorizontalDivider(color = PgLine)

            Text(
                text = "Capas de protección en segundo plano",
                style = MaterialTheme.typography.labelLarge,
                color = PgInk,
            )

            AntiBypassCheckRow(
                icon = Icons.Rounded.BatteryChargingFull,
                title = "Batería sin restricciones (Doze)",
                detail = if (status.batteryOptimizationIgnored) "Excluida de optimización de batería" else "Android puede suspender en reposo",
                ok = status.batteryOptimizationIgnored,
                actionLabel = if (!status.batteryOptimizationIgnored) "Permitir" else null,
                onAction = onRequestBatteryUnrestricted,
            )

            AntiBypassCheckRow(
                icon = Icons.Rounded.SettingsApplications,
                title = "Segundo plano permitido",
                detail = if (!status.backgroundRestricted) "Sin restricción en ficha de aplicación" else "Restringido por el usuario o sistema",
                ok = !status.backgroundRestricted,
                actionLabel = if (status.backgroundRestricted) "Abrir ficha" else null,
                onAction = onOpenAppDetails,
            )

            AntiBypassCheckRow(
                icon = Icons.Rounded.DataSaverOff,
                title = "Datos sin restricción (Data Saver)",
                detail = if (!status.dataSaverRestricted) "Sincronización permitida con pantalla apagada" else "Ahorro de datos bloquea red en fondo",
                ok = !status.dataSaverRestricted,
                actionLabel = if (status.dataSaverRestricted) "Autorizar" else null,
                onAction = onOpenDataSaver,
            )

            AntiBypassCheckRow(
                icon = Icons.Rounded.PowerSettingsNew,
                title = "Watchdog Anti-Dormido",
                detail = if (status.watchdogScheduled) "Activo en segundo plano (bajo consumo)" else "Pendiente de programar",
                ok = status.antiBypassEnabled && (!status.watchdogEnabled || status.watchdogScheduled),
                actionLabel = null,
                onAction = null,
            )

            if (status.isDeviceOwner) {
                AntiBypassCheckRow(
                    icon = Icons.Rounded.Shield,
                    title = "Protección Anti Force-Stop / Desinstalación",
                    detail = if (status.userControlDisabledActive) {
                        "Bloqueo activo en sistema"
                    } else {
                        "Pulsa Aplicar blindaje para activar"
                    },
                    ok = status.userControlDisabledActive,
                    actionLabel = null,
                    onAction = null,
                )
            }

            Surface(
                color = PgAccentSoft,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Guía del fabricante · ${status.brandFamily.displayName}",
                        style = MaterialTheme.typography.labelLarge,
                        color = PgInk,
                    )
                    Text(
                        text = status.oemInstruction,
                        style = MaterialTheme.typography.bodySmall,
                        color = PgInk,
                    )
                    OutlinedButton(
                        onClick = onOpenOemPowerSettings,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("anti_bypass_oem_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Ajustes de batería / inicio automático")
                    }
                }
            }

            Button(
                onClick = onApplyHardening,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("anti_bypass_apply_button"),
            ) {
                Text("Aplicar blindaje Anti-Bypass")
            }
        }
    }
}

@Composable
private fun AntiBypassToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) PgInk else PgMuted,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = PgMuted,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            modifier = Modifier.testTag(testTag),
        )
    }
}

@Composable
private fun AntiBypassCheckRow(
    icon: ImageVector,
    title: String,
    detail: String,
    ok: Boolean,
    actionLabel: String?,
    onAction: (() -> Unit)?,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Surface(
            color = if (ok) PgOkSoft else PgWarnSoft,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.size(32.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (ok) Icons.Rounded.CheckCircle else icon,
                    contentDescription = null,
                    tint = if (ok) PgOk else PgWarn,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = PgInk,
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = PgMuted,
            )
        }
        if (actionLabel != null && onAction != null) {
            TextButton(
                onClick = onAction,
                modifier = Modifier.minimumInteractiveComponentSize(),
            ) {
                Text(actionLabel)
            }
        } else {
            Icon(
                imageVector = if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                contentDescription = if (ok) "Activo" else "Pendiente",
                tint = if (ok) PgOk else PgWarn,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
