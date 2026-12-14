package com.mdm.agent.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shop
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mdm.agent.kiosk.CuratedLauncherApp
import com.mdm.agent.kiosk.CuratedLauncherCatalog
import com.mdm.agent.kiosk.DeviceBrandFamily
import com.mdm.agent.kiosk.InstalledLauncherCandidate
import com.mdm.agent.kiosk.LauncherAppCategory
import com.mdm.agent.kiosk.MultiBrandLauncherHelper
import com.mdm.agent.ui.components.AppIconImage
import com.mdm.agent.ui.theme.JetBrainsMonoFamily
import com.mdm.agent.ui.theme.PgAccent
import com.mdm.agent.ui.theme.PgAccentSoft
import com.mdm.agent.ui.theme.PgBg
import com.mdm.agent.ui.theme.PgLine
import com.mdm.agent.ui.theme.PgOk
import com.mdm.agent.ui.theme.PgOkSoft
import com.mdm.agent.ui.theme.PgOnAccent
import com.mdm.agent.ui.theme.PgSurface
import com.mdm.agent.ui.theme.PgWarn
import com.mdm.agent.ui.theme.PgWarnSoft
import com.mdm.agent.vpn.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun CuratedHomeLauncherScreen(
    apps: List<CuratedLauncherApp>,
    brandFamily: DeviceBrandFamily,
    isDefaultHome: Boolean,
    onLaunchApp: (CuratedLauncherApp) -> Unit,
    onSetDefaultHome: () -> Unit,
    onOpenConfig: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedCategory by remember { mutableStateOf<LauncherAppCategory?>(null) }

    BackHandler(enabled = true) {
        if (selectedCategory != null) {
            selectedCategory = null
        }
    }

    val availableCategories = remember(apps) {
        apps.map { it.category }.distinct().sortedBy { it.ordinal }
    }
    val effectiveCategory = if (selectedCategory in availableCategories) selectedCategory else null
    val visibleApps = remember(apps, effectiveCategory) {
        if (effectiveCategory == null) apps else apps.filter { it.category == effectiveCategory }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF0E1620), Color(0xFF0D284E), Color(0xFF0A3A82))
                )
            )
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        val columns = when {
            maxWidth >= 900.dp -> 6
            maxWidth >= 600.dp -> 5
            else -> 4
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 12.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    color = Color.White.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Home,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "${brandFamily.displayName} · ${apps.size} apps permitidas",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Surface(
                    color = Color.White.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable(onClick = onOpenConfig)
                        .testTag("curated_launcher_configure_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "Configurar Launcher",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Configurar",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White
                        )
                    }
                }
            }

            if (!isDefaultHome) {
                Surface(
                    color = Color(0xFFFEF0C7).copy(alpha = 0.96f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = PgWarn,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "MDM-EU aún no es tu launcher predeterminado",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color(0xFF542106)
                            )
                            Text(
                                text = brandFamily.oemLauncherNote,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF7A350E)
                            )
                        }
                        Button(
                            onClick = onSetDefaultHome,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = PgWarn),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("curated_launcher_set_default_banner_button")
                        ) {
                            Text("Fijar")
                        }
                    }
                }
            }

            if (availableCategories.size > 1) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        FilterChip(
                            selected = effectiveCategory == null,
                            onClick = { selectedCategory = null },
                            label = { Text("Todas (${apps.size})") },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = Color.White.copy(alpha = 0.12f),
                                labelColor = Color.White,
                                selectedContainerColor = Color.White,
                                selectedLabelColor = Color(0xFF0E1620)
                            )
                        )
                    }
                    items(availableCategories, key = { it.name }) { category ->
                        val count = apps.count { it.category == category }
                        FilterChip(
                            selected = effectiveCategory == category,
                            onClick = {
                                selectedCategory = if (effectiveCategory == category) null else category
                            },
                            label = { Text("${category.label} ($count)") },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = Color.White.copy(alpha = 0.12f),
                                labelColor = Color.White,
                                selectedContainerColor = Color.White,
                                selectedLabelColor = Color(0xFF0E1620)
                            )
                        )
                    }
                }
            } else {
                Spacer(modifier = Modifier.height(6.dp))
            }

            if (visibleApps.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.36f),
                        shape = RoundedCornerShape(22.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                        modifier = Modifier.widthIn(max = 460.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Apps,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = "Sin aplicaciones habilitadas visibles",
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "Solo se permiten WhatsApp, Apps de bancos, Play Store, Facebook o apps agregadas manualmente. Si un banco no aparece, agrégalo desde Configuración.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.85f),
                                textAlign = TextAlign.Center
                            )
                            Button(
                                onClick = onOpenConfig,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("curated_launcher_empty_config_button")
                            ) {
                                Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Configurar Launcher")
                            }
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(visibleApps, key = { it.packageName }) { app ->
                        Surface(
                            color = Color.White.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(18.dp),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .clickable { onLaunchApp(app) }
                                .testTag("launcher_app_${app.packageName}")
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                AppIconImage(
                                    packageName = app.packageName,
                                    contentDescription = app.label,
                                    size = 56.dp
                                )
                                Text(
                                    text = app.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center
                                )
                                Surface(
                                    color = categoryBadgeColor(app.category).copy(alpha = 0.25f),
                                    shape = RoundedCornerShape(999.dp)
                                ) {
                                    Text(
                                        text = app.category.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White,
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LauncherConfigSubScreen(
    isDefaultHome: Boolean,
    brandFamily: DeviceBrandFamily,
    onSetDefaultHome: () -> Unit,
    onOpenHomeSettings: () -> Unit,
    onConfigChanged: () -> Unit,
    onOpenLauncherNow: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val prefs = remember(context) { Prefs(context) }

    var launcherEnabled by remember { mutableStateOf(prefs.curatedLauncherEnabled) }
    var allowWhatsapp by remember { mutableStateOf(prefs.launcherAllowWhatsapp) }
    var allowBanks by remember { mutableStateOf(prefs.launcherAllowBanks) }
    var allowPlayStore by remember { mutableStateOf(prefs.launcherAllowPlayStore) }
    var allowFacebook by remember { mutableStateOf(prefs.launcherAllowFacebook) }
    var extraPackages by remember { mutableStateOf(prefs.launcherExtraPackages()) }
    var excludedPackages by remember { mutableStateOf(prefs.launcherExcludedPackages()) }
    var searchManualQuery by remember { mutableStateOf("") }
    var showManualPicker by remember { mutableStateOf(false) }

    var installedCandidates by remember { mutableStateOf<List<InstalledLauncherCandidate>>(emptyList()) }
    LaunchedEffect(Unit) {
        installedCandidates = withContext(Dispatchers.IO) {
            MultiBrandLauncherHelper.loadInstalledLaunchableApps(context)
        }
    }

    val currentConfig = remember(
        launcherEnabled,
        allowWhatsapp,
        allowBanks,
        allowPlayStore,
        allowFacebook,
        extraPackages,
        excludedPackages
    ) {
        com.mdm.agent.kiosk.CuratedLauncherConfig(
            enabled = launcherEnabled,
            allowWhatsapp = allowWhatsapp,
            allowBanks = allowBanks,
            allowPlayStore = allowPlayStore,
            allowFacebook = allowFacebook,
            extraPackages = extraPackages,
            excludedPackages = excludedPackages
        )
    }

    val allowedApps = remember(installedCandidates, currentConfig) {
        CuratedLauncherCatalog.filterAllowedApps(
            candidates = installedCandidates,
            config = currentConfig,
            ownPackageName = context.packageName
        )
    }

    val allowedPkgSet = remember(allowedApps) { allowedApps.map { it.packageName }.toSet() }
    val manualPickCandidates = remember(installedCandidates, allowedPkgSet, searchManualQuery) {
        val q = searchManualQuery.trim().lowercase()
        installedCandidates
            .filter { it.packageName !in allowedPkgSet }
            .filter {
                q.isEmpty() || it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q)
            }
    }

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
                        .testTag("launcher_config_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Volver"
                    )
                }
                Text(
                    text = "Launcher Multimarcas",
                    style = MaterialTheme.typography.titleMedium
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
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
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                color = if (launcherEnabled) PgOkSoft else PgAccentSoft,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.size(46.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Home,
                                        contentDescription = null,
                                        tint = if (launcherEnabled) PgOk else PgAccent
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Modo Launcher Restringido",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = "Muestra únicamente WhatsApp, Bancos, Play Store y Facebook en la pantalla de inicio.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = launcherEnabled,
                                onCheckedChange = { checked ->
                                    launcherEnabled = checked
                                    prefs.curatedLauncherEnabled = checked
                                    onConfigChanged()
                                },
                                modifier = Modifier.testTag("launcher_enable_switch")
                            )
                        }

                        Surface(
                            color = if (isDefaultHome) PgOkSoft else PgWarnSoft,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PhoneAndroid,
                                        contentDescription = null,
                                        tint = if (isDefaultHome) PgOk else PgWarn,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = brandFamily.displayName,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (isDefaultHome) PgOk else PgWarn
                                    )
                                }
                                Text(
                                    text = if (isDefaultHome) {
                                        "MDM-EU ya está fijado como pantalla de inicio predeterminada en este equipo."
                                    } else {
                                        brandFamily.oemLauncherNote
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = onSetDefaultHome,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("launcher_set_default_button")
                            ) {
                                Icon(
                                    imageVector = if (isDefaultHome) Icons.Rounded.CheckCircle else Icons.Rounded.Home,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (isDefaultHome) "Inicio activo" else "Fijar Inicio")
                            }

                            OutlinedButton(
                                onClick = onOpenHomeSettings,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("launcher_open_home_settings_button")
                            ) {
                                Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Ajustes OEM")
                            }
                        }

                        if (launcherEnabled) {
                            OutlinedButton(
                                onClick = onOpenLauncherNow,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .testTag("launcher_preview_button")
                            ) {
                                Icon(Icons.Rounded.Apps, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Ir a la pantalla del Launcher ahora")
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
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Categorías habilitadas", style = MaterialTheme.typography.titleMedium)

                        CategoryToggleRow(
                            icon = Icons.Rounded.Chat,
                            title = "WhatsApp",
                            subtitle = "WhatsApp y WhatsApp Business",
                            checked = allowWhatsapp,
                            testTag = "launcher_cat_whatsapp",
                            onCheckedChange = {
                                allowWhatsapp = it
                                prefs.launcherAllowWhatsapp = it
                                onConfigChanged()
                            }
                        )
                        CategoryToggleRow(
                            icon = Icons.Rounded.AccountBalance,
                            title = "Apps de bancos",
                            subtitle = "Detección automática de banca móvil y billeteras",
                            checked = allowBanks,
                            testTag = "launcher_cat_banks",
                            onCheckedChange = {
                                allowBanks = it
                                prefs.launcherAllowBanks = it
                                onConfigChanged()
                            }
                        )
                        CategoryToggleRow(
                            icon = Icons.Rounded.Shop,
                            title = "Play Store",
                            subtitle = "Google Play Store (com.android.vending)",
                            checked = allowPlayStore,
                            testTag = "launcher_cat_play_store",
                            onCheckedChange = {
                                allowPlayStore = it
                                prefs.launcherAllowPlayStore = it
                                onConfigChanged()
                            }
                        )
                        CategoryToggleRow(
                            icon = Icons.Rounded.ThumbUp,
                            title = "Facebook",
                            subtitle = "Facebook y Facebook Lite",
                            checked = allowFacebook,
                            testTag = "launcher_cat_facebook",
                            onCheckedChange = {
                                allowFacebook = it
                                prefs.launcherAllowFacebook = it
                                onConfigChanged()
                            }
                        )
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
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Apps permitidas en este equipo (${allowedApps.size})",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = "Solo estas apps aparecerán en el Launcher.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(
                                onClick = { showManualPicker = !showManualPicker },
                                modifier = Modifier.testTag("launcher_toggle_manual_picker")
                            ) {
                                Icon(
                                    imageVector = if (showManualPicker) Icons.Rounded.Close else Icons.Rounded.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(if (showManualPicker) "Cerrar" else "Agregar app")
                            }
                        }

                        if (allowedApps.isEmpty()) {
                            Text(
                                text = "No se encontraron apps instaladas para las categorías activas.",
                                style = MaterialTheme.typography.bodySmall,
                                color = PgWarn
                            )
                        } else {
                            allowedApps.forEach { app ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    AppIconImage(
                                        packageName = app.packageName,
                                        contentDescription = app.label,
                                        size = 40.dp
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = app.label,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${app.category.label} · ${app.packageName}",
                                            fontFamily = JetBrainsMonoFamily,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            if (app.packageName in extraPackages) {
                                                prefs.setLauncherExtraPackage(app.packageName, false)
                                                extraPackages = prefs.launcherExtraPackages()
                                            }
                                            if (app.category != LauncherAppCategory.CUSTOM) {
                                                prefs.setLauncherExcludedPackage(app.packageName, true)
                                                excludedPackages = prefs.launcherExcludedPackages()
                                            }
                                            onConfigChanged()
                                        },
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Quitar ${app.label}",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }

                        if (excludedPackages.isNotEmpty()) {
                            TextButton(
                                onClick = {
                                    excludedPackages.forEach { prefs.setLauncherExcludedPackage(it, false) }
                                    excludedPackages = emptySet()
                                    onConfigChanged()
                                }
                            ) {
                                Text("Restaurar ${excludedPackages.size} apps excluidas")
                            }
                        }
                    }
                }
            }

            if (showManualPicker) {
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
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Agregar banco o app adicional", style = MaterialTheme.typography.titleMedium)
                            OutlinedTextField(
                                value = searchManualQuery,
                                onValueChange = { searchManualQuery = it },
                                label = { Text("Buscar aplicación instalada") },
                                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("launcher_manual_search_input")
                            )

                            manualPickCandidates.take(25).forEach { candidate ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    AppIconImage(
                                        packageName = candidate.packageName,
                                        contentDescription = candidate.label,
                                        size = 38.dp
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = candidate.label,
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = candidate.packageName,
                                            fontFamily = JetBrainsMonoFamily,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            prefs.setLauncherExcludedPackage(candidate.packageName, false)
                                            prefs.setLauncherExtraPackage(candidate.packageName, true)
                                            excludedPackages = prefs.launcherExcludedPackages()
                                            extraPackages = prefs.launcherExtraPackages()
                                            onConfigChanged()
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("launcher_extra_add_${candidate.packageName}")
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
    }
}

@Composable
private fun CategoryToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            color = if (checked) PgAccentSoft else PgBg,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.size(40.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (checked) PgAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

private fun categoryBadgeColor(category: LauncherAppCategory): Color = when (category) {
    LauncherAppCategory.WHATSAPP -> Color(0xFF16A34A)
    LauncherAppCategory.BANKING -> Color(0xFF0EA5E9)
    LauncherAppCategory.PLAY_STORE -> Color(0xFFF59E0B)
    LauncherAppCategory.FACEBOOK -> Color(0xFF3B82F6)
    LauncherAppCategory.CUSTOM -> Color(0xFF64748B)
}
