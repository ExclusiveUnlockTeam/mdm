package com.mdm.agent.ui.screens

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mdm.agent.admin.ApkInspectionResult
import com.mdm.agent.admin.AppFilterCategory
import com.mdm.agent.admin.BlacklistAction
import com.mdm.agent.admin.LocalPolicyController
import com.mdm.agent.admin.ManagedAppRule
import com.mdm.agent.admin.PackageSearchPolicy
import com.mdm.agent.ui.theme.JetBrainsMonoFamily
import com.mdm.agent.ui.theme.PgAccent
import com.mdm.agent.ui.theme.PgAccentSoft
import com.mdm.agent.ui.theme.PgDanger
import com.mdm.agent.ui.theme.PgDangerSoft
import com.mdm.agent.ui.theme.PgLine
import com.mdm.agent.ui.theme.PgOnAccent
import com.mdm.agent.ui.theme.PgOnAccentMuted
import com.mdm.agent.ui.theme.PgSurface
import com.mdm.agent.vpn.GuardState
import com.mdm.agent.vpn.MdmVpnService
import com.mdm.agent.vpn.VpnMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppNetworkFirewallTab(
    controller: LocalPolicyController,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val guardSnapshot by GuardState.snapshot.collectAsStateWithLifecycle()
    val isDeviceOwner = controller.isDeviceOwner()

    var query by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf(AppFilterCategory.ALL) }
    var manualPkgInput by remember { mutableStateOf("") }
    var manualAction by remember { mutableStateOf(if (isDeviceOwner) BlacklistAction.HIDE else BlacklistAction.NONE) }
    var manualSectionExpanded by remember { mutableStateOf(false) }

    var apps by remember { mutableStateOf<List<ManagedAppRule>>(emptyList()) }
    var manualPkgs by remember { mutableStateOf<List<String>>(emptyList()) }
    var loadingApps by remember { mutableStateOf(true) }
    var actionBusy by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableIntStateOf(0) }

    var apkInspection by remember { mutableStateOf<ApkInspectionResult?>(null) }
    var pendingCoreConfirm by remember { mutableStateOf<Pair<ManagedAppRule, BlacklistAction?>?>(null) }
    var pendingForceStopCoreApp by remember { mutableStateOf<ManagedAppRule?>(null) }
    var pendingClearCacheApp by remember { mutableStateOf<ManagedAppRule?>(null) }
    var pendingUninstallApp by remember { mutableStateOf<ManagedAppRule?>(null) }
    var pendingBulkAction by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }

    androidx.compose.runtime.DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action == Intent.ACTION_PACKAGE_REMOVED) {
                    val replacing = intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)
                    if (!replacing) refreshTick++
                }
            }
        }
        val filter = IntentFilter(Intent.ACTION_PACKAGE_REMOVED).apply {
            addDataScheme("package")
        }
        androidx.core.content.ContextCompat.registerReceiver(
            context,
            receiver,
            filter,
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED
        )
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }

    LaunchedEffect(refreshTick) {
        loadingApps = true
        if (apps.isEmpty()) {
            val (cachedApps, cachedManual) = withContext(Dispatchers.IO) {
                controller.loadCachedApps() to controller.prefs.manualBlacklistPackages().sorted()
            }
            if (cachedApps.isNotEmpty()) {
                apps = cachedApps
                manualPkgs = cachedManual
            }
        }
        val (loadedApps, loadedManual) = withContext(Dispatchers.IO) {
            controller.loadInstalledApps() to controller.prefs.manualBlacklistPackages().sorted()
        }
        apps = loadedApps
        manualPkgs = loadedManual
        loadingApps = false
    }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            MdmVpnService.startOrRebuild(context)
        } else {
            Toast.makeText(context, "Permiso VPN requerido para cortar Wi-Fi/Datos", Toast.LENGTH_SHORT).show()
        }
    }

    fun activateFirewallVpn() {
        controller.prefs.vpnMode = VpnMode.APP_FIREWALL
        val prepareIntent = controller.prepareVpnIntent()
        if (prepareIntent != null) {
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            MdmVpnService.startOrRebuild(context)
        }
    }

    fun runAction(block: () -> Pair<Boolean, String>) {
        if (actionBusy) return
        actionBusy = true
        scope.launch {
            val (_, msg) = withContext(Dispatchers.IO) { block() }
            actionBusy = false
            refreshTick++
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }

    val apkPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        actionBusy = true
        scope.launch {
            val inspection = withContext(Dispatchers.IO) { controller.inspectApkUri(uri) }
            actionBusy = false
            inspection
                .onSuccess { apkInspection = it }
                .onFailure {
                    Toast.makeText(context, it.message ?: "No se pudo analizar el APK.", Toast.LENGTH_SHORT).show()
                }
        }
    }

    val installedByPkg = remember(apps) { apps.associateBy { it.packageName } }
    val wifiBlockedCount = remember(apps) { apps.count { it.blockWifi } }
    val mobileBlockedCount = remember(apps) { apps.count { it.blockMobile } }
    val blockedUniqueCount = remember(apps, manualPkgs) {
        buildSet {
            apps.filter { it.isBlocked || it.isManualBlacklist }.forEach { add(it.packageName) }
            addAll(manualPkgs)
        }.size
    }
    val threatsPending = remember(apps) {
        apps.filter { it.isThreatDetected && !it.isProtectedCore && !it.isFullyBlocked }
    }
    val totalThreatsCount = remember(apps) { apps.count { it.isThreatDetected || it.hasDeviceAdmin } }

    val categoryCounts = remember(apps) {
        mapOf(
            AppFilterCategory.ALL to apps.size,
            AppFilterCategory.THREATS to apps.count { it.isThreatDetected || it.hasDeviceAdmin },
            AppFilterCategory.BLOCKED to apps.count { it.isBlocked || it.isManualBlacklist || it.hasNetworkBlock },
            AppFilterCategory.NO_WIFI to apps.count { it.blockWifi },
            AppFilterCategory.NO_MOBILE to apps.count { it.blockMobile },
            AppFilterCategory.USER to apps.count { !it.isSystemApp },
            AppFilterCategory.SYSTEM to apps.count { it.isSystemApp },
            AppFilterCategory.SERVICES to apps.count { !it.hasLauncherIcon }
        )
    }

    val filtered = remember(apps, query, selectedCategory) {
        PackageSearchPolicy.filterAndRank(apps, query, selectedCategory)
    }
    val blockableFiltered = remember(filtered) {
        filtered.filter { !it.isProtectedCore && !it.isFullyBlocked }
    }
    val restorableFiltered = remember(filtered) {
        filtered.filter { it.hasNetworkBlock || it.isBlocked || it.isManualBlacklist }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = PgDanger),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
            ) {
                Column(
                    modifier = Modifier
                        .background(Brush.linearGradient(listOf(Color(0xFF9E1C13), Color(0xFF6B100A))))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Paquetes, APKs & Firewall",
                                style = MaterialTheme.typography.titleLarge,
                                color = PgOnAccent
                            )
                            Text(
                                text = if (isDeviceOwner) {
                                    "Búsqueda total + DNS, red, suspender y ocultar APKs."
                                } else {
                                    "Firewall VPN local + análisis e historial de APKs."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = PgOnAccentMuted
                            )
                        }
                        IconButton(
                            onClick = { refreshTick++ },
                            enabled = !loadingApps && !actionBusy,
                            modifier = Modifier.testTag("refresh_apps_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Actualizar lista",
                                tint = PgOnAccent
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HeroKpiPill("Sin Wi-Fi", wifiBlockedCount, Modifier.weight(1f))
                        HeroKpiPill("Sin Datos", mobileBlockedCount, Modifier.weight(1f))
                        HeroKpiPill("Bloqueadas", blockedUniqueCount, Modifier.weight(1f))
                        HeroKpiPill("MDM/Admin", totalThreatsCount, Modifier.weight(1f))
                    }

                    val firewallActive = guardSnapshot.active && guardSnapshot.mode == VpnMode.APP_FIREWALL
                    if (!firewallActive) {
                        Button(
                            onClick = { activateFirewallVpn() },
                            colors = ButtonDefaults.buttonColors(containerColor = PgSurface, contentColor = PgDanger),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("activate_app_firewall_button")
                        ) {
                            Icon(Icons.Rounded.Shield, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Activar Firewall de Red (Wi-Fi / Datos)")
                        }
                    } else {
                        Surface(
                            color = Color.White.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Firewall activo en ${guardSnapshot.activeNetworkLabel} · ${guardSnapshot.blockedAppsCount} app(s) aisladas",
                                style = MaterialTheme.typography.labelMedium,
                                color = PgOnAccent,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }
        }

        if (threatsPending.isNotEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = PgDangerSoft),
                    border = BorderStroke(1.dp, PgDanger.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 640.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = PgDanger)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${threatsPending.size} paquete(s) MDM / Admin sin bloqueo total",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = PgDanger
                            )
                            Text(
                                text = "Corta red, detén procesos y bloquea sus DNS.",
                                style = MaterialTheme.typography.bodySmall,
                                color = PgDanger.copy(alpha = 0.85f)
                            )
                        }
                        Button(
                            enabled = !actionBusy,
                            onClick = {
                                val targets = threatsPending.map { it.packageName }
                                pendingBulkAction = "Se bloquearán ${targets.size} paquete(s) MDM / IT Admin detectados (Wi-Fi, Datos, DNS y proceso)." to {
                                    runAction {
                                        controller.blockPackagesBulk(
                                            targets,
                                            action = if (isDeviceOwner) BlacklistAction.HIDE else BlacklistAction.NONE
                                        )
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = PgDanger, contentColor = Color.White),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("block_detected_threats_button")
                        ) {
                            Text("Bloquear")
                        }
                    }
                }
            }
        }

        item {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Buscar app, package, .apk o mdm…") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        trailingIcon = {
                            if (query.isNotEmpty()) {
                                IconButton(onClick = { query = "" }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Limpiar búsqueda")
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("admin_apps_search")
                    )
                    OutlinedButton(
                        enabled = !actionBusy,
                        onClick = {
                            apkPickerLauncher.launch(arrayOf("application/vnd.android.package-archive", "*/*"))
                        },
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        modifier = Modifier
                            .heightIn(min = 56.dp)
                            .testTag("inspect_apk_button")
                    ) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = "Analizar APK", modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("APK", maxLines = 1)
                    }
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(AppFilterCategory.entries, key = { it.name }) { category ->
                        val count = categoryCounts[category] ?: 0
                        FilterChip(
                            selected = selectedCategory == category,
                            onClick = { selectedCategory = category },
                            label = { Text("${category.label} ($count)") },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("filter_chip_${category.name.lowercase()}")
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (loadingApps) {
                            "Escaneando paquetes y APKs…"
                        } else {
                            "Mostrando ${filtered.size} de ${apps.size} paquete(s)"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (actionBusy) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    }
                }

                if (blockedUniqueCount > 0 && ((query.isBlank() && selectedCategory == AppFilterCategory.ALL) || selectedCategory == AppFilterCategory.BLOCKED)) {
                    OutlinedButton(
                        enabled = !actionBusy,
                        onClick = {
                            pendingBulkAction = "Se descongelarán y restaurarán todas las apps ocultas, suspendidas y en lista negra manual ($blockedUniqueCount)." to {
                                runAction { controller.unfreezeAllApps() }
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("unfreeze_all_apps_button")
                    ) {
                        Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Descongelar todas ($blockedUniqueCount)", maxLines = 1)
                    }
                }

                if ((query.isNotBlank() || selectedCategory != AppFilterCategory.ALL) &&
                    (blockableFiltered.size > 1 || restorableFiltered.size > 1)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        if (blockableFiltered.isNotEmpty()) {
                            OutlinedButton(
                                enabled = !actionBusy,
                                onClick = {
                                    val targets = blockableFiltered.map { it.packageName }
                                    pendingBulkAction = "Se bloquearán ${targets.size} paquete(s) visibles (se omiten paquetes núcleo)." to {
                                        runAction {
                                            controller.blockPackagesBulk(
                                                targets,
                                                action = if (isDeviceOwner) BlacklistAction.HIDE else BlacklistAction.NONE
                                            )
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Rounded.Block, contentDescription = null, tint = PgDanger, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Bloquear (${blockableFiltered.size})", color = PgDanger, maxLines = 1)
                            }
                        }
                        if (restorableFiltered.isNotEmpty()) {
                            OutlinedButton(
                                enabled = !actionBusy,
                                onClick = {
                                    val targets = restorableFiltered.map { it.packageName }
                                    pendingBulkAction = "Se restaurarán ${targets.size} paquete(s) visibles (red y estado normal)." to {
                                        runAction { controller.restorePackagesBulk(targets) }
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Restaurar (${restorableFiltered.size})", maxLines = 1)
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
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Bloqueo manual por Package ID", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "${manualPkgs.size} registrado(s) · admite package:, ID o enlace Play Store",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { manualSectionExpanded = !manualSectionExpanded }) {
                            Icon(
                                imageVector = if (manualSectionExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = if (manualSectionExpanded) "Contraer" else "Expandir"
                            )
                        }
                    }

                    AnimatedVisibility(visible = manualSectionExpanded || manualPkgs.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = manualPkgInput,
                                    onValueChange = { manualPkgInput = it },
                                    placeholder = { Text("com.ejemplo.app o URL Play Store") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("manual_blacklist_input")
                                )
                                Button(
                                    enabled = !actionBusy,
                                    onClick = {
                                        val normalized = PackageSearchPolicy.normalizePackageInput(manualPkgInput)
                                        if (normalized != null) {
                                            manualPkgInput = ""
                                            runAction {
                                                controller.blockPackageCompletely(normalized, action = manualAction)
                                            }
                                        } else {
                                            Toast.makeText(context, "Ingresa un Package ID válido (ej. com.vendor.mdm)", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    modifier = Modifier
                                        .height(54.dp)
                                        .testTag("add_manual_blacklist_button")
                                ) {
                                    Icon(Icons.Rounded.Add, contentDescription = "Añadir y bloquear")
                                }
                            }

                            if (isDeviceOwner) {
                                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                    val modes = listOf(
                                        BlacklistAction.HIDE to "Ocultar",
                                        BlacklistAction.SUSPEND to "Suspender",
                                        BlacklistAction.NONE to "Solo Red"
                                    )
                                    modes.forEachIndexed { idx, (mode, label) ->
                                        SegmentedButton(
                                            selected = manualAction == mode,
                                            onClick = { manualAction = mode },
                                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = modes.size)
                                        ) {
                                            Text(label, maxLines = 1)
                                        }
                                    }
                                }
                            }

                            if (manualPkgs.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    manualPkgs.forEach { pkg ->
                                        val installed = pkg in installedByPkg
                                        InputChip(
                                            selected = true,
                                            enabled = !actionBusy,
                                            onClick = { runAction { controller.unblockManualPackage(pkg) } },
                                            label = {
                                                Text(
                                                    text = if (installed) pkg else "$pkg (preventivo)",
                                                    fontFamily = JetBrainsMonoFamily,
                                                    style = MaterialTheme.typography.labelSmall
                                                )
                                            },
                                            trailingIcon = {
                                                Icon(Icons.Rounded.Close, contentDescription = "Desbloquear y quitar", modifier = Modifier.size(16.dp))
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (loadingApps && apps.isEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 36.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator()
                    Text("Indexando paquetes y APKs del dispositivo…", style = MaterialTheme.typography.bodySmall)
                }
            }
        } else if (filtered.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = PgSurface,
                    border = BorderStroke(1.dp, PgLine),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 640.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SearchOff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(34.dp)
                        )
                        Text("Sin resultados", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Prueba otro término, nombre de archivo .apk, o cambia el filtro activo.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else {
            items(filtered, key = { it.packageName }) { app ->
                AppNetworkRuleCard(
                    app = app,
                    isDeviceOwner = isDeviceOwner,
                    enabled = !actionBusy,
                    onToggleWifi = { blockWifi ->
                        apps = apps.map { if (it.packageName == app.packageName) it.copy(blockWifi = blockWifi) else it }
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                controller.setAppNetworkRule(app.packageName, blockWifi, app.blockMobile)
                            }
                            if (blockWifi && !(guardSnapshot.active && guardSnapshot.mode == VpnMode.APP_FIREWALL)) {
                                activateFirewallVpn()
                            }
                        }
                    },
                    onToggleMobile = { blockMobile ->
                        apps = apps.map { if (it.packageName == app.packageName) it.copy(blockMobile = blockMobile) else it }
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                controller.setAppNetworkRule(app.packageName, app.blockWifi, blockMobile)
                            }
                            if (blockMobile && !(guardSnapshot.active && guardSnapshot.mode == VpnMode.APP_FIREWALL)) {
                                activateFirewallVpn()
                            }
                        }
                    },
                    onBlacklistActionChange = { action ->
                        if (app.isProtectedCore && action != BlacklistAction.NONE) {
                            pendingCoreConfirm = app to action
                        } else {
                            runAction { controller.setAppBlacklistAction(app.packageName, action) }
                        }
                    },
                    onForceStop = {
                        if (app.isProtectedCore) {
                            pendingForceStopCoreApp = app
                        } else {
                            runAction { controller.forceStopApp(app.packageName) }
                        }
                    },
                    onClearCache = {
                        pendingClearCacheApp = app
                    },
                    onUninstall = {
                        pendingUninstallApp = app
                    },
                    onQuickFullBlock = {
                        if (app.isProtectedCore) {
                            pendingCoreConfirm = app to null
                        } else {
                            runAction {
                                controller.blockPackageCompletely(
                                    packageName = app.packageName,
                                    action = if (isDeviceOwner) BlacklistAction.HIDE else BlacklistAction.NONE,
                                    addToManualBlacklist = false
                                )
                            }
                            if (!(guardSnapshot.active && guardSnapshot.mode == VpnMode.APP_FIREWALL)) {
                                activateFirewallVpn()
                            }
                        }
                    },
                    onQuickRestore = {
                        runAction { controller.unblockManualPackage(app.packageName) }
                    }
                )
            }
        }
    }

    apkInspection?.let { result ->
        ApkInspectionDialog(
            result = result,
            isDeviceOwner = isDeviceOwner,
            busy = actionBusy,
            onDismiss = { apkInspection = null },
            onBlockApk = { action ->
                apkInspection = null
                runAction {
                    controller.blockPackageCompletely(
                        packageName = result.packageName,
                        action = action,
                        extraDomains = result.extractedDomains,
                        addToManualBlacklist = true
                    )
                }
            }
        )
    }

    pendingCoreConfirm?.let { (coreApp, specificAction) ->
        AlertDialog(
            onDismissRequest = { pendingCoreConfirm = null },
            icon = { Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = PgDanger) },
            title = { Text("Paquete núcleo del sistema") },
            text = {
                Text("${coreApp.label} (${coreApp.packageName}) es un componente protegido de Android. Bloquearlo podría causar inestabilidad. ¿Deseas continuar?")
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingCoreConfirm = null
                        if (specificAction != null) {
                            runAction { controller.setAppBlacklistAction(coreApp.packageName, specificAction) }
                        } else {
                            runAction {
                                controller.blockPackageCompletely(
                                    coreApp.packageName,
                                    action = if (isDeviceOwner) BlacklistAction.SUSPEND else BlacklistAction.NONE,
                                    addToManualBlacklist = false
                                )
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PgDanger, contentColor = Color.White)
                ) {
                    Text("Bloquear de todas formas")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingCoreConfirm = null }) {
                    Text("Cancelar")
                }
            }
        )
    }

    pendingForceStopCoreApp?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingForceStopCoreApp = null },
            icon = { Icon(Icons.Rounded.StopCircle, contentDescription = null, tint = PgDanger) },
            title = { Text("Detener paquete núcleo") },
            text = {
                Text("${target.label} (${target.packageName}) es un componente protegido o el launcher principal. Forzar su detención podría cerrar pantallas activas. ¿Continuar?")
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingForceStopCoreApp = null
                        runAction { controller.forceStopApp(target.packageName) }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PgDanger, contentColor = Color.White)
                ) {
                    Text("Detener de todas formas")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingForceStopCoreApp = null }) {
                    Text("Cancelar")
                }
            }
        )
    }

    pendingClearCacheApp?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingClearCacheApp = null },
            icon = { Icon(Icons.Rounded.CleaningServices, contentDescription = null, tint = PgDanger) },
            title = { Text("Borrar caché y datos") },
            text = {
                val coreNote = if (target.isProtectedCore) "\n\nAdvertencia: es un paquete núcleo o el launcher principal." else ""
                Text("Android borra caché y datos de la app juntos (incluye sesiones guardadas) mediante Device Owner. ¿Borrar caché y datos de ${target.label} (${target.packageName})?$coreNote")
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingClearCacheApp = null
                        runAction { controller.clearAppCacheAndData(target.packageName) }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PgDanger, contentColor = Color.White)
                ) {
                    Text("Borrar caché y datos")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingClearCacheApp = null }) {
                    Text("Cancelar")
                }
            }
        )
    }

    pendingUninstallApp?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingUninstallApp = null },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = null,
                    tint = PgDanger
                )
            },
            title = { Text("Desinstalar aplicación") },
            text = {
                val modeNote = if (isDeviceOwner) {
                    "Se desinstalará de forma directa mediante Device Owner."
                } else {
                    "Se abrirá el diálogo de desinstalación de Android."
                }
                val coreNote = if (target.isProtectedCore) "\n\nAdvertencia: es un paquete núcleo o el launcher principal." else ""
                Text("¿Desinstalar ${target.label} (${target.packageName})?\n\n$modeNote$coreNote")
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingUninstallApp = null
                        runAction { controller.uninstallApp(target.packageName) }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PgDanger, contentColor = Color.White),
                    modifier = Modifier.testTag("confirm_uninstall_button")
                ) {
                    Text("Desinstalar")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingUninstallApp = null }) {
                    Text("Cancelar")
                }
            }
        )
    }

    pendingBulkAction?.let { (message, execute) ->
        AlertDialog(
            onDismissRequest = { pendingBulkAction = null },
            title = { Text("Confirmar acción masiva") },
            text = { Text(message) },
            confirmButton = {
                Button(
                    onClick = {
                        pendingBulkAction = null
                        execute()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PgDanger, contentColor = Color.White)
                ) {
                    Text("Confirmar")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingBulkAction = null }) {
                    Text("Cancelar")
                }
            }
        )
    }
}
