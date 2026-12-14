package com.mdm.agent.ui.screens

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Switch
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mdm.agent.admin.LocalPolicyController
import com.mdm.agent.vpn.GuardState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.mdm.agent.BuildConfig
import com.mdm.agent.R
import com.mdm.agent.api.models.LibraryItem
import com.mdm.agent.api.models.Policy
import com.mdm.agent.enrollment.EnrollmentRecord
import com.mdm.agent.ui.components.AppIconImage
import com.mdm.agent.ui.components.EnrollmentCard
import com.mdm.agent.ui.theme.JetBrainsMonoFamily
import com.mdm.agent.ui.theme.PgAccent
import com.mdm.agent.ui.theme.PgAccentSoft
import com.mdm.agent.ui.theme.PgBg
import com.mdm.agent.ui.theme.PgLine
import com.mdm.agent.ui.theme.PgOk
import com.mdm.agent.ui.theme.PgOkSoft
import com.mdm.agent.ui.theme.PgOnAccent
import com.mdm.agent.ui.theme.PgOnAccentMuted
import com.mdm.agent.ui.theme.PgSurface
import com.mdm.agent.ui.theme.PgWarn
import com.mdm.agent.ui.theme.PgWarnSoft
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class KioskLauncherItem(
    val id: String,
    val label: String,
    val detail: String?,
    val packageName: String?,
    val mimeType: String?,
    val enabled: Boolean,
    val onClick: () -> Unit
)

data class KioskAppEntry(
    val packageName: String,
    val label: String,
    val launchable: Boolean,
    val canClose: Boolean
)

@Composable
fun KioskTopHeader(
    organizationName: String,
    clockText: String,
    batteryPercent: Int?,
    isSyncing: Boolean,
    hasEnrollment: Boolean,
    kioskActive: Boolean,
    onWifiClick: () -> Unit,
    onSyncClick: () -> Unit,
    onOpenMaintenance: () -> Unit,
    onOpenAppsFirewall: () -> Unit,
    onOpenConsoleAdb: () -> Unit = {},
    onOpenLauncherConfig: () -> Unit = {},
    onOpenDashboard: (() -> Unit)? = null,
    onRequestExit: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        color = Color.Transparent,
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.horizontalGradient(
                    listOf(Color(0xFF0E1620), Color(0xFF0A3A82))
                )
            )
            .windowInsetsPadding(WindowInsets.statusBars)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = Color.White.copy(alpha = 0.14f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.size(36.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_mymdm_logo),
                        contentDescription = "Logo MDM-EU",
                        tint = PgOnAccent,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "MDM-EU",
                    style = MaterialTheme.typography.titleMedium,
                    color = PgOnAccent,
                    maxLines = 1
                )
                val orgLabel = organizationName.ifBlank { "Sin organización" }
                Text(
                    text = "${BuildConfig.VERSION_NAME} · $orgLabel",
                    style = MaterialTheme.typography.labelSmall,
                    color = PgOnAccentMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Surface(
                color = Color.White.copy(alpha = 0.12f),
                shape = RoundedCornerShape(999.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = clockText,
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.labelMedium,
                        color = PgOnAccent
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.Rounded.BatteryStd,
                        contentDescription = "Batería",
                        tint = PgOnAccent,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    Text(
                        text = batteryPercent?.let { "$it%" } ?: "—%",
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = PgOnAccent
                    )
                }
            }

            IconButton(
                onClick = onWifiClick,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("header_wifi_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Wifi,
                    contentDescription = "Configurar Wi-Fi",
                    tint = PgOnAccent
                )
            }

            if (hasEnrollment) {
                IconButton(
                    onClick = onSyncClick,
                    enabled = !isSyncing,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("header_sync_button")
                ) {
                    if (isSyncing) {
                        CircularProgressIndicator(
                            color = PgOnAccent,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Sync,
                            contentDescription = "Sincronizar con el servidor",
                            tint = PgOnAccent
                        )
                    }
                }
            }

            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("header_settings_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "Opciones MDM-EU",
                        tint = PgOnAccent
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Información y mantenimiento") },
                        leadingIcon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onOpenMaintenance()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Sección Apps") },
                        leadingIcon = { Icon(Icons.Rounded.Apps, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onOpenAppsFirewall()
                        },
                        modifier = Modifier.testTag("menu_apps_section_item")
                    )
                    DropdownMenuItem(
                        text = { Text("Console ADB") },
                        leadingIcon = { Icon(Icons.Rounded.Terminal, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onOpenConsoleAdb()
                        },
                        modifier = Modifier.testTag("menu_console_adb_item")
                    )
                    if (!kioskActive) {
                        DropdownMenuItem(
                            text = { Text("Configurar Launcher") },
                            leadingIcon = { Icon(Icons.Rounded.Tune, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onOpenLauncherConfig()
                            },
                            modifier = Modifier.testTag("menu_launcher_config_item")
                        )
                        if (onOpenDashboard != null) {
                            DropdownMenuItem(
                                text = { Text("Panel MDM-EU") },
                                leadingIcon = { Icon(Icons.Rounded.Home, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onOpenDashboard()
                                },
                                modifier = Modifier.testTag("menu_dashboard_item")
                            )
                        }
                    }
                    if (kioskActive) {
                        DropdownMenuItem(
                            text = { Text("Salir del modo kiosco") },
                            leadingIcon = { Icon(Icons.Rounded.Security, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onRequestExit()
                            }
                        )
                    }
                }
            }
        }
    }
}

private enum class DashboardTab(
    val label: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector
) {
    HOME("Inicio", Icons.Rounded.Home),
    VPN_DNS("VPN / DNS", Icons.Rounded.Dns),
    RESTRICTIONS("Restricciones", Icons.Rounded.Security),
    CONSOLE_ADB("Console ADB", Icons.Rounded.Terminal)
}

@Composable
fun AgentDashboardScreen(
    isDeviceOwner: Boolean,
    enrollmentRecord: EnrollmentRecord?,
    policy: Policy?,
    statusTitle: String,
    statusSubtitle: String,
    isSyncing: Boolean,
    onEnrollmentChanged: () -> Unit,
    onSyncNow: () -> Unit,
    onOpenLauncherConfig: () -> Unit = {},
    onToggleCuratedLauncher: (Boolean) -> Unit = {},
    onSetDefaultHome: () -> Unit = {},
    curatedLauncherEnabled: Boolean = false,
    isDefaultHome: Boolean = false,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val controller = remember(context) { LocalPolicyController(context) }
    val visibleTabs = remember(isDeviceOwner) {
        if (isDeviceOwner) DashboardTab.entries else listOf(DashboardTab.HOME, DashboardTab.VPN_DNS, DashboardTab.CONSOLE_ADB)
    }
    var selectedTab by remember { mutableStateOf(DashboardTab.HOME) }
    val activeTab = if (selectedTab in visibleTabs) selectedTab else DashboardTab.HOME
    val guardSnapshot by GuardState.snapshot.collectAsStateWithLifecycle()

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(PgBg)
    ) {
        val useRail = maxWidth >= 700.dp

        @Composable
        fun TabContent(contentModifier: Modifier) {
            when (activeTab) {
                DashboardTab.HOME -> {
                    LazyColumn(
                        modifier = contentModifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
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
                                                listOf(Color(0xFF0A58CA), Color(0xFF063278))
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
                                                text = statusTitle,
                                                style = MaterialTheme.typography.titleLarge,
                                                color = PgOnAccent
                                            )
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Text(
                                                text = statusSubtitle,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = PgOnAccentMuted
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.Rounded.Shield,
                                            contentDescription = null,
                                            tint = PgOnAccent,
                                            modifier = Modifier.size(30.dp)
                                        )
                                    }

                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Surface(
                                            color = Color.White.copy(alpha = 0.18f),
                                            shape = RoundedCornerShape(999.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(
                                                    imageVector = if (isDeviceOwner) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                                                    contentDescription = null,
                                                    tint = PgOnAccent,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text(
                                                    text = if (isDeviceOwner) "Device Owner activo" else "Modo Sin Admin",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = PgOnAccent
                                                )
                                            }
                                        }

                                        Surface(
                                            color = Color.White.copy(alpha = 0.14f),
                                            shape = RoundedCornerShape(999.dp)
                                        ) {
                                            Text(
                                                text = if (guardSnapshot.active) "VPN ${guardSnapshot.mode.label}" else "v${BuildConfig.VERSION_NAME}",
                                                fontFamily = JetBrainsMonoFamily,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = PgOnAccent,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        item {
                            val brandFamily = remember { com.mdm.agent.kiosk.MultiBrandLauncherHelper.currentBrandFamily() }
                            Card(
                                shape = RoundedCornerShape(18.dp),
                                colors = CardDefaults.cardColors(containerColor = PgSurface),
                                border = BorderStroke(1.dp, PgLine),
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
                                            color = if (curatedLauncherEnabled) PgOkSoft else PgAccentSoft,
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.size(42.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Home,
                                                    contentDescription = null,
                                                    tint = if (curatedLauncherEnabled) PgOk else PgAccent
                                                )
                                            }
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Launcher Multimarcas", style = MaterialTheme.typography.titleMedium)
                                            Text(
                                                text = "${brandFamily.displayName} · Solo WhatsApp, Bancos, Play Store y Facebook",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Switch(
                                            checked = curatedLauncherEnabled,
                                            onCheckedChange = onToggleCuratedLauncher,
                                            modifier = Modifier.testTag("dashboard_launcher_switch")
                                        )
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedButton(
                                            onClick = onOpenLauncherConfig,
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .minimumInteractiveComponentSize()
                                                .testTag("dashboard_open_launcher_config_button")
                                        ) {
                                            Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Configurar")
                                        }
                                        Button(
                                            onClick = onSetDefaultHome,
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .minimumInteractiveComponentSize()
                                                .testTag("dashboard_set_default_launcher_button")
                                        ) {
                                            Icon(
                                                imageVector = if (isDefaultHome) Icons.Rounded.CheckCircle else Icons.Rounded.Home,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(if (isDefaultHome) "Inicio activo" else "Fijar Inicio")
                                        }
                                    }
                                }
                            }
                        }

                        item {
                            EnrollmentCard(
                                record = enrollmentRecord,
                                onEnrollmentChanged = onEnrollmentChanged,
                                modifier = Modifier.widthIn(max = 640.dp)
                            )
                        }

                        if (enrollmentRecord != null) {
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
                                        modifier = Modifier.padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Text("Estado de Sincronización", style = MaterialTheme.typography.titleMedium)
                                        val syncText = if (enrollmentRecord.lastSyncMs > 0L) {
                                            SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault())
                                                .format(Date(enrollmentRecord.lastSyncMs))
                                        } else {
                                            "Nunca sincronizado"
                                        }
                                        Text(
                                            text = "Modo kiosco: ${if (policy?.kioskEnabled == true) policy.kioskType else "Desactivado"} · Última sync: $syncText",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Button(
                                            onClick = onSyncNow,
                                            enabled = !isSyncing,
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(48.dp)
                                                .testTag("dashboard_sync_button")
                                        ) {
                                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(if (isSyncing) "Sincronizando…" else "Sincronizar")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                DashboardTab.VPN_DNS -> VpnDnsTab(controller = controller, modifier = contentModifier)
                DashboardTab.RESTRICTIONS -> RestrictionsTab(controller = controller, modifier = contentModifier)
                DashboardTab.CONSOLE_ADB -> ConsoleAdbTab(isDeviceOwner = isDeviceOwner, modifier = contentModifier)
            }
        }

        if (useRail) {
            Row(modifier = Modifier.fillMaxSize()) {
                NavigationRail(
                    containerColor = PgSurface,
                    modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                ) {
                    visibleTabs.forEach { tab ->
                        NavigationRailItem(
                            selected = activeTab == tab,
                            onClick = { selectedTab = tab },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = {
                                Text(
                                    text = tab.label,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            modifier = Modifier.testTag("nav_tab_${tab.name}")
                        )
                    }
                }
                TabContent(Modifier.weight(1f))
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                TabContent(Modifier.weight(1f))
                NavigationBar(
                    containerColor = PgSurface,
                    windowInsets = WindowInsets.navigationBars
                ) {
                    visibleTabs.forEach { tab ->
                        NavigationBarItem(
                            selected = activeTab == tab,
                            onClick = { selectedTab = tab },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = {
                                Text(
                                    text = tab.label,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            modifier = Modifier.testTag("nav_tab_${tab.name}")
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun KioskLauncherScreen(
    backgroundColor: Color,
    backgroundBitmap: Bitmap?,
    items: List<KioskLauncherItem>,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(backgroundColor)
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        if (backgroundBitmap != null) {
            Image(
                bitmap = backgroundBitmap.asImageBitmap(),
                contentDescription = "Fondo del launcher",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.24f))
            )
        }

        if (items.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    color = Color.Black.copy(alpha = 0.35f),
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f))
                ) {
                    Text(
                        text = "No hay aplicaciones o archivos disponibles en este kiosco.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(24.dp)
                    )
                }
            }
        } else {
            val columns = when {
                maxWidth >= 900.dp -> 6
                maxWidth >= 600.dp -> 5
                else -> 4
            }
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(items, key = { it.id }) { entry ->
                    Surface(
                        color = Color.White.copy(alpha = if (entry.enabled) 0.16f else 0.09f),
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .alpha(if (entry.enabled) 1f else 0.6f)
                            .clip(RoundedCornerShape(18.dp))
                            .clickable(enabled = entry.enabled) { entry.onClick() }
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (entry.packageName != null) {
                                AppIconImage(
                                    packageName = entry.packageName,
                                    contentDescription = entry.label,
                                    size = 56.dp
                                )
                            } else {
                                FileMimeIconBadge(mimeType = entry.mimeType.orEmpty())
                            }
                            Text(
                                text = entry.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                            if (entry.detail != null) {
                                Text(
                                    text = entry.detail,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.85f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center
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
private fun FileMimeIconBadge(mimeType: String) {
    val (icon, color) = when {
        mimeType == "application/pdf" -> Icons.Rounded.PictureAsPdf to Color(0xFFEF5350)
        mimeType.startsWith("image/") -> Icons.Rounded.Image to Color(0xFF42A5F5)
        mimeType.startsWith("video/") -> Icons.Rounded.VideoFile to Color(0xFFAB47BC)
        mimeType.startsWith("audio/") -> Icons.Rounded.AudioFile to Color(0xFF66BB6A)
        mimeType in setOf(
            "application/zip",
            "application/x-7z-compressed",
            "application/x-rar-compressed",
            "application/gzip"
        ) -> Icons.Rounded.FolderZip to Color(0xFFFFB74D)
        else -> Icons.Rounded.Description to Color(0xFF90CAF9)
    }
    Surface(
        color = color.copy(alpha = 0.18f),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.size(56.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(30.dp)
            )
        }
    }
}

@Composable
fun KioskAppsListScreen(
    singleAppMode: Boolean,
    apps: List<KioskAppEntry>,
    onLaunchApp: (String) -> Unit,
    onCloseApp: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(PgBg)
            .windowInsetsPadding(WindowInsets.navigationBars),
        contentPadding = PaddingValues(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = PgSurface),
                border = BorderStroke(1.dp, PgLine),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = if (singleAppMode) "Aplicación única" else "Aplicaciones autorizadas",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = if (singleAppMode) {
                            "Inicio vuelve a la aplicación asignada. Usa el menú superior para mantenimiento o salida."
                        } else {
                            "Selecciona una aplicación autorizada para abrirla en el espacio de trabajo gestionado."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        items(apps, key = { it.packageName }) { app ->
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = PgSurface),
                border = BorderStroke(1.dp, PgLine),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AppIconImage(
                        packageName = app.packageName,
                        contentDescription = app.label,
                        size = 46.dp
                    )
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
                        if (!app.launchable) {
                            Text(
                                text = "No instalada o no disponible",
                                style = MaterialTheme.typography.labelSmall,
                                color = PgWarn
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = { onLaunchApp(app.packageName) },
                        enabled = app.launchable,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Abrir")
                    }
                }
            }
        }
    }
}

@Composable
fun AppsFirewallSubScreen(
    controller: LocalPolicyController,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(PgBg)
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        Surface(
            color = PgSurface,
            border = BorderStroke(1.dp, PgLine),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("apps_section_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Volver"
                    )
                }
                Text(
                    text = "Sección Apps",
                    style = MaterialTheme.typography.titleMedium
                )
            }
        }
        AppNetworkFirewallTab(
            controller = controller,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
fun ConsoleAdbSubScreen(
    isDeviceOwner: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(PgBg)
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        Surface(
            color = PgSurface,
            border = BorderStroke(1.dp, PgLine),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("console_adb_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Volver"
                    )
                }
                Text(
                    text = "Console ADB",
                    style = MaterialTheme.typography.titleMedium
                )
            }
        }
        ConsoleAdbTab(
            isDeviceOwner = isDeviceOwner,
            modifier = Modifier.weight(1f)
        )
    }
}

