package com.mdm.agent.ui.screens

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mdm.agent.admin.LocalPolicyController
import com.mdm.agent.ui.theme.EuHeroGradient
import com.mdm.agent.ui.theme.JetBrainsMonoFamily
import com.mdm.agent.ui.theme.LocalBrandStyle
import com.mdm.agent.ui.theme.PgBg
import com.mdm.agent.ui.theme.PgDanger
import com.mdm.agent.ui.theme.PgLine
import com.mdm.agent.ui.theme.PgMuted
import com.mdm.agent.ui.theme.PgOk
import com.mdm.agent.ui.theme.PgOkSoft
import com.mdm.agent.ui.theme.PgOnAccent
import com.mdm.agent.ui.theme.PgOnAccentMuted
import com.mdm.agent.ui.theme.PgSurface
import com.mdm.agent.vpn.CustomRules
import com.mdm.agent.vpn.DnsConfigMode
import com.mdm.agent.vpn.DnsListUpdater
import com.mdm.agent.vpn.GuardState
import com.mdm.agent.vpn.MdmDnsLogStore
import com.mdm.agent.vpn.MdmVpnService
import com.mdm.agent.vpn.VpnMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun DnsSectionTab(
    controller: LocalPolicyController,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val brandStyle = LocalBrandStyle.current
    val prefs = controller.prefs
    val repo = controller.blocklistRepository
    val guardSnapshot by GuardState.snapshot.collectAsStateWithLifecycle()

    var draftVpnMode by remember { mutableStateOf(prefs.vpnMode) }
    var draftMode by remember { mutableStateOf(prefs.dnsConfigMode) }
    var draftTransport by remember { mutableStateOf(prefs.dnsTransportMode) }
    var draftProvider by remember { mutableStateOf(prefs.dnsProvider) }
    var draftManual by remember { mutableStateOf(prefs.manualDnsServer) }
    var draftCustomRules by remember { mutableStateOf("") }
    val draftListEnabled = remember {
        mutableStateMapOf<String, Boolean>().apply {
            DnsListUpdater.CATALOG.forEach { spec ->
                put(spec.key, prefs.isDnsListEnabled(spec.key, spec.defaultEnabled))
            }
        }
    }
    val listSizesKb = remember { mutableStateMapOf<String, Long>() }
    val loadedCounts = remember { mutableStateMapOf<String, Int>() }
    var downloadingKey by remember { mutableStateOf<String?>(null) }
    var listStatusMsg by remember { mutableStateOf<String?>(null) }
    var listStatusIsError by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var isApplying by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) {
            MdmDnsLogStore.loadIfNeeded(context)
            repo.reload()
            val rulesText = repo.readCustomRulesText()
            val sizes = DnsListUpdater.CATALOG.associate { it.key to DnsListUpdater.downloadedSizeKb(context, it.key) }
            val counts = repo.hashedListCounts()
            Triple(rulesText, sizes, counts)
        }
        draftCustomRules = loaded.first
        listSizesKb.clear()
        listSizesKb.putAll(loaded.second)
        loadedCounts.clear()
        loadedCounts.putAll(loaded.third)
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
        val prepareIntent = controller.prepareVpnIntent()
        if (prepareIntent != null) {
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            MdmVpnService.startOrRebuild(context)
        }
    }

    val draftRuleCount = remember(draftCustomRules) {
        CustomRules.parseText(draftCustomRules).size()
    }
    val vpnActive = guardSnapshot.active
    val activeSummary = if (prefs.dnsConfigMode == DnsConfigMode.AUTO) {
        "${prefs.dnsTransportMode.label} · ${prefs.dnsProvider.label}"
    } else {
        "Manual · ${prefs.manualDnsServer.ifBlank { "sin definir" }}"
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(PgBg)
            .testTag("dns_section_tab"),
        contentPadding = PaddingValues(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Hero card with live status and VPN toggle
        item {
            Card(
                shape = RoundedCornerShape(brandStyle.cardCorner),
                colors = CardDefaults.cardColors(containerColor = Color.Transparent),
                border = BorderStroke(1.dp, PgLine),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Brush.horizontalGradient(EuHeroGradient))
                        .padding(16.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (vpnActive) PgOkSoft else Color.White.copy(alpha = 0.12f),
                                modifier = Modifier.size(42.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (vpnActive) Icons.Rounded.Shield else Icons.Rounded.Dns,
                                        contentDescription = "Protección DNS",
                                        tint = if (vpnActive) PgOk else PgOnAccent,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Sección DNS",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = PgOnAccent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (vpnActive) "VPN Activa · $activeSummary" else "VPN Apagada · $activeSummary",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (vpnActive) PgOk else PgOnAccentMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Switch(
                                checked = vpnActive,
                                onCheckedChange = { enable ->
                                    if (enable) startLocalVpn() else MdmVpnService.stop(context)
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = PgOnAccent,
                                    checkedTrackColor = PgOk
                                ),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("dns_tab_vpn_switch")
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            DnsMetricPill(
                                label = "Consultas",
                                value = guardSnapshot.queries.toString(),
                                modifier = Modifier.weight(1f)
                            )
                            DnsMetricPill(
                                label = "Bloqueadas",
                                value = guardSnapshot.blocked.toString(),
                                modifier = Modifier.weight(1f)
                            )
                            DnsMetricPill(
                                label = "Bloq. equipo",
                                value = guardSnapshot.deviceBlockedDomainsCount.toString(),
                                modifier = Modifier.weight(1f)
                            )
                        }

                        if (!guardSnapshot.lastError.isNullOrBlank()) {
                            Text(
                                text = guardSnapshot.lastError.orEmpty(),
                                style = MaterialTheme.typography.labelSmall,
                                color = PgDanger
                            )
                        }
                    }
                }
            }
        }

        // Custom rules card (default primary configuration)
        item {
            Card(
                shape = RoundedCornerShape(brandStyle.cardCorner),
                colors = CardDefaults.cardColors(containerColor = PgSurface),
                border = BorderStroke(1.dp, PgLine),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
            ) {
                Box(modifier = Modifier.padding(16.dp)) {
                    DnsCustomRulesSection(
                        rulesText = draftCustomRules,
                        activeRuleCount = draftRuleCount,
                        onRulesTextChange = { draftCustomRules = it }
                    )
                }
            }
        }

        // VPN & DNS mode + upstream transport/provider
        item {
            Card(
                shape = RoundedCornerShape(brandStyle.cardCorner),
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
                        text = "Modo VPN interna",
                        style = MaterialTheme.typography.labelMedium,
                        color = PgMuted
                    )
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        VpnMode.entries.forEachIndexed { index, mode ->
                            SegmentedButton(
                                selected = draftVpnMode == mode,
                                onClick = { draftVpnMode = mode },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = VpnMode.entries.size
                                ),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag(if (mode == VpnMode.DNS_GUARD) "dns_tab_mode_guard" else "dns_tab_mode_firewall")
                            ) {
                                Text(
                                    text = if (mode == VpnMode.DNS_GUARD) "DNS Guard" else "Firewall Apps",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    Text(
                        text = "Android solo permite una VPN activa por perfil.",
                        style = MaterialTheme.typography.bodySmall,
                        color = PgMuted
                    )

                    Text(
                        text = "Configuración DNS",
                        style = MaterialTheme.typography.labelMedium,
                        color = PgMuted
                    )
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        DnsConfigMode.entries.forEachIndexed { index, mode ->
                            SegmentedButton(
                                selected = draftMode == mode,
                                onClick = {
                                    draftMode = mode
                                    errorMsg = null
                                },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = DnsConfigMode.entries.size
                                ),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag(if (mode == DnsConfigMode.AUTO) "dns_tab_auto" else "dns_tab_manual")
                            ) {
                                Text(mode.label)
                            }
                        }
                    }

                    if (draftMode == DnsConfigMode.AUTO) {
                        DnsTransportAndProviderSection(
                            selectedTransport = draftTransport,
                            selectedProvider = draftProvider,
                            onTransportChange = { draftTransport = it },
                            onProviderChange = { draftProvider = it }
                        )
                    } else {
                        OutlinedTextField(
                            value = draftManual,
                            onValueChange = {
                                draftManual = it
                                errorMsg = null
                            },
                            label = { Text("Servidor DNS propio") },
                            placeholder = { Text("Ej. 94.140.14.14 o dns.quad9.net") },
                            singleLine = true,
                            isError = errorMsg != null,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFamily),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("dns_tab_manual_input")
                        )
                    }

                    if (!errorMsg.isNullOrBlank()) {
                        Text(
                            text = errorMsg.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = PgDanger
                        )
                    }
                }
            }
        }

        // Blocklists card
        item {
            Card(
                shape = RoundedCornerShape(brandStyle.cardCorner),
                colors = CardDefaults.cardColors(containerColor = PgSurface),
                border = BorderStroke(1.dp, PgLine),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
            ) {
                Box(modifier = Modifier.padding(16.dp)) {
                    DnsBlocklistsSection(
                        catalog = DnsListUpdater.CATALOG,
                        enabledMap = draftListEnabled,
                        sizeKbMap = listSizesKb,
                        loadedCountsMap = loadedCounts,
                        deviceBlockedDomainsCount = guardSnapshot.deviceBlockedDomainsCount,
                        downloadingKey = downloadingKey,
                        statusMessage = listStatusMsg,
                        statusIsError = listStatusIsError,
                        onToggleList = { key, enabled ->
                            draftListEnabled[key] = enabled
                        },
                        onDownloadList = { key ->
                            scope.launch {
                                downloadingKey = key
                                listStatusMsg = null
                                val result = withContext(Dispatchers.IO) {
                                    val res = DnsListUpdater.download(context, key)
                                    if (res.ok) {
                                        prefs.setDnsListEnabled(key, true)
                                        repo.reload()
                                        MdmVpnService.rebuildIfActive(context)
                                    }
                                    val sizeKb = DnsListUpdater.downloadedSizeKb(context, key)
                                    val counts = repo.hashedListCounts()
                                    Triple(res, sizeKb, counts)
                                }
                                downloadingKey = null
                                val dlResult = result.first
                                listStatusMsg = dlResult.message
                                listStatusIsError = !dlResult.ok
                                if (dlResult.ok) {
                                    draftListEnabled[key] = true
                                    listSizesKb[key] = result.second
                                    loadedCounts.clear()
                                    loadedCounts.putAll(result.third)
                                }
                            }
                        }
                    )
                }
            }
        }

        // Apply button
        item {
            Button(
                enabled = !isApplying && downloadingKey == null,
                onClick = {
                    scope.launch {
                        isApplying = true
                        val result = withContext(Dispatchers.IO) {
                            prefs.dnsTransportMode = draftTransport
                            prefs.dnsProvider = draftProvider
                            if (draftMode == DnsConfigMode.AUTO) {
                                prefs.upstreamDnsPrimary = draftProvider.udpFallbackIps.first()
                                prefs.upstreamDnsSecondary = draftProvider.udpFallbackIps.getOrElse(1) { "9.9.9.9" }
                            }
                            DnsListUpdater.CATALOG.forEach { spec ->
                                prefs.setDnsListEnabled(
                                    spec.key,
                                    draftListEnabled[spec.key] ?: spec.defaultEnabled
                                )
                            }
                            val savedRulesCount = repo.saveCustomRulesText(draftCustomRules)
                            prefs.vpnMode = draftVpnMode
                            val dnsResult = if (draftMode == DnsConfigMode.AUTO) {
                                controller.applyAutoDns()
                            } else {
                                controller.applyManualDns(draftManual)
                            }
                            MdmVpnService.rebuildIfActive(context)
                            if (dnsResult.first && !GuardState.active.get()) {
                                true to "Guardado ($savedRulesCount regla(s)). Activa la VPN para filtrar sin Admin."
                            } else {
                                dnsResult
                            }
                        }
                        isApplying = false
                        if (result.first) {
                            errorMsg = null
                            Toast.makeText(context, result.second, Toast.LENGTH_SHORT).show()
                        } else {
                            errorMsg = result.second
                        }
                    }
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
                    .height(50.dp)
                    .testTag("dns_tab_apply_button")
            ) {
                if (isApplying) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = PgOnAccent,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Aplicando…")
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Aplicar configuración DNS")
                }
            }
        }
    }
}

@Composable
private fun DnsMetricPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = Color.Black.copy(alpha = 0.28f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Bold,
                color = PgOnAccent,
                maxLines = 1
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = PgOnAccentMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
