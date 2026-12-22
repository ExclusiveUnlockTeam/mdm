package com.mdm.agent.ui.screens

import android.content.Intent
import android.graphics.Bitmap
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
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MoreVert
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
import com.mdm.agent.BuildConfig
import com.mdm.agent.R
import com.mdm.agent.api.models.LibraryItem
import com.mdm.agent.api.models.Policy
import com.mdm.agent.enrollment.EnrollmentRecord
import com.mdm.agent.ui.components.AppIconImage
import com.mdm.agent.ui.components.BrandClockHeroWidget
import com.mdm.agent.ui.components.BrandLauncherAppTile
import com.mdm.agent.ui.components.BrandLauncherDock
import com.mdm.agent.ui.components.BrandLauncherEntry
import com.mdm.agent.ui.components.EnrollmentCard
import com.mdm.agent.ui.theme.EuGradientBlue
import com.mdm.agent.ui.theme.EuGradientGreen
import com.mdm.agent.ui.theme.EuGradientTeal
import com.mdm.agent.ui.theme.JetBrainsMonoFamily
import com.mdm.agent.ui.theme.LocalBrandStyle
import com.mdm.agent.ui.theme.PgAccent
import com.mdm.agent.ui.theme.PgBg
import com.mdm.agent.ui.theme.PgLine
import com.mdm.agent.ui.theme.PgOnAccent
import com.mdm.agent.ui.theme.PgOnAccentMuted
import com.mdm.agent.ui.theme.PgSurface
import com.mdm.agent.ui.theme.PgWarn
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
    onOpenDashboard: (() -> Unit)? = null,
    onRequestExit: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val brandStyle = LocalBrandStyle.current

    Surface(
        color = Color.Transparent,
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.horizontalGradient(brandStyle.headerGradient))
            .windowInsetsPadding(WindowInsets.statusBars)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Image(
                painter = painterResource(id = R.drawable.exclusive_unlock_logo),
                contentDescription = "Exclusive Unlock",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .height(32.dp)
                    .width(96.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                val orgLabel = organizationName.ifBlank { "Exclusive Unlock" }
                Text(
                    text = orgLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = PgOnAccent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = BuildConfig.VERSION_NAME,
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
                    if (!kioskActive && onOpenDashboard != null) {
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
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(Brush.horizontalGradient(listOf(EuGradientGreen, EuGradientTeal, EuGradientBlue)))
        )
        }
    }
}

private enum class DashboardTab(
    val label: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector
) {
    HOME("Inicio", Icons.Rounded.Home),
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
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val controller = remember(context) { LocalPolicyController(context) }
    val brandStyle = LocalBrandStyle.current
    val visibleTabs = remember(isDeviceOwner) {
        if (isDeviceOwner) DashboardTab.entries else listOf(DashboardTab.HOME, DashboardTab.CONSOLE_ADB)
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
                                shape = RoundedCornerShape(brandStyle.cardCorner),
                                colors = CardDefaults.cardColors(containerColor = brandStyle.accentColor),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .widthIn(max = 640.dp)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .background(Brush.linearGradient(brandStyle.headerGradient))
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
                                                text = if (guardSnapshot.active) "VPN ${guardSnapshot.mode.label}" else "${brandStyle.uiName} · v${BuildConfig.VERSION_NAME}",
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
                            EnrollmentCard(
                                record = enrollmentRecord,
                                onEnrollmentChanged = onEnrollmentChanged,
                                modifier = Modifier.widthIn(max = 640.dp)
                            )
                        }

                        if (enrollmentRecord != null) {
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
                Column(modifier = Modifier.weight(1f)) {
                    CompactVpnDnsTopBar(controller = controller)
                    TabContent(Modifier.weight(1f))
                }
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                CompactVpnDnsTopBar(controller = controller)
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
    clockText: String = "",
    batteryPercent: Int? = null,
    organizationName: String = "",
    modifier: Modifier = Modifier
) {
    val brandStyle = LocalBrandStyle.current
    val effectiveClock = clockText.ifBlank {
        remember { SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date()) }
    }
    val useBrandWallpaper = backgroundBitmap == null &&
        (backgroundColor == Color(0xFF0E1620) || backgroundColor == Color(0xFF7E7F7B))
    val backgroundBrush = remember(brandStyle, backgroundColor, useBrandWallpaper) {
        if (useBrandWallpaper) {
            Brush.verticalGradient(brandStyle.wallpaperGradient)
        } else {
            Brush.verticalGradient(
                listOf(
                    backgroundColor,
                    Color(
                        red = (backgroundColor.red * 0.65f).coerceIn(0f, 1f),
                        green = (backgroundColor.green * 0.65f).coerceIn(0f, 1f),
                        blue = (backgroundColor.blue * 0.72f).coerceIn(0f, 1f),
                        alpha = 1f
                    )
                )
            )
        }
    }

    val entries = remember(items) {
        items.map { item ->
            BrandLauncherEntry(
                id = item.id,
                label = item.label,
                detail = item.detail,
                packageName = item.packageName,
                mimeType = item.mimeType,
                enabled = item.enabled,
                onClick = item.onClick
            )
        }
    }
    val showDock = entries.size > 4
    val dockEntries = if (showDock) entries.take(4) else emptyList()
    val gridEntries = if (showDock) entries.drop(4) else entries

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(backgroundBrush)
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        val columns = when {
            maxWidth >= 900.dp -> 6
            maxWidth >= 600.dp -> 5
            else -> brandStyle.defaultColumnsCompact
        }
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

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 6.dp)
        ) {
            BrandClockHeroWidget(
                brandStyle = brandStyle,
                clockText = effectiveClock,
                batteryPercent = batteryPercent,
                subtitle = organizationName.ifBlank { brandStyle.uiName }
            )

            if (entries.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.30f),
                        shape = RoundedCornerShape(brandStyle.cardCorner),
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
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    items(gridEntries, key = { it.id }) { entry ->
                        BrandLauncherAppTile(
                            entry = entry,
                            brandStyle = brandStyle,
                            iconSize = 58.dp,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                if (showDock) {
                    BrandLauncherDock(
                        dockEntries = dockEntries,
                        brandStyle = brandStyle
                    )
                }
            }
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
    val brandStyle = LocalBrandStyle.current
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
                shape = RoundedCornerShape(brandStyle.cardCorner),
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
                shape = RoundedCornerShape(brandStyle.cardCorner),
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
                        size = 46.dp,
                        shape = brandStyle.iconShape()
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
                        shape = RoundedCornerShape(brandStyle.controlCorner)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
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

