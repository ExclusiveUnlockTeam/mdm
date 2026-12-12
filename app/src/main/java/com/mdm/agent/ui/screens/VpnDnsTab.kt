package com.mdm.agent.ui.screens

import android.app.Activity
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mdm.agent.admin.LocalPolicyController
import com.mdm.agent.admin.PrivateDnsMode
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
import com.mdm.agent.vpn.GuardState
import com.mdm.agent.vpn.MdmVpnService
import com.mdm.agent.vpn.VpnMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class DnsPreset(
    val name: String,
    val host: String,
    val upstreamIp: String,
    val tag: String,
    val description: String
)

private val dnsPresets = listOf(
    DnsPreset("Cloudflare", "one.one.one.one", "1.1.1.1", "Rápido", "Resolución rápida y privada."),
    DnsPreset("Cloudflare Security", "security.cloudflare-dns.com", "1.1.1.2", "Malware", "Bloquea dominios maliciosos y phishing."),
    DnsPreset("Cloudflare Family", "family.cloudflare-dns.com", "1.1.1.3", "Familiar", "Bloquea malware y contenido para adultos."),
    DnsPreset("Quad9 Seguridad", "dns.quad9.net", "9.9.9.9", "Privacidad", "Filtrado de amenazas y alta privacidad."),
    DnsPreset("AdGuard DNS", "dns.adguard-dns.com", "94.140.14.14", "Sin anuncios", "Bloquea rastreadores y publicidad global."),
    DnsPreset("AdGuard Family", "family.adguard-dns.com", "94.140.14.15", "Familiar + Ads", "Bloquea anuncios, rastreadores y adultos."),
    DnsPreset("CleanBrowsing Family", "family-filter-dns.cleanbrowsing.org", "185.228.168.168", "Control Parental", "Filtro estricto escolar y SafeSearch."),
    DnsPreset("Google Public DNS", "dns.google", "8.8.8.8", "Estándar", "Resolución estándar sin filtrado.")
)

@OptIn(ExperimentalLayoutApi::class)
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
    val isDeviceOwner = controller.isDeviceOwner()

    var vpnMode by remember { mutableStateOf(prefs.vpnMode) }
    var listAds by remember { mutableStateOf(prefs.listAds) }
    var listTrackers by remember { mutableStateOf(prefs.listTrackers) }
    var listAdult by remember { mutableStateOf(prefs.listAdult) }
    var interceptDns by remember { mutableStateOf(prefs.interceptHardcodedDns) }
    var upstreamIp by remember { mutableStateOf(prefs.upstreamDnsPrimary) }

    var customDomainInput by remember { mutableStateOf("") }
    var allowDomainInput by remember { mutableStateOf("") }
    var domainTick by remember { mutableIntStateOf(0) }

    val clipboard = LocalClipboardManager.current
    var remoteDnsEnabled by remember { mutableStateOf(prefs.remoteDnsEnabled) }
    var remoteDnsUrl by remember { mutableStateOf(prefs.remoteDnsUrl) }
    var isSyncingRemoteDns by remember { mutableStateOf(false) }
    var remoteDnsFeedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    val blacklistDomains = remember(domainTick) { repo.blacklistDomains() }
    val allowDomains = remember(domainTick) { repo.allowDomains() }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            repo.reload()
        }
        domainTick++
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

    val importBlocklistLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val count = withContext(Dispatchers.IO) { repo.importFrom(uri) }
                domainTick++
                MdmVpnService.rebuildIfActive(context)
                Toast.makeText(context, "$count dominios importados", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val exportDnsJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        val json = repo.exportDnsJson()
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(json.toByteArray(Charsets.UTF_8))
                        } ?: error("No se pudo escribir el archivo")
                        true
                    }.getOrDefault(false)
                }
                Toast.makeText(
                    context,
                    if (ok) "dns.json guardado correctamente" else "No se pudo guardar dns.json",
                    Toast.LENGTH_SHORT
                ).show()
            }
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

    var selectedDnsMode by remember {
        mutableStateOf(
            controller.currentPrivateDnsMode().let {
                if (it == PrivateDnsMode.OFF) PrivateDnsMode.SPECIFIED_HOST else it
            }
        )
    }
    var hostInput by remember { mutableStateOf(prefs.privateDnsHost) }
    var isApplyingDns by remember { mutableStateOf(false) }
    var dnsFeedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    var vpnPkgInput by remember { mutableStateOf(prefs.alwaysOnVpnPackage) }
    var vpnLockdown by remember { mutableStateOf(prefs.alwaysOnVpnLockdown) }
    var vpnFeedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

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
                                if (guardSnapshot.active) {
                                    listOf(Color(0xFF067647), Color(0xFF044E30))
                                } else {
                                    listOf(Color(0xFF0A58CA), Color(0xFF063278))
                                }
                            )
                        )
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "VPN Local & Guardián DNS",
                                style = MaterialTheme.typography.titleLarge,
                                color = PgOnAccent
                            )
                            Text(
                                text = if (guardSnapshot.active) {
                                    "Activa (${guardSnapshot.mode.label}) · Red: ${guardSnapshot.activeNetworkLabel}"
                                } else {
                                    "Funciona sin Admin / Device Owner vía Android VpnService"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = PgOnAccentMuted
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.Dns,
                            contentDescription = null,
                            tint = PgOnAccent,
                            modifier = Modifier.size(28.dp)
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatBadge("Dominios", guardSnapshot.domainsLoaded.toString())
                        StatBadge("Consultas", guardSnapshot.queries.toString())
                        StatBadge("Bloqueos", guardSnapshot.blocked.toString())
                    }

                    if (!guardSnapshot.lastBlockedDomain.isNullOrBlank()) {
                        Text(
                            text = "Último bloqueo: ${guardSnapshot.lastBlockedDomain}",
                            fontFamily = JetBrainsMonoFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = PgOnAccentMuted
                        )
                    }
                    if (!guardSnapshot.lastError.isNullOrBlank()) {
                        Text(
                            text = "Aviso: ${guardSnapshot.lastError}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFFDE68A)
                        )
                    }

                    Button(
                        onClick = {
                            if (guardSnapshot.active) MdmVpnService.stop(context) else startLocalVpn()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = PgSurface,
                            contentColor = if (guardSnapshot.active) PgDanger else PgAccent
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("toggle_local_vpn_button")
                    ) {
                        Icon(Icons.Rounded.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (guardSnapshot.active) "Detener VPN Local" else "Activar VPN Local (Sin Admin)")
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = PgSurface),
                border = BorderStroke(1.dp, PgLine),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Modo del Túnel Local", style = MaterialTheme.typography.titleMedium)
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        VpnMode.entries.forEachIndexed { idx, mode ->
                            SegmentedButton(
                                selected = vpnMode == mode,
                                onClick = {
                                    vpnMode = mode
                                    prefs.vpnMode = mode
                                    MdmVpnService.rebuildIfActive(context)
                                },
                                shape = SegmentedButtonDefaults.itemShape(index = idx, count = VpnMode.entries.size),
                                modifier = Modifier.testTag("vpn_mode_${mode.name}")
                            ) {
                                Text(mode.label, maxLines = 1)
                            }
                        }
                    }
                    Text(
                        text = vpnMode.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = PgSurface),
                border = BorderStroke(1.dp, PgLine),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Listas de Bloqueo y DNS Upstream", style = MaterialTheme.typography.titleMedium)
                        OutlinedButton(onClick = { importBlocklistLauncher.launch(arrayOf("text/*", "application/json")) }) {
                            Icon(Icons.Rounded.FileOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Importar")
                        }
                    }

                    BlocklistToggleRow("Bloquear Anuncios (ads.txt)", listAds) { checked ->
                        listAds = checked
                        prefs.listAds = checked
                        scope.launch {
                            withContext(Dispatchers.IO) { repo.reload() }
                            MdmVpnService.rebuildIfActive(context)
                        }
                    }
                    BlocklistToggleRow("Bloquear Rastreadores (trackers.txt)", listTrackers) { checked ->
                        listTrackers = checked
                        prefs.listTrackers = checked
                        scope.launch {
                            withContext(Dispatchers.IO) { repo.reload() }
                            MdmVpnService.rebuildIfActive(context)
                        }
                    }
                    BlocklistToggleRow("Bloquear Contenido Adulto", listAdult) { checked ->
                        listAdult = checked
                        prefs.listAdult = checked
                        scope.launch {
                            withContext(Dispatchers.IO) { repo.reload() }
                            MdmVpnService.rebuildIfActive(context)
                        }
                    }
                    BlocklistToggleRow("Interceptar DNS fijos (8.8.8.8 / 1.1.1.1)", interceptDns) { checked ->
                        interceptDns = checked
                        prefs.interceptHardcodedDns = checked
                        MdmVpnService.rebuildIfActive(context)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = upstreamIp,
                            onValueChange = { upstreamIp = it },
                            label = { Text("DNS Upstream (IPv4)") },
                            placeholder = { Text("1.1.1.1") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                prefs.upstreamDnsPrimary = upstreamIp
                                MdmVpnService.rebuildIfActive(context)
                                Toast.makeText(context, "Upstream DNS: ${prefs.upstreamDnsPrimary}", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.height(54.dp)
                        ) {
                            Text("Guardar")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Lista Negra de Dominios (${blacklistDomains.size})",
                            style = MaterialTheme.typography.titleMedium
                        )
                        if (blacklistDomains.isNotEmpty()) {
                            OutlinedButton(
                                onClick = {
                                    repo.clearCustom()
                                    domainTick++
                                    MdmVpnService.rebuildIfActive(context)
                                }
                            ) {
                                Text("Vaciar")
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = customDomainInput,
                            onValueChange = { customDomainInput = it },
                            label = { Text("Añadir dominio a Lista Negra") },
                            placeholder = { Text("ej. tiktok.com") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("custom_block_domain_input")
                        )
                        Button(
                            onClick = {
                                val added = repo.addCustom(customDomainInput)
                                if (added) {
                                    customDomainInput = ""
                                    domainTick++
                                    MdmVpnService.rebuildIfActive(context)
                                } else {
                                    Toast.makeText(context, "Dominio inválido o ya en Lista Negra", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier
                                .height(54.dp)
                                .testTag("add_custom_block_domain_button")
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = "Añadir dominio a Lista Negra")
                        }
                    }

                    if (blacklistDomains.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            blacklistDomains.take(30).forEach { domain ->
                                InputChip(
                                    selected = true,
                                    onClick = {
                                        repo.removeFromBlacklist(domain)
                                        domainTick++
                                        MdmVpnService.rebuildIfActive(context)
                                    },
                                    label = { Text(domain, fontFamily = JetBrainsMonoFamily, style = MaterialTheme.typography.labelSmall) },
                                    trailingIcon = { Icon(Icons.Rounded.Close, contentDescription = "Quitar de Lista Negra", modifier = Modifier.size(14.dp)) }
                                )
                            }
                        }
                        if (blacklistDomains.size > 30) {
                            Text(
                                text = "+${blacklistDomains.size - 30} dominios más activos en Lista Negra",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = allowDomainInput,
                            onValueChange = { allowDomainInput = it },
                            label = { Text("Permitir dominio (Allowlist)") },
                            placeholder = { Text("ej. analytics.miempresa.com") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = {
                                val added = repo.addAllowed(allowDomainInput)
                                if (added) {
                                    allowDomainInput = ""
                                    domainTick++
                                } else {
                                    Toast.makeText(context, "Dominio inválido o ya permitido", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.height(54.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = "Permitir")
                        }
                    }

                    if (allowDomains.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            allowDomains.take(20).forEach { domain ->
                                InputChip(
                                    selected = false,
                                    onClick = {
                                        repo.removeAllowed(domain)
                                        domainTick++
                                    },
                                    label = { Text(domain, fontFamily = JetBrainsMonoFamily, style = MaterialTheme.typography.labelSmall) },
                                    trailingIcon = { Icon(Icons.Rounded.Close, contentDescription = "Quitar", modifier = Modifier.size(14.dp)) }
                                )
                            }
                        }
                    }

                    if (guardSnapshot.recentLogs.isNotEmpty()) {
                        Surface(
                            color = PgAccentSoft,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("Actividad DNS reciente", style = MaterialTheme.typography.labelSmall, color = PgAccent, fontWeight = FontWeight.SemiBold)
                                guardSnapshot.recentLogs.take(5).forEach { line ->
                                    Text(line, fontFamily = JetBrainsMonoFamily, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = PgSurface),
                border = BorderStroke(1.dp, PgLine),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("dns.json → Lista Negra (Sin Admin)", style = MaterialTheme.typography.titleMedium)
                        Surface(
                            color = PgAccentSoft,
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Text(
                                text = "${prefs.remoteDnsCount} en JSON",
                                style = MaterialTheme.typography.labelSmall,
                                color = PgAccent,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    BlocklistToggleRow("Aplicar dominios de dns.json en Lista Negra", remoteDnsEnabled) { checked ->
                        remoteDnsEnabled = checked
                        prefs.remoteDnsEnabled = checked
                        scope.launch {
                            withContext(Dispatchers.IO) { repo.reload() }
                            domainTick++
                            MdmVpnService.rebuildIfActive(context)
                        }
                    }

                    OutlinedTextField(
                        value = remoteDnsUrl,
                        onValueChange = { remoteDnsUrl = it },
                        label = { Text("URL JSON en servidor") },
                        placeholder = { Text("https://exclusiveunlock.xyz/storage/dns.json") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("remote_dns_url_input")
                    )

                    val lastSyncLabel = prefs.remoteDnsLastSyncAt.let { ts ->
                        if (ts > 0L) SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(ts))
                        else "Sin sincronizar"
                    }
                    Text(
                        text = "Última sincronización: $lastSyncLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Button(
                        onClick = {
                            isSyncingRemoteDns = true
                            remoteDnsFeedback = null
                            scope.launch {
                                val res = withContext(Dispatchers.IO) {
                                    repo.syncRemoteJson(remoteDnsUrl)
                                }
                                isSyncingRemoteDns = false
                                domainTick++
                                if (res.ok) {
                                    MdmVpnService.rebuildIfActive(context)
                                    val pkgPart = if (res.packagesCount > 0) " y ${res.packagesCount} apps" else ""
                                    remoteDnsFeedback = true to "Aplicado a Lista Negra: ${res.blockedCount} dominios${pkgPart} (${res.allowedCount} permitidos)."
                                } else {
                                    remoteDnsFeedback = false to (res.error ?: "No se pudo descargar dns.json")
                                }
                            }
                        },
                        enabled = !isSyncingRemoteDns,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("sync_remote_dns_button")
                    ) {
                        if (isSyncingRemoteDns) {
                            CircularProgressIndicator(color = PgOnAccent, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                        } else {
                            Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Sincronizar dns.json a Lista Negra")
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { exportDnsJsonLauncher.launch("dns.json") },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("export_dns_json_button")
                        ) {
                            Icon(Icons.Rounded.SaveAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Exportar dns.json")
                        }
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    val json = withContext(Dispatchers.IO) { repo.exportDnsJson() }
                                    clipboard.setText(AnnotatedString(json))
                                    Toast.makeText(context, "JSON copiado para subir a storage/dns.json", Toast.LENGTH_SHORT).show()
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("copy_dns_json_button")
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Copiar JSON")
                        }
                    }

                    val feedbackToShow = remoteDnsFeedback ?: prefs.remoteDnsLastError?.let { false to it }
                    if (feedbackToShow != null) {
                        val (ok, msg) = feedbackToShow
                        Surface(
                            color = if (ok) PgOkSoft else PgWarnSoft,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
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
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = PgSurface),
                border = BorderStroke(1.dp, PgLine),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("DNS Privado (DoT) y Perfiles", style = MaterialTheme.typography.titleMedium)
                        Surface(
                            color = if (isDeviceOwner) PgOkSoft else PgAccentSoft,
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Text(
                                text = if (isDeviceOwner) "Sistema (DO)" else "Sin Admin (VPN)",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isDeviceOwner) PgOk else PgAccent,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = selectedDnsMode == PrivateDnsMode.OPPORTUNISTIC,
                            onClick = { selectedDnsMode = PrivateDnsMode.OPPORTUNISTIC },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                            modifier = Modifier.testTag("dns_mode_opportunistic")
                        ) {
                            Text("Automático")
                        }
                        SegmentedButton(
                            selected = selectedDnsMode == PrivateDnsMode.SPECIFIED_HOST,
                            onClick = { selectedDnsMode = PrivateDnsMode.SPECIFIED_HOST },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                            modifier = Modifier.testTag("dns_mode_strict")
                        ) {
                            Text("Host Estricto")
                        }
                    }

                    if (selectedDnsMode == PrivateDnsMode.SPECIFIED_HOST) {
                        OutlinedTextField(
                            value = hostInput,
                            onValueChange = { hostInput = it },
                            label = { Text("Hostname del proveedor DoT") },
                            placeholder = { Text("ej. dns.quad9.net") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("dns_host_input")
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                isApplyingDns = true
                                dnsFeedback = null
                                scope.launch {
                                    val res = withContext(Dispatchers.IO) {
                                        controller.applyPrivateDns(selectedDnsMode, hostInput)
                                    }
                                    upstreamIp = prefs.upstreamDnsPrimary
                                    isApplyingDns = false
                                    dnsFeedback = res
                                }
                            },
                            enabled = !isApplyingDns,
                            modifier = Modifier
                                .weight(1.3f)
                                .height(48.dp)
                                .testTag("apply_private_dns_button")
                        ) {
                            if (isApplyingDns) {
                                CircularProgressIndicator(color = PgOnAccent, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                            } else {
                                Icon(Icons.Rounded.Security, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Aplicar DNS")
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                runCatching { context.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) }
                            },
                            modifier = Modifier
                                .weight(0.9f)
                                .height(48.dp)
                        ) {
                            Text("Ajustes Red")
                        }
                    }

                    if (dnsFeedback != null) {
                        val (ok, msg) = dnsFeedback!!
                        Surface(
                            color = if (ok) PgOkSoft else PgWarnSoft,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (ok) PgOk else PgWarn,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(dnsPresets, key = { it.host }) { preset ->
                            val selected = prefs.upstreamDnsPrimary == preset.upstreamIp ||
                                (selectedDnsMode == PrivateDnsMode.SPECIFIED_HOST && hostInput.equals(preset.host, ignoreCase = true))
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    selectedDnsMode = PrivateDnsMode.SPECIFIED_HOST
                                    hostInput = preset.host
                                    upstreamIp = preset.upstreamIp
                                    prefs.upstreamDnsPrimary = preset.upstreamIp
                                    isApplyingDns = true
                                    scope.launch {
                                        val res = withContext(Dispatchers.IO) {
                                            controller.applyPrivateDns(PrivateDnsMode.SPECIFIED_HOST, preset.host)
                                        }
                                        isApplyingDns = false
                                        dnsFeedback = res
                                    }
                                },
                                label = { Text("${preset.name} (${preset.tag})") }
                            )
                        }
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = PgSurface),
                border = BorderStroke(1.dp, PgLine),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.VpnKey, contentDescription = null, tint = PgAccent, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("VPN Externa / Always-On", style = MaterialTheme.typography.titleMedium)
                    }
                    OutlinedTextField(
                        value = vpnPkgInput,
                        onValueChange = { vpnPkgInput = it },
                        label = { Text("Paquete de app VPN") },
                        placeholder = { Text("ej. com.wireguard.android") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Modo Lockdown (bloquear tráfico sin VPN)",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(checked = vpnLockdown, onCheckedChange = { vpnLockdown = it })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { vpnFeedback = controller.applyAlwaysOnVpn(vpnPkgInput, vpnLockdown) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        ) {
                            Text("Guardar VPN")
                        }
                        OutlinedButton(
                            onClick = {
                                runCatching { context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        ) {
                            Text("Ajustes VPN")
                        }
                    }
                    if (vpnFeedback != null) {
                        val (ok, msg) = vpnFeedback!!
                        Surface(
                            color = if (ok) PgOkSoft else PgWarnSoft,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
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
            }
        }
    }
}

@Composable
private fun StatBadge(label: String, value: String) {
    Surface(
        color = Color.White.copy(alpha = 0.16f),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            Text(value, fontFamily = JetBrainsMonoFamily, style = MaterialTheme.typography.titleMedium, color = PgOnAccent)
            Text(label, style = MaterialTheme.typography.labelSmall, color = PgOnAccentMuted)
        }
    }
}

@Composable
private fun BlocklistToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp)
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
