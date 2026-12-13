package com.mdm.agent.ui.screens

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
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
import com.mdm.agent.vpn.DnsConfigMode
import com.mdm.agent.vpn.GuardState
import com.mdm.agent.vpn.MdmVpnService
import com.mdm.agent.vpn.VpnMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun VpnDnsTab(
    controller: LocalPolicyController,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val guardSnapshot by GuardState.snapshot.collectAsStateWithLifecycle()

    val prefs = controller.prefs
    val repo = controller.blocklistRepository

    var dnsMode by remember { mutableStateOf(prefs.dnsConfigMode) }
    var manualDnsInput by remember { mutableStateOf(prefs.manualDnsServer) }
    var isApplyingDns by remember { mutableStateOf(false) }
    var dnsFeedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var showDomainsPreview by remember { mutableStateOf(false) }
    var trackersTick by remember { mutableIntStateOf(0) }

    val trackersDomains = remember(trackersTick) { repo.trackersDomains() }
    val hasCustomTrackers = remember(trackersTick) { repo.hasCustomTrackersFile() }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            repo.reload()
        }
        trackersTick++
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

    val importTrackersLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val imported = withContext(Dispatchers.IO) { repo.importTrackersTxt(uri) }
                trackersTick++
                if (imported > 0) {
                    dnsMode = DnsConfigMode.AUTO
                    MdmVpnService.rebuildIfActive(context)
                    dnsFeedback = true to "trackers.txt cargado ($imported dominios)."
                } else {
                    dnsFeedback = false to "El archivo no contiene dominios válidos."
                }
            }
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
                                            "Activa · DNS Automático + trackers.txt"
                                        } else {
                                            val target = prefs.manualDnsServer.ifBlank { "Manual" }
                                            "Activa · DNS Manual ($target)"
                                        }
                                    } else {
                                        "Apagada · Enciende para aplicar tu DNS"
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
                                        "Automático con lista trackers.txt"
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
                                            trackersTick++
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
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Lista de bloqueo: trackers.txt",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = if (hasCustomTrackers) {
                                                "Usando trackers.txt personalizado"
                                            } else {
                                                "Usando trackers.txt integrado"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = PgMuted
                                        )
                                    }

                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = PgOkSoft
                                    ) {
                                        Text(
                                            text = "${trackersDomains.size} dominios",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = PgOk,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                }

                                Text(
                                    text = "Resuelve con DNS automático (1.1.1.1 / 9.9.9.9) y bloquea los dominios de trackers.txt.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = PgMuted
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    importTrackersLauncher.launch(arrayOf("text/plain", "*/*"))
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("import_trackers_txt_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FileOpen,
                                    contentDescription = "Cargar trackers.txt",
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Cargar trackers.txt")
                            }

                            if (hasCustomTrackers) {
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            withContext(Dispatchers.IO) { repo.resetTrackersTxt() }
                                            trackersTick++
                                            MdmVpnService.rebuildIfActive(context)
                                            dnsFeedback = true to "trackers.txt restaurado al original."
                                        }
                                    },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("reset_trackers_txt_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = "Restaurar trackers.txt",
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Restaurar")
                                }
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
                                    trackersTick++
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

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(
                                onClick = { showDomainsPreview = !showDomainsPreview },
                                modifier = Modifier.testTag("toggle_trackers_preview_button")
                            ) {
                                Text(
                                    if (showDomainsPreview) {
                                        "Ocultar lista trackers.txt"
                                    } else {
                                        "Ver dominios en trackers.txt (${trackersDomains.size})"
                                    }
                                )
                            }
                        }

                        AnimatedVisibility(visible = showDomainsPreview) {
                            Surface(
                                color = PgKeyBg,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, PgLine),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    val previewLimit = 80
                                    trackersDomains.take(previewLimit).forEach { domain ->
                                        Text(
                                            text = domain,
                                            fontFamily = JetBrainsMonoFamily,
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                    if (trackersDomains.size > previewLimit) {
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = "... y ${trackersDomains.size - previewLimit} dominios más",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = PgMuted
                                        )
                                    }
                                }
                            }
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
                                    trackersTick++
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
