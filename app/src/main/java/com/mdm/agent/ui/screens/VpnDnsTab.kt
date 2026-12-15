package com.mdm.agent.ui.screens

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mdm.agent.admin.LocalPolicyController
import com.mdm.agent.ui.theme.JetBrainsMonoFamily
import com.mdm.agent.ui.theme.PgAccent
import com.mdm.agent.ui.theme.PgAccentSoft
import com.mdm.agent.ui.theme.PgDanger
import com.mdm.agent.ui.theme.PgDangerSoft
import com.mdm.agent.ui.theme.PgInk
import com.mdm.agent.ui.theme.PgKeyBg
import com.mdm.agent.ui.theme.PgLine
import com.mdm.agent.ui.theme.PgMuted
import com.mdm.agent.ui.theme.PgOk
import com.mdm.agent.ui.theme.PgOkSoft
import com.mdm.agent.ui.theme.PgOnAccent
import com.mdm.agent.ui.theme.PgOnAccentMuted
import com.mdm.agent.ui.theme.PgOnAccentTile
import com.mdm.agent.ui.theme.PgSurface
import com.mdm.agent.ui.theme.PgWarn
import com.mdm.agent.ui.theme.PgWarnSoft
import com.mdm.agent.vpn.DnsConfigMode
import com.mdm.agent.vpn.GuardState
import com.mdm.agent.vpn.MdmDnsEventSource
import com.mdm.agent.vpn.MdmDnsLogEntry
import com.mdm.agent.vpn.MdmDnsLogStore
import com.mdm.agent.vpn.MdmPackageDnsMonitor
import com.mdm.agent.vpn.MdmVpnService
import com.mdm.agent.vpn.VpnMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun VpnDnsTab(
    controller: LocalPolicyController,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val guardSnapshot by GuardState.snapshot.collectAsStateWithLifecycle()
    val mdmLogs by MdmDnsLogStore.entries.collectAsStateWithLifecycle()

    val prefs = controller.prefs
    val repo = controller.blocklistRepository

    var dnsMode by remember { mutableStateOf(prefs.dnsConfigMode) }
    var manualDnsInput by remember { mutableStateOf(prefs.manualDnsServer) }
    var isApplyingDns by remember { mutableStateOf(false) }
    var isScanningMdm by remember { mutableStateOf(false) }
    var dnsFeedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var mdmTick by remember { mutableIntStateOf(0) }

    val autoBlockedDomains = remember(mdmTick, mdmLogs) { repo.autoMdmDomains() }

    LaunchedEffect(Unit) {
        isScanningMdm = true
        withContext(Dispatchers.IO) {
            MdmDnsLogStore.loadIfNeeded(context)
            repo.reload()
            MdmPackageDnsMonitor.scanAllPackagesAndSessions(context)
        }
        isScanningMdm = false
        mdmTick++
    }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            MdmVpnService.startOrRebuild(context)
        } else {
            Toast.makeText(context, "Permiso VPN cancelado por el usuario", Toast.LENGTH_SHORT).show()
        }
    }

    fun startLocalVpn() {
        prefs.vpnMode = VpnMode.DNS_GUARD
        val prepareIntent = controller.prepareVpnIntent()
        if (prepareIntent != null) {
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            MdmVpnService.startOrRebuild(context)
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            val vpnActive = guardSnapshot.active
            val heroBrush = if (vpnActive) {
                Brush.linearGradient(listOf(PgAccent, PgAccent.copy(alpha = 0.85f)))
            } else {
                Brush.linearGradient(listOf(PgInk, PgMuted))
            }

            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = Color.Transparent),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
            ) {
                Column(
                    modifier = Modifier
                        .background(heroBrush)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = "Estado VPN",
                                tint = PgOnAccent,
                                modifier = Modifier.size(28.dp)
                            )
                            Column {
                                Text(
                                    text = "VPN",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = PgOnAccent,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (vpnActive) {
                                        if (dnsMode == DnsConfigMode.AUTO) {
                                            "Activa · DNS Automático + Auto-Bloqueo MDM/IT"
                                        } else {
                                            val target = prefs.manualDnsServer.ifBlank { "Manual" }
                                            "Activa · DNS Manual ($target) + Bloqueo MDM/IT"
                                        }
                                    } else {
                                        "Apagada · Enciende para aplicar DNS y bloquear DNS MDM/IT"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = PgOnAccentMuted
                                )
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (vpnActive) PgOkSoft else PgDangerSoft
                        ) {
                            Text(
                                text = if (vpnActive) "Encendida" else "Apagada",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (vpnActive) PgOk else PgDanger,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }

                    if (vpnActive) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            VpnMetricTile(
                                label = "Consultas DNS",
                                value = guardSnapshot.queries.toString(),
                                modifier = Modifier.weight(1f)
                            )
                            VpnMetricTile(
                                label = "Bloqueados",
                                value = guardSnapshot.blocked.toString(),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    Button(
                        onClick = {
                            if (vpnActive) {
                                MdmVpnService.stop(context)
                            } else {
                                startLocalVpn()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (vpnActive) PgDanger else PgSurface,
                            contentColor = if (vpnActive) PgOnAccent else PgAccent
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .testTag("toggle_local_vpn_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PowerSettingsNew,
                            contentDescription = if (vpnActive) "Apagar VPN" else "Encender VPN",
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (vpnActive) "Apagar VPN" else "Encender VPN",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    if (!guardSnapshot.lastError.isNullOrBlank()) {
                        Surface(
                            color = PgDangerSoft,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = guardSnapshot.lastError.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = PgDanger,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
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
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Dns,
                                contentDescription = "Configuración DNS",
                                tint = PgAccent
                            )
                            Column {
                                Text(
                                    text = "DNS",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = if (dnsMode == DnsConfigMode.AUTO) {
                                        "Automático con bloqueo MDM / IT Admin"
                                    } else {
                                        "Servidor DNS propio"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = PgMuted
                                )
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = PgAccentSoft
                        ) {
                            Text(
                                text = if (dnsMode == DnsConfigMode.AUTO) "Automático" else "Manual",
                                style = MaterialTheme.typography.labelMedium,
                                color = PgAccent,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }

                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        DnsConfigMode.entries.forEachIndexed { index, mode ->
                            SegmentedButton(
                                selected = dnsMode == mode,
                                onClick = {
                                    dnsMode = mode
                                    dnsFeedback = null
                                    if (mode == DnsConfigMode.AUTO) {
                                        scope.launch {
                                            isApplyingDns = true
                                            val result = withContext(Dispatchers.IO) {
                                                controller.applyAutoDns()
                                            }
                                            isApplyingDns = false
                                            dnsFeedback = result
                                            mdmTick++
                                        }
                                    }
                                },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = DnsConfigMode.entries.size
                                ),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag(
                                        if (mode == DnsConfigMode.AUTO) "dns_mode_auto" else "dns_mode_manual"
                                    )
                            ) {
                                Text(mode.label)
                            }
                        }
                    }

                    if (dnsMode == DnsConfigMode.AUTO) {
                        Surface(
                            color = PgKeyBg,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Resolución DNS 1.1.1.1 / 9.9.9.9",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Mantiene la resolución automática y bloquea al instante cualquier dominio o paquete MDM / IT Admin detectado.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = PgMuted
                                )
                            }
                        }

                        Button(
                            enabled = !isApplyingDns,
                            onClick = {
                                scope.launch {
                                    isApplyingDns = true
                                    val result = withContext(Dispatchers.IO) {
                                        controller.applyAutoDns()
                                    }
                                    isApplyingDns = false
                                    dnsFeedback = result
                                    mdmTick++
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("apply_auto_dns_button")
                        ) {
                            if (isApplyingDns) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    color = PgOnAccent,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text("Aplicar DNS Automático")
                        }
                    } else {
                        Text(
                            text = "Ingresa la dirección IPv4 (ej. 1.1.1.1 o 94.140.14.14) o hostname DNS (ej. dns.quad9.net) que deseas usar.",
                            style = MaterialTheme.typography.bodySmall,
                            color = PgMuted
                        )

                        OutlinedTextField(
                            value = manualDnsInput,
                            onValueChange = { manualDnsInput = it },
                            label = { Text("Servidor DNS propio") },
                            placeholder = { Text("Ej. 94.140.14.14 o dns.quad9.net") },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFamily),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("manual_dns_input")
                        )

                        Button(
                            enabled = !isApplyingDns,
                            onClick = {
                                scope.launch {
                                    isApplyingDns = true
                                    val result = withContext(Dispatchers.IO) {
                                        controller.applyManualDns(manualDnsInput)
                                    }
                                    isApplyingDns = false
                                    dnsFeedback = result
                                    mdmTick++
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("apply_manual_dns_button")
                        ) {
                            if (isApplyingDns) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    color = PgOnAccent,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text("Guardar y aplicar DNS")
                        }
                    }

                    dnsFeedback?.let { (ok, msg) ->
                        Surface(
                            color = if (ok) PgOkSoft else PgDangerSoft,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = if (ok) "Éxito" else "Error",
                                    tint = if (ok) PgOk else PgDanger,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = msg,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (ok) PgOk else PgDanger
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            MdmDnsLogHeaderCard(
                autoBlockedDomainsCount = autoBlockedDomains.size,
                entriesCount = mdmLogs.size,
                isScanning = isScanningMdm,
                onScanNow = {
                    scope.launch {
                        isScanningMdm = true
                        val found = withContext(Dispatchers.IO) {
                            MdmPackageDnsMonitor.scanAllPackagesAndSessions(context)
                        }
                        isScanningMdm = false
                        mdmTick++
                        dnsFeedback = true to if (found.isEmpty()) {
                            "Escaneo completado: sin paquetes MDM o IT Admin nuevos."
                        } else {
                            val domCount = found.sumOf { it.domains.size }
                            "Detectados ${found.size} paquetes MDM/IT Admin ($domCount dominios bloqueados automáticamente)."
                        }
                    }
                },
                onClearLog = {
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            MdmDnsLogStore.clear(context)
                        }
                        mdmTick++
                    }
                }
            )
        }

        if (mdmLogs.isEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = PgSurface),
                    border = BorderStroke(1.dp, PgLine),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 640.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            color = PgOkSoft,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.size(44.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Security,
                                contentDescription = "Protección DNS MDM activa",
                                tint = PgOk,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                        Text(
                            text = "Sin intentos MDM / IT Admin registrados",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Cualquier paquete de MDM, IT Admin o Device Admin que intente instalarse o consultar DNS será registrado aquí y bloqueado automáticamente.",
                            style = MaterialTheme.typography.bodySmall,
                            color = PgMuted
                        )
                    }
                }
            }
        } else {
            items(mdmLogs, key = { it.id }) { entry ->
                MdmDnsLogEntryCard(
                    entry = entry,
                    onAllow = {
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                MdmPackageDnsMonitor.allowEntry(context, entry)
                            }
                            mdmTick++
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun MdmDnsLogHeaderCard(
    autoBlockedDomainsCount: Int,
    entriesCount: Int,
    isScanning: Boolean,
    onScanNow: () -> Unit,
    onClearLog: () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = PgSurface),
        border = BorderStroke(1.dp, PgLine),
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 640.dp)
            .testTag("mdm_dns_log_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        color = PgDangerSoft,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Block,
                            contentDescription = "Auto-bloqueo MDM / IT Admin",
                            tint = PgDanger,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "Log DNS · MDM / IT Admin",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Auto-bloqueo de paquetes e intentos de instalación",
                            style = MaterialTheme.typography.bodySmall,
                            color = PgMuted
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (autoBlockedDomainsCount > 0) PgDangerSoft else PgOkSoft
                ) {
                    Text(
                        text = "$autoBlockedDomainsCount DNS bloqueados",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (autoBlockedDomainsCount > 0) PgDanger else PgOk,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    enabled = !isScanning,
                    onClick = onScanNow,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("scan_mdm_dns_button")
                ) {
                    if (isScanning) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Escanear paquetes MDM / IT Admin",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isScanning) "Escaneando…" else "Escanear paquetes")
                }

                if (entriesCount > 0) {
                    TextButton(
                        onClick = onClearLog,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("clear_mdm_dns_log_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Limpiar log",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Limpiar")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MdmDnsLogEntryCard(
    entry: MdmDnsLogEntry,
    onAllow: () -> Unit,
) {
    val timeText = remember(entry.timestampMs) {
        SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault()).format(Date(entry.timestampMs))
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = PgSurface),
        border = BorderStroke(1.dp, PgDanger.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 640.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.appLabel,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = PgInk
                    )
                    if (!entry.packageName.isNullOrBlank()) {
                        Text(
                            text = entry.packageName,
                            fontFamily = JetBrainsMonoFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = PgMuted
                        )
                    }
                }
                Text(
                    text = timeText,
                    fontFamily = JetBrainsMonoFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = PgMuted
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val sourceColor = when (entry.source) {
                    MdmDnsEventSource.INSTALL_ATTEMPT -> PgWarnSoft to PgWarn
                    MdmDnsEventSource.PACKAGE_SCAN -> PgAccentSoft to PgAccent
                    MdmDnsEventSource.LIVE_DNS -> PgDangerSoft to PgDanger
                }
                Surface(color = sourceColor.first, shape = RoundedCornerShape(999.dp)) {
                    Text(
                        text = entry.source.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = sourceColor.second,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }

                if (entry.dnsBlocked) {
                    Surface(color = PgDangerSoft, shape = RoundedCornerShape(999.dp)) {
                        Text(
                            text = "DNS BLOQUEADO AUTO",
                            style = MaterialTheme.typography.labelSmall,
                            color = PgDanger,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                if (entry.packageBlocked) {
                    Surface(color = PgDangerSoft, shape = RoundedCornerShape(999.dp)) {
                        Text(
                            text = "PAQUETE BLOQUEADO",
                            style = MaterialTheme.typography.labelSmall,
                            color = PgDanger,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            Surface(
                color = PgKeyBg,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, PgLine),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (entry.domains.isEmpty()) {
                        Text(
                            text = "Sin dominios externos expuestos todavía (monitoreo DNS activo).",
                            style = MaterialTheme.typography.bodySmall,
                            color = PgMuted
                        )
                    } else {
                        val previewLimit = 12
                        entry.domains.take(previewLimit).forEach { domain ->
                            Text(
                                text = "✕ $domain",
                                fontFamily = JetBrainsMonoFamily,
                                style = MaterialTheme.typography.bodySmall,
                                color = PgDanger
                            )
                        }
                        if (entry.domains.size > previewLimit) {
                            Text(
                                text = "+${entry.domains.size - previewLimit} dominios más bloqueados",
                                style = MaterialTheme.typography.labelSmall,
                                color = PgMuted
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = onAllow,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Text("Permitir")
                }
            }
        }
    }
}

@Composable
private fun VpnMetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        color = PgOnAccentTile,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = PgOnAccentMuted
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                color = PgOnAccent,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
