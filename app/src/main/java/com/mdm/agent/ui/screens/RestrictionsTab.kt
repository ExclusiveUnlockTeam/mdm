package com.mdm.agent.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.mdm.agent.admin.AntiResetGuard
import com.mdm.agent.admin.AntiResetVerificationStatus
import com.mdm.agent.admin.LocalPolicyController
import com.mdm.agent.admin.ResetPackageThreat
import com.mdm.agent.admin.RestrictionState
import com.mdm.agent.ui.theme.JetBrainsMonoFamily
import com.mdm.agent.ui.theme.PgAccent
import com.mdm.agent.ui.theme.PgAccentSoft
import com.mdm.agent.ui.theme.PgDanger
import com.mdm.agent.ui.theme.PgDangerSoft
import com.mdm.agent.ui.theme.PgLine
import com.mdm.agent.ui.theme.PgOk
import com.mdm.agent.ui.theme.PgOkSoft
import com.mdm.agent.ui.theme.PgOnAccent
import com.mdm.agent.ui.theme.PgOnAccentMuted
import com.mdm.agent.ui.theme.PgSurface
import com.mdm.agent.ui.theme.PgWarn
import com.mdm.agent.ui.theme.PgWarnSoft
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun RestrictionsTab(
    controller: LocalPolicyController,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    val isDeviceOwner = remember(tick) { controller.isDeviceOwner() }
    var restrictions by remember { mutableStateOf<List<RestrictionState>>(emptyList()) }
    var allowExternalVpn by remember { mutableStateOf(controller.prefs.allowExternalVpn) }
    var blockSystemUpdates by remember { mutableStateOf(controller.prefs.blockSystemUpdates) }
    var blockAppUpdates by remember { mutableStateOf(!controller.prefs.allowAppUpdates) }
    var antiResetActive by remember { mutableStateOf(false) }
    var antiResetVerification by remember {
        mutableStateOf(
            com.mdm.agent.admin.AntiResetVerificationPolicy.build(
                isDeviceOwner = isDeviceOwner,
                lockPersisted = false,
                disallowFactoryReset = false,
                disallowSafeBoot = false,
                disallowAddUser = false,
                uninstallBlocked = false,
                forceStopBlocked = false,
                blockedPackagesCount = 0
            )
        )
    }
    var blockedThreats by remember { mutableStateOf<List<ResetPackageThreat>>(emptyList()) }
    var manualPackageInput by remember { mutableStateOf("") }
    var scanningThreats by remember { mutableStateOf(false) }
    var policyBusy by remember { mutableStateOf(false) }
    var feedbackMsg by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    LaunchedEffect(tick) {
        val loaded = withContext(Dispatchers.IO) {
            TupleRestrictions(
                restrictions = controller.loadRestrictions(),
                allowExternalVpn = controller.prefs.allowExternalVpn,
                blockSystemUpdates = controller.prefs.blockSystemUpdates,
                blockAppUpdates = !controller.prefs.allowAppUpdates,
                antiResetActive = AntiResetGuard.isAntiResetLockActive(context),
                antiResetVerification = AntiResetGuard.verifyStatus(context),
            )
        }
        restrictions = loaded.restrictions
        allowExternalVpn = loaded.allowExternalVpn
        blockSystemUpdates = loaded.blockSystemUpdates
        blockAppUpdates = loaded.blockAppUpdates
        antiResetActive = loaded.antiResetActive
        antiResetVerification = loaded.antiResetVerification
    }

    fun runPolicyAction(block: () -> Pair<Boolean, String>) {
        if (policyBusy) return
        policyBusy = true
        scope.launch {
            val res = withContext(Dispatchers.IO) { block() }
            policyBusy = false
            feedbackMsg = res
            tick++
            if (!res.first) Toast.makeText(context, res.second, Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(isDeviceOwner) {
        if (isDeviceOwner && AntiResetGuard.isAntiResetLockActive(context)) {
            blockedThreats = withContext(Dispatchers.IO) {
                AntiResetGuard.scanAndBlockResetPackages(context)
            }
        }
    }

    val enabledCount = restrictions.count { it.enabled }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = PgAccent),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
            ) {
                Column(
                    modifier = Modifier
                        .background(
                            Brush.linearGradient(
                                com.mdm.agent.ui.theme.EuHeroGradient
                            )
                        )
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Restricciones del Sistema",
                                style = MaterialTheme.typography.titleLarge,
                                color = PgOnAccent
                            )
                            Text(
                                text = "$enabledCount activas · ${if (isDeviceOwner) "Aplicadas vía Device Owner" else "Perfil local (Sin Admin)"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = PgOnAccentMuted
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.Security,
                            contentDescription = null,
                            tint = PgOnAccent,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Text(
                        text = if (isDeviceOwner) {
                            "Cada interruptor aplica directamente la restricción UserManager en Android."
                        } else {
                            "Configura y guarda tus políticas libremente sin permisos de Admin. Si el dispositivo pasa a Device Owner, se aplicarán al instante."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = PgOnAccentMuted
                    )
                    Button(
                        enabled = !policyBusy && !scanningThreats,
                        onClick = {
                            runPolicyAction { controller.applyAllSavedRestrictions() }
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp)
                            .testTag("sync_restrictions_button")
                    ) {
                        Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (policyBusy) "Aplicando…" else "Aplicar Perfil de Restricciones")
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = PgSurface),
                border = BorderStroke(1.dp, PgLine),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "VPN Externa y Actualizaciones",
                        style = MaterialTheme.typography.titleMedium
                    )
                    QuickPolicySwitchRow(
                        icon = Icons.Rounded.VpnKey,
                        title = "Permitir apps de VPN externas",
                        subtitle = if (allowExternalVpn) {
                            "WireGuard, OpenVPN, NordVPN, etc. permitidas (Android solo permite una VPN activa por perfil)."
                        } else {
                            "Configuración de VPN externas restringida (DISALLOW_CONFIG_VPN)."
                        },
                        checked = allowExternalVpn,
                        enabled = !policyBusy,
                        positiveColor = PgOk,
                        positiveContainer = PgOkSoft,
                        testTag = "allow_external_vpn_switch",
                        onCheckedChange = { allow ->
                            runPolicyAction { controller.setAllowExternalVpn(allow) }
                        }
                    )
                    QuickPolicySwitchRow(
                        icon = Icons.Rounded.SystemUpdateAlt,
                        title = "Bloquear actualizaciones del sistema (OTA)",
                        subtitle = if (blockSystemUpdates) {
                            if (isDeviceOwner) "Pospuestas vía SystemUpdatePolicy + actualizadores OTA pausados."
                            else "Guardado en perfil local (se aplicará con Device Owner)."
                        } else {
                            "Actualizaciones del sistema permitidas."
                        },
                        checked = blockSystemUpdates,
                        enabled = !policyBusy,
                        positiveColor = PgDanger,
                        positiveContainer = PgDangerSoft,
                        testTag = "block_system_updates_switch",
                        onCheckedChange = { block ->
                            runPolicyAction { controller.setBlockSystemUpdates(block) }
                        }
                    )
                    QuickPolicySwitchRow(
                        icon = Icons.Rounded.Block,
                        title = "Bloquear actualizaciones de apps",
                        subtitle = if (blockAppUpdates) {
                            "Bloquea instalaciones y actualizaciones de apps (DISALLOW_INSTALL_APPS)."
                        } else {
                            "Instalaciones y actualizaciones de apps permitidas."
                        },
                        checked = blockAppUpdates,
                        enabled = !policyBusy,
                        positiveColor = PgDanger,
                        positiveContainer = PgDangerSoft,
                        testTag = "block_app_updates_switch",
                        onCheckedChange = { block ->
                            runPolicyAction { controller.setBlockAppUpdates(block) }
                        }
                    )
                }
            }
        }

        if (isDeviceOwner) {
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = PgSurface),
                    border = BorderStroke(1.dp, if (antiResetActive) PgOk.copy(alpha = 0.45f) else PgLine),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 640.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                color = if (antiResetActive) PgOkSoft else PgWarnSoft,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.size(42.dp)
                            ) {
                                Icon(
                                    imageVector = if (antiResetActive) Icons.Rounded.CheckCircle else Icons.Rounded.Shield,
                                    contentDescription = null,
                                    tint = if (antiResetActive) PgOk else PgWarn,
                                    modifier = Modifier.padding(9.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Bloqueo Anti-Restablecimiento QR", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = if (antiResetVerification.isFullyProtected) {
                                        "Verificado (${antiResetVerification.protectedLayers}/${antiResetVerification.totalLayers}): Factory Reset, Safe Boot, desinstalación y paquetes de borrado bloqueados."
                                    } else if (antiResetActive) {
                                        "Activo (${antiResetVerification.protectedLayers}/${antiResetVerification.totalLayers} capas verificadas). Pulsa Reforzar para verificar todo."
                                    } else {
                                        "Actívalo para impedir cualquier restablecimiento y suspender paquetes que intenten borrar el equipo."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        AntiResetVerificationSummary(verification = antiResetVerification)

                        Button(
                            onClick = {
                                scanningThreats = true
                                scope.launch {
                                    val threats = withContext(Dispatchers.IO) {
                                        AntiResetGuard.activateQrAntiResetLock(context, resetOverrides = true)
                                    }
                                    blockedThreats = threats
                                    scanningThreats = false
                                    tick++
                                    feedbackMsg = true to "Anti-restablecimiento aplicado (${threats.size} paquetes de riesgo bloqueados)."
                                }
                            },
                            enabled = !scanningThreats,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("anti_reset_scan_button")
                        ) {
                            Icon(Icons.Rounded.Block, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (scanningThreats) "Analizando y bloqueando…" else "Reforzar bloqueo y escanear paquetes")
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = manualPackageInput,
                                onValueChange = { manualPackageInput = it },
                                label = { Text("Bloquear paquete manual") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("anti_reset_manual_pkg_input")
                            )
                            OutlinedButton(
                                onClick = {
                                    val pkg = manualPackageInput.trim()
                                    if (pkg.isNotEmpty() && pkg != context.packageName) {
                                        controller.prefs.setAntiResetExcludedPackage(pkg, false)
                                        controller.prefs.setAntiResetManualPackage(pkg, true)
                                        manualPackageInput = ""
                                        scope.launch {
                                            blockedThreats = withContext(Dispatchers.IO) {
                                                AntiResetGuard.activateQrAntiResetLock(context)
                                            }
                                            tick++
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("anti_reset_manual_add_button")
                            ) {
                                Text("Bloquear")
                            }
                        }

                        if (blockedThreats.isNotEmpty()) {
                            Text(
                                text = "Paquetes bloqueados (${blockedThreats.size}):",
                                style = MaterialTheme.typography.labelLarge
                            )
                            blockedThreats.forEach { threat ->
                                Surface(
                                    color = PgDangerSoft,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = threat.label,
                                                style = MaterialTheme.typography.labelLarge,
                                                color = PgDanger
                                            )
                                            Text(
                                                text = "${threat.packageName} · ${threat.reason.label}",
                                                fontFamily = JetBrainsMonoFamily,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        TextButton(
                                            onClick = {
                                                scope.launch {
                                                    withContext(Dispatchers.IO) {
                                                        AntiResetGuard.unblockPackage(context, threat.packageName)
                                                    }
                                                    tick++
                                                }
                                            }
                                        ) {
                                            Text("Permitir")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = PgSurface),
                    border = BorderStroke(1.dp, PgWarn.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 640.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            color = PgWarnSoft,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.size(42.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = PgWarn,
                                modifier = Modifier.padding(9.dp)
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Bloqueo Anti-Restablecimiento QR",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "Para bloquear a nivel de sistema el restablecimiento de fábrica, Safe Boot y actualizaciones OTA, Android requiere Device Owner (aprovisionamiento QR o ADB). Las opciones de abajo se guardan en el perfil local y se aplicarán automáticamente al activarlo.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        feedbackMsg?.let { (ok, msg) ->
            item {
                Surface(
                    color = if (ok) PgOkSoft else PgWarnSoft,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 640.dp)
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

        items(restrictions, key = { it.restriction.key }) { item ->
            RestrictionCard(
                item = item,
                isDeviceOwner = isDeviceOwner,
                enabled = !policyBusy,
                onToggle = { enabled ->
                    runPolicyAction { controller.setRestriction(item.restriction, enabled) }
                }
            )
        }
    }
}

private data class TupleRestrictions(
    val restrictions: List<RestrictionState>,
    val allowExternalVpn: Boolean,
    val blockSystemUpdates: Boolean,
    val blockAppUpdates: Boolean,
    val antiResetActive: Boolean,
    val antiResetVerification: AntiResetVerificationStatus,
)

@Composable
private fun AntiResetVerificationSummary(verification: AntiResetVerificationStatus) {
    val layers = listOf(
        "DISALLOW_FACTORY_RESET" to verification.disallowFactoryReset,
        "DISALLOW_SAFE_BOOT" to verification.disallowSafeBoot,
        "DISALLOW_ADD_USER" to verification.disallowAddUser,
        "Desinstalación MDM-EU bloqueada" to verification.uninstallBlocked,
        "Forzar detención bloqueada" to verification.forceStopBlocked,
    )
    Surface(
        color = if (verification.isFullyProtected) PgOkSoft else PgWarnSoft,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("anti_reset_verification_summary"),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "Verificación real en DevicePolicyManager (${verification.protectedLayers}/${verification.totalLayers})",
                style = MaterialTheme.typography.labelLarge,
                color = if (verification.isFullyProtected) PgOk else PgWarn,
            )
            layers.forEach { (label, active) ->
                Text(
                    text = "${if (active) "✓" else "•"} $label",
                    fontFamily = if (label.startsWith("DISALLOW_")) JetBrainsMonoFamily else MaterialTheme.typography.bodySmall.fontFamily,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (active) PgOk else PgWarn,
                )
            }
        }
    }
}

@Composable
private fun RestrictionCard(
    item: RestrictionState,
    isDeviceOwner: Boolean,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = PgSurface),
        border = BorderStroke(1.dp, if (item.enabled) PgAccent.copy(alpha = 0.4f) else PgLine),
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 640.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = if (item.enabled) PgAccentSoft else PgLine.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = if (item.enabled) PgAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(8.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(item.restriction.label, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = item.restriction.detail,
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = PgAccent
                    )
                    val badgeText = when {
                        item.enforcedBySystem -> "Bloqueado por sistema"
                        item.enabled && !isDeviceOwner -> "Guardado en perfil local"
                        else -> "Desactivado"
                    }
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (item.enforcedBySystem) PgOk else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Switch(
                checked = item.enabled,
                enabled = enabled,
                onCheckedChange = onToggle,
                modifier = Modifier.testTag("restriction_switch_${item.restriction.name}")
            )
        }
    }
}

@Composable
private fun QuickPolicySwitchRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    positiveColor: Color,
    positiveContainer: Color,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(
            color = if (checked) positiveContainer else PgLine.copy(alpha = 0.5f),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.size(36.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (checked) positiveColor else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(8.dp)
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}
