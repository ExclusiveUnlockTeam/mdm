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
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CellTower
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.SignalWifiOff
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mdm.agent.admin.BlacklistAction
import com.mdm.agent.admin.LocalPolicyController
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
import com.mdm.agent.ui.theme.PgOnAccent
import com.mdm.agent.ui.theme.PgOnAccentMuted
import com.mdm.agent.ui.theme.PgSurface
import com.mdm.agent.vpn.GuardState
import com.mdm.agent.vpn.MdmVpnService
import com.mdm.agent.vpn.VpnMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppNetworkFirewallTab(
    controller: LocalPolicyController,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val guardSnapshot by GuardState.snapshot.collectAsStateWithLifecycle()
    val isDeviceOwner = controller.isDeviceOwner()

    var query by remember { mutableStateOf("") }
    var manualPkgInput by remember { mutableStateOf("") }
    var filterIndex by remember { mutableIntStateOf(0) }
    var apps by remember { mutableStateOf<List<ManagedAppRule>>(emptyList()) }
    var manualPkgs by remember { mutableStateOf(controller.prefs.manualBlacklistPackages().sorted()) }
    var refreshTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(refreshTick) {
        apps = withContext(Dispatchers.IO) { controller.loadInstalledApps() }
        manualPkgs = controller.prefs.manualBlacklistPackages().sorted()
    }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            MdmVpnService.startOrRebuild(context)
        } else {
            Toast.makeText(context, "Permiso VPN requerido para cortar Wi-Fi/Datos sin Admin", Toast.LENGTH_SHORT).show()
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

    val wifiBlockedCount = apps.count { it.blockWifi }
    val mobileBlockedCount = apps.count { it.blockMobile }
    val blacklistCount = apps.count { it.isBlocked } + manualPkgs.size

    val filtered = remember(apps, query, filterIndex) {
        apps.filter { app ->
            val matchesQuery = query.isBlank() ||
                app.label.contains(query, ignoreCase = true) ||
                app.packageName.contains(query, ignoreCase = true)
            val matchesFilter = when (filterIndex) {
                1 -> app.blockWifi
                2 -> app.blockMobile
                3 -> app.isBlocked
                4 -> app.isSystemApp
                else -> true
            }
            matchesQuery && matchesFilter
        }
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
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFF9E1C13), Color(0xFF6B100A))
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
                                text = "Firewall Wi-Fi / Datos & Blacklist",
                                style = MaterialTheme.typography.titleLarge,
                                color = PgOnAccent
                            )
                            Text(
                                text = "$wifiBlockedCount sin Wi-Fi · $mobileBlockedCount sin Datos · $blacklistCount en Blacklist",
                                style = MaterialTheme.typography.bodySmall,
                                color = PgOnAccentMuted
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.Block,
                            contentDescription = null,
                            tint = PgOnAccent,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Text(
                        text = "Quita el acceso a Wi-Fi o Datos móviles a cualquier app mediante VPN local (sin necesidad de Admin/Device Owner).",
                        style = MaterialTheme.typography.bodySmall,
                        color = PgOnAccentMuted
                    )

                    val firewallActive = guardSnapshot.active && guardSnapshot.mode == VpnMode.APP_FIREWALL
                    if (!firewallActive) {
                        Button(
                            onClick = { activateFirewallVpn() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = PgSurface,
                                contentColor = PgDanger
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .testTag("activate_app_firewall_button")
                        ) {
                            Text("Activar Firewall de Red (Sin Admin)")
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
                    Text("Añadir paquete a Blacklist manualmente", style = MaterialTheme.typography.titleMedium)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = manualPkgInput,
                            onValueChange = { manualPkgInput = it },
                            placeholder = { Text("com.ejemplo.app") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("manual_blacklist_input")
                        )
                        Button(
                            onClick = {
                                val pkg = manualPkgInput.trim()
                                if (pkg.contains(".")) {
                                    controller.prefs.addManualBlacklistPackage(pkg)
                                    val (_, msg) = controller.syncManualBlacklist()
                                    manualPkgInput = ""
                                    refreshTick++
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(context, "Ingresa un Package ID válido", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier
                                .height(54.dp)
                                .testTag("add_manual_blacklist_button")
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = "Añadir")
                        }
                    }

                    if (manualPkgs.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            manualPkgs.forEach { pkg ->
                                InputChip(
                                    selected = true,
                                    onClick = {
                                        controller.prefs.removeManualBlacklistPackage(pkg)
                                        refreshTick++
                                    },
                                    label = {
                                        Text(
                                            text = pkg,
                                            fontFamily = JetBrainsMonoFamily,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    },
                                    trailingIcon = {
                                        Icon(Icons.Rounded.Close, contentDescription = "Quitar", modifier = Modifier.size(16.dp))
                                    }
                                )
                            }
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
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Buscar app instalada o package…") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_apps_search")
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val labels = listOf("Todas", "Sin Wi-Fi", "Sin Datos", "Blacklist", "Sistema")
                    items(labels.size) { idx ->
                        FilterChip(
                            selected = filterIndex == idx,
                            onClick = { filterIndex = idx },
                            label = { Text(labels[idx]) }
                        )
                    }
                }
            }
        }

        items(filtered, key = { it.packageName }) { app ->
            AppNetworkRuleCard(
                app = app,
                isDeviceOwner = isDeviceOwner,
                onToggleWifi = { blockWifi ->
                    controller.setAppNetworkRule(app.packageName, blockWifi, app.blockMobile)
                    if (blockWifi && !(guardSnapshot.active && guardSnapshot.mode == VpnMode.APP_FIREWALL)) {
                        activateFirewallVpn()
                    }
                    refreshTick++
                },
                onToggleMobile = { blockMobile ->
                    controller.setAppNetworkRule(app.packageName, app.blockWifi, blockMobile)
                    if (blockMobile && !(guardSnapshot.active && guardSnapshot.mode == VpnMode.APP_FIREWALL)) {
                        activateFirewallVpn()
                    }
                    refreshTick++
                },
                onBlacklistActionChange = { action ->
                    val (_, msg) = controller.setAppBlacklistAction(app.packageName, action)
                    refreshTick++
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
            )
        }
    }
}

@Composable
private fun AppNetworkRuleCard(
    app: ManagedAppRule,
    isDeviceOwner: Boolean,
    onToggleWifi: (Boolean) -> Unit,
    onToggleMobile: (Boolean) -> Unit,
    onBlacklistActionChange: (BlacklistAction) -> Unit
) {
    val borderColor = if (app.hasNetworkBlock || app.isBlocked) PgDanger.copy(alpha = 0.35f) else PgLine
    Card(
        colors = CardDefaults.cardColors(containerColor = PgSurface),
        border = BorderStroke(1.dp, borderColor),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 640.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIconImage(packageName = app.packageName, contentDescription = app.label, size = 42.dp)
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = app.label,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = app.packageName,
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = app.blockWifi,
                    onClick = { onToggleWifi(!app.blockWifi) },
                    leadingIcon = {
                        Icon(
                            imageVector = if (app.blockWifi) Icons.Rounded.SignalWifiOff else Icons.Rounded.Wifi,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = { Text(if (app.blockWifi) "Wi-Fi Bloqueado" else "Wi-Fi Permitido") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = PgDangerSoft,
                        selectedLabelColor = PgDanger,
                        selectedLeadingIconColor = PgDanger
                    ),
                    modifier = Modifier.weight(1f)
                )
                FilterChip(
                    selected = app.blockMobile,
                    onClick = { onToggleMobile(!app.blockMobile) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.CellTower,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = { Text(if (app.blockMobile) "Datos Bloqueados" else "Datos Permitidos") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = PgDangerSoft,
                        selectedLabelColor = PgDanger,
                        selectedLeadingIconColor = PgDanger
                    ),
                    modifier = Modifier.weight(1f)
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
                            selected = app.blacklistAction == action,
                            onClick = { onBlacklistActionChange(action) },
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = options.size),
                            colors = SegmentedButtonDefaults.colors(
                                activeContainerColor = if (action == BlacklistAction.NONE) PgAccentSoft else PgDangerSoft,
                                activeContentColor = if (action == BlacklistAction.NONE) PgAccent else PgDanger
                            )
                        ) {
                            Text(title, maxLines = 1)
                        }
                    }
                }
            } else {
                Text(
                    text = "Corte de Wi-Fi y Datos activo vía VPN local sin permisos de Admin.",
                    style = MaterialTheme.typography.labelSmall,
                    color = PgOk
                )
            }
        }
    }
}
