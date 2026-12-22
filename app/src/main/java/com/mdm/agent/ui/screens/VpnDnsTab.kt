package com.mdm.agent.ui.screens

import android.app.Activity
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mdm.agent.admin.LocalPolicyController
import com.mdm.agent.ui.theme.JetBrainsMonoFamily
import com.mdm.agent.ui.theme.PgAccent
import com.mdm.agent.ui.theme.PgAccentCyan
import com.mdm.agent.ui.theme.PgAccentSoft
import com.mdm.agent.ui.theme.PgDanger
import com.mdm.agent.ui.theme.PgLine
import com.mdm.agent.ui.theme.PgMuted
import com.mdm.agent.ui.theme.PgOk
import com.mdm.agent.ui.theme.PgOkSoft
import com.mdm.agent.ui.theme.PgOnAccent
import com.mdm.agent.ui.theme.PgSurface
import com.mdm.agent.vpn.BlocklistRepository
import com.mdm.agent.vpn.CustomRules
import com.mdm.agent.vpn.DnsConfigMode
import com.mdm.agent.vpn.DnsListDownloadResult
import com.mdm.agent.vpn.DnsListSpec
import com.mdm.agent.vpn.DnsListUpdater
import com.mdm.agent.vpn.DnsTransportMode
import com.mdm.agent.vpn.DnsUpstreamProvider
import com.mdm.agent.vpn.GuardState
import com.mdm.agent.vpn.MdmDnsLogStore
import com.mdm.agent.vpn.MdmPackageDnsMonitor
import com.mdm.agent.vpn.MdmVpnService
import com.mdm.agent.vpn.VpnMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Shared IO loader for custom rules text, downloaded list sizes, and loaded hash counts. */
internal suspend fun loadDnsConfigSnapshot(
    context: Context,
    repo: BlocklistRepository
): Triple<String, Map<String, Long>, Map<String, Int>> = withContext(Dispatchers.IO) {
    MdmDnsLogStore.loadIfNeeded(context)
    repo.reload()
    val rulesText = repo.readCustomRulesText()
    val sizes = DnsListUpdater.CATALOG.associate { it.key to DnsListUpdater.downloadedSizeKb(context, it.key) }
    val counts = repo.hashedListCounts()
    Triple(rulesText, sizes, counts)
}

/** Shared IO download + SHA-256 verification + repository reload helper. */
internal suspend fun downloadAndReloadDnsList(
    context: Context,
    controller: LocalPolicyController,
    key: String
): Triple<DnsListDownloadResult, Long, Map<String, Int>> = withContext(Dispatchers.IO) {
    val res = DnsListUpdater.download(context, key)
    if (res.ok) {
        controller.prefs.setDnsListEnabled(key, true)
        controller.blocklistRepository.reload()
        MdmVpnService.rebuildIfActive(context)
    }
    val sizeKb = DnsListUpdater.downloadedSizeKb(context, key)
    val counts = controller.blocklistRepository.hashedListCounts()
    Triple(res, sizeKb, counts)
}

/** Shared IO save & apply helper (always saves custom rules/blocklists without requiring admin). */
internal suspend fun saveAndApplyDnsConfig(
    context: Context,
    controller: LocalPolicyController,
    draftVpnMode: VpnMode,
    draftMode: DnsConfigMode,
    draftTransport: DnsTransportMode,
    draftProvider: DnsUpstreamProvider,
    draftManual: String,
    draftCustomRules: String,
    draftListEnabled: Map<String, Boolean>
): Pair<Boolean, String> = withContext(Dispatchers.IO) {
    val prefs = controller.prefs
    prefs.dnsTransportMode = draftTransport
    prefs.dnsProvider = draftProvider
    if (draftMode == DnsConfigMode.AUTO) {
        prefs.upstreamDnsPrimary = draftProvider.udpFallbackIps.first()
        prefs.upstreamDnsSecondary = draftProvider.udpFallbackIps.getOrElse(1) { "9.9.9.9" }
    }
    DnsListUpdater.CATALOG.forEach { spec ->
        prefs.setDnsListEnabled(spec.key, draftListEnabled[spec.key] ?: spec.defaultEnabled)
    }
    val savedRulesCount = controller.blocklistRepository.saveCustomRulesText(draftCustomRules)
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

@Composable
fun CompactVpnDnsTopBar(
    controller: LocalPolicyController,
    modifier: Modifier = Modifier,
    onScanBlockedPackages: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val guardSnapshot by GuardState.snapshot.collectAsStateWithLifecycle()
    val prefs = controller.prefs
    val repo = controller.blocklistRepository

    var vpnMode by remember { mutableStateOf(prefs.vpnMode) }
    var dnsMode by remember { mutableStateOf(prefs.dnsConfigMode) }
    var dnsTransport by remember { mutableStateOf(prefs.dnsTransportMode) }
    var manualDnsInput by remember { mutableStateOf(prefs.manualDnsServer) }
    var showDnsDialog by remember { mutableStateOf(false) }
    var isApplyingDns by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val blockedCount = withContext(Dispatchers.IO) {
            MdmDnsLogStore.loadIfNeeded(context)
            val count = MdmPackageDnsMonitor.scanAllPackagesAndSessions(context).count { it.packageBlocked }
            repo.reload()
            count
        }
        if (blockedCount > 0) {
            onScanBlockedPackages()
        }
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
        vpnMode = prefs.vpnMode
        if (prefs.allowExternalVpn) {
            Toast.makeText(
                context,
                "Activando VPN interna (${vpnMode.label}). Android solo permite una VPN activa por perfil.",
                Toast.LENGTH_SHORT
            ).show()
        }
        val prepareIntent = controller.prepareVpnIntent()
        if (prepareIntent != null) {
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            MdmVpnService.startOrRebuild(context)
        }
    }

    val vpnActive = guardSnapshot.active
    val dnsChipLabel = if (dnsMode == DnsConfigMode.AUTO) {
        "DNS ${dnsTransport.label}"
    } else {
        prefs.manualDnsServer.ifBlank { "DNS Manual" }
    }

    Surface(
        color = PgSurface,
        modifier = modifier
            .fillMaxWidth()
            .testTag("compact_vpn_dns_bar")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (vpnActive) PgOkSoft else PgAccentSoft.copy(alpha = 0.6f),
                    modifier = Modifier.size(30.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = "Estado VPN",
                            tint = if (vpnActive) PgOk else PgMuted,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (vpnActive) "VPN Activa" else "VPN Apagada",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = if (vpnActive) PgOk else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (vpnActive) {
                            if (guardSnapshot.mode == VpnMode.APP_FIREWALL) {
                                "Firewall · ${guardSnapshot.blockedAppsCount} app(s) aisladas"
                            } else {
                                val modeTag = if (dnsMode == DnsConfigMode.AUTO) dnsTransport.label else "Manual"
                                "$modeTag · ${guardSnapshot.queries} DNS · ${guardSnapshot.blocked} bloq."
                            }
                        } else if (vpnMode == VpnMode.APP_FIREWALL) {
                            "Modo Firewall por app listo"
                        } else if (prefs.allowExternalVpn) {
                            "VPNs externas permitidas"
                        } else {
                            "Protección DNS y bloqueo MDM"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = PgMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = PgAccentSoft,
                    border = BorderStroke(1.dp, PgAccent.copy(alpha = 0.25f)),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            vpnMode = prefs.vpnMode
                            dnsMode = prefs.dnsConfigMode
                            dnsTransport = prefs.dnsTransportMode
                            manualDnsInput = prefs.manualDnsServer
                            showDnsDialog = true
                        }
                        .testTag("dns_config_button")
                ) {
                    Row(
                        modifier = Modifier
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                            .widthIn(max = 136.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Dns,
                            contentDescription = "Configurar DNS",
                            tint = PgAccent,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = dnsChipLabel,
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = if (dnsMode == DnsConfigMode.MANUAL) JetBrainsMonoFamily else MaterialTheme.typography.labelMedium.fontFamily,
                            color = PgAccent,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Switch(
                    checked = vpnActive,
                    onCheckedChange = { enable ->
                        if (enable) startLocalVpn() else MdmVpnService.stop(context)
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = PgOnAccent,
                        checkedTrackColor = PgOk,
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("toggle_local_vpn_button")
                )
            }

            if (!guardSnapshot.lastError.isNullOrBlank()) {
                Text(
                    text = guardSnapshot.lastError.orEmpty(),
                    style = MaterialTheme.typography.labelSmall,
                    color = PgDanger,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 6.dp)
                )
            }

            HorizontalDivider(thickness = 1.dp, color = PgLine)
        }
    }

    if (showDnsDialog) {
        var draftVpnMode by remember(showDnsDialog) { mutableStateOf(vpnMode) }
        var draftMode by remember(showDnsDialog) { mutableStateOf(dnsMode) }
        var draftTransport by remember(showDnsDialog) { mutableStateOf(prefs.dnsTransportMode) }
        var draftProvider by remember(showDnsDialog) { mutableStateOf(prefs.dnsProvider) }
        var draftManual by remember(showDnsDialog) { mutableStateOf(manualDnsInput) }
        var draftCustomRules by remember(showDnsDialog) { mutableStateOf("") }
        val draftListEnabled = remember(showDnsDialog) {
            mutableStateMapOf<String, Boolean>().apply {
                DnsListUpdater.CATALOG.forEach { spec ->
                    put(spec.key, prefs.isDnsListEnabled(spec.key, spec.defaultEnabled))
                }
            }
        }
        val listSizesKb = remember(showDnsDialog) { mutableStateMapOf<String, Long>() }
        val loadedCounts = remember(showDnsDialog) { mutableStateMapOf<String, Int>() }
        var downloadingKey by remember(showDnsDialog) { mutableStateOf<String?>(null) }
        var listStatusMsg by remember(showDnsDialog) { mutableStateOf<String?>(null) }
        var listStatusIsError by remember(showDnsDialog) { mutableStateOf(false) }
        var errorMsg by remember(showDnsDialog) { mutableStateOf<String?>(null) }

        LaunchedEffect(showDnsDialog) {
            val loaded = loadDnsConfigSnapshot(context, repo)
            draftCustomRules = loaded.first
            listSizesKb.clear()
            listSizesKb.putAll(loaded.second)
            loadedCounts.clear()
            loadedCounts.putAll(loaded.third)
        }

        val draftRuleCount = remember(draftCustomRules) {
            CustomRules.parseText(draftCustomRules).size()
        }

        AlertDialog(
            onDismissRequest = { if (!isApplyingDns && downloadingKey == null) showDnsDialog = false },
            title = {
                Text("Configurar VPN y DNS", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Modo VPN interna", style = MaterialTheme.typography.labelMedium, color = PgMuted)
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        VpnMode.entries.forEachIndexed { index, mode ->
                            SegmentedButton(
                                selected = draftVpnMode == mode,
                                onClick = { draftVpnMode = mode },
                                shape = SegmentedButtonDefaults.itemShape(index, VpnMode.entries.size),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag(if (mode == VpnMode.DNS_GUARD) "vpn_mode_dns_guard" else "vpn_mode_app_firewall")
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

                    DnsCustomRulesSection(
                        rulesText = draftCustomRules,
                        activeRuleCount = draftRuleCount,
                        onRulesTextChange = { draftCustomRules = it }
                    )

                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        DnsConfigMode.entries.forEachIndexed { index, mode ->
                            SegmentedButton(
                                selected = draftMode == mode,
                                onClick = {
                                    draftMode = mode
                                    errorMsg = null
                                },
                                shape = SegmentedButtonDefaults.itemShape(index, DnsConfigMode.entries.size),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag(if (mode == DnsConfigMode.AUTO) "dns_mode_auto" else "dns_mode_manual")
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
                                .testTag("manual_dns_input")
                        )
                    }

                    DnsBlocklistsSection(
                        catalog = DnsListUpdater.CATALOG,
                        enabledMap = draftListEnabled,
                        sizeKbMap = listSizesKb,
                        loadedCountsMap = loadedCounts,
                        deviceBlockedDomainsCount = guardSnapshot.deviceBlockedDomainsCount,
                        downloadingKey = downloadingKey,
                        statusMessage = listStatusMsg,
                        statusIsError = listStatusIsError,
                        onToggleList = { key, enabled -> draftListEnabled[key] = enabled },
                        onDownloadList = { key ->
                            scope.launch {
                                downloadingKey = key
                                listStatusMsg = null
                                val result = downloadAndReloadDnsList(context, controller, key)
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

                    if (!errorMsg.isNullOrBlank()) {
                        Text(errorMsg.orEmpty(), style = MaterialTheme.typography.bodySmall, color = PgDanger)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !isApplyingDns && downloadingKey == null,
                    onClick = {
                        scope.launch {
                            isApplyingDns = true
                            val result = saveAndApplyDnsConfig(
                                context = context,
                                controller = controller,
                                draftVpnMode = draftVpnMode,
                                draftMode = draftMode,
                                draftTransport = draftTransport,
                                draftProvider = draftProvider,
                                draftManual = draftManual,
                                draftCustomRules = draftCustomRules,
                                draftListEnabled = draftListEnabled
                            )
                            isApplyingDns = false
                            if (result.first) {
                                vpnMode = prefs.vpnMode
                                dnsMode = prefs.dnsConfigMode
                                dnsTransport = prefs.dnsTransportMode
                                manualDnsInput = prefs.manualDnsServer
                                showDnsDialog = false
                                Toast.makeText(context, result.second, Toast.LENGTH_SHORT).show()
                            } else {
                                errorMsg = result.second
                            }
                        }
                    },
                    modifier = Modifier.testTag("apply_dns_dialog_button")
                ) {
                    if (isApplyingDns) {
                        CircularProgressIndicator(strokeWidth = 2.dp, color = PgOnAccent, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    Text("Aplicar")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isApplyingDns && downloadingKey == null,
                    onClick = { showDnsDialog = false }
                ) {
                    Text("Cancelar")
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DnsTransportAndProviderSection(
    selectedTransport: DnsTransportMode,
    selectedProvider: DnsUpstreamProvider,
    onTransportChange: (DnsTransportMode) -> Unit,
    onProviderChange: (DnsUpstreamProvider) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Transporte cifrado", style = MaterialTheme.typography.labelMedium, color = PgMuted)
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            DnsTransportMode.entries.forEachIndexed { index, mode ->
                SegmentedButton(
                    selected = selectedTransport == mode,
                    onClick = { onTransportChange(mode) },
                    shape = SegmentedButtonDefaults.itemShape(index, DnsTransportMode.entries.size),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("dns_transport_${mode.key}")
                ) {
                    Text(mode.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Text(
            text = when (selectedTransport) {
                DnsTransportMode.DOH -> "HTTPS cifrado (RFC 8484) con respaldo UDP."
                DnsTransportMode.DOT -> "TLS puerto 853 (RFC 7858) con respaldo UDP."
                DnsTransportMode.UDP -> "Consultas UDP protegidas con bloqueo MDM y caché TTL."
            },
            style = MaterialTheme.typography.bodySmall,
            color = PgMuted
        )
        Text("Proveedor DNS", style = MaterialTheme.typography.labelMedium, color = PgMuted)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            DnsUpstreamProvider.entries.forEach { provider ->
                FilterChip(
                    selected = selectedProvider == provider,
                    onClick = { onProviderChange(provider) },
                    label = { Text(provider.label, maxLines = 1) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("dns_provider_${provider.key}")
                )
            }
        }
    }
}

@Composable
fun DnsCustomRulesSection(
    rulesText: String,
    activeRuleCount: Int,
    onRulesTextChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        HorizontalDivider(thickness = 1.dp, color = PgLine)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = "Reglas personalizadas",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Surface(shape = RoundedCornerShape(6.dp), color = PgAccentSoft) {
                    Text(
                        text = "Predeterminada",
                        style = MaterialTheme.typography.labelSmall,
                        color = PgAccentCyan,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            Text("$activeRuleCount regla(s)", style = MaterialTheme.typography.labelSmall, color = PgMuted, maxLines = 1)
        }
        OutlinedTextField(
            value = rulesText,
            onValueChange = onRulesTextChange,
            placeholder = { Text("ads.ejemplo.com\n*.tracker.net\n!permitido.com", fontFamily = JetBrainsMonoFamily) },
            minLines = 3,
            maxLines = 6,
            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("dns_custom_rules_input")
        )
        Text(
            text = "!dominio permite · *.dominio comodín · # comentario",
            style = MaterialTheme.typography.labelSmall,
            color = PgMuted
        )
    }
}

@Composable
fun DnsBlocklistsSection(
    catalog: List<DnsListSpec>,
    enabledMap: Map<String, Boolean>,
    sizeKbMap: Map<String, Long>,
    loadedCountsMap: Map<String, Int>,
    deviceBlockedDomainsCount: Int,
    downloadingKey: String?,
    statusMessage: String?,
    statusIsError: Boolean,
    onToggleList: (String, Boolean) -> Unit,
    onDownloadList: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        HorizontalDivider(thickness = 1.dp, color = PgLine)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Listas por hash (FNV-1a)",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "$deviceBlockedDomainsCount en equipo",
                style = MaterialTheme.typography.labelSmall,
                color = if (deviceBlockedDomainsCount > 0) PgOk else PgMuted,
                maxLines = 1
            )
        }

        catalog.forEach { spec ->
            val enabled = enabledMap[spec.key] ?: spec.defaultEnabled
            val sizeKb = sizeKbMap[spec.key] ?: 0L
            val count = loadedCountsMap[spec.key] ?: 0
            val isDownloading = downloadingKey == spec.key
            val subtitle = when {
                isDownloading -> "Descargando y verificando SHA-256…"
                sizeKb > 0L && count > 0 -> "$sizeKb KB · $count dom. activos"
                sizeKb > 0L -> "$sizeKb KB · descargada"
                else -> "Sin descargar"
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = PgSurface,
                border = BorderStroke(1.dp, PgLine),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(spec.label, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (sizeKb > 0L && enabled) PgOk else PgMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        enabled = downloadingKey == null,
                        onClick = { onDownloadList(spec.key) },
                        modifier = Modifier.testTag("dns_list_download_${spec.key}")
                    ) {
                        if (isDownloading) {
                            CircularProgressIndicator(strokeWidth = 2.dp, color = PgAccent, modifier = Modifier.size(18.dp))
                        } else {
                            Icon(
                                imageVector = if (sizeKb > 0L) Icons.Rounded.Refresh else Icons.Rounded.Download,
                                contentDescription = if (sizeKb > 0L) "Actualizar ${spec.label}" else "Descargar ${spec.label}",
                                tint = PgAccent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Switch(
                        checked = enabled,
                        onCheckedChange = { onToggleList(spec.key, it) },
                        colors = SwitchDefaults.colors(checkedThumbColor = PgOnAccent, checkedTrackColor = PgOk),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("dns_list_toggle_${spec.key}")
                    )
                }
            }
        }

        if (!statusMessage.isNullOrBlank()) {
            Text(statusMessage, style = MaterialTheme.typography.labelSmall, color = if (statusIsError) PgDanger else PgOk)
        }
    }
}
