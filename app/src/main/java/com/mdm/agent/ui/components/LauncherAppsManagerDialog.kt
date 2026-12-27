package com.mdm.agent.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mdm.agent.kiosk.CuratedLauncherCatalog
import com.mdm.agent.kiosk.InstalledLauncherCandidate
import com.mdm.agent.kiosk.LauncherAppCategory
import com.mdm.agent.kiosk.MultiBrandLauncherHelper
import com.mdm.agent.ui.theme.PgAccent
import com.mdm.agent.ui.theme.PgAccentSoft
import com.mdm.agent.ui.theme.PgLine
import com.mdm.agent.ui.theme.PgSurface
import com.mdm.agent.vpn.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun LauncherAppsManagerDialog(
    onDismiss: () -> Unit,
    onChanged: () -> Unit = {}
) {
    val context = LocalContext.current
    val prefs = remember(context) { Prefs(context) }

    var loading by remember { mutableStateOf(true) }
    var installedApps by remember { mutableStateOf<List<InstalledLauncherCandidate>>(emptyList()) }
    var searchQuery by remember { mutableStateOf("") }
    var filterSelectedOnly by remember { mutableStateOf(false) }
    var configVersion by remember { mutableIntStateOf(0) }

    var showAllApps by remember { mutableStateOf(prefs.launcherShowAllApps) }
    var allowWhatsapp by remember { mutableStateOf(prefs.launcherAllowWhatsapp) }
    var allowBanks by remember { mutableStateOf(prefs.launcherAllowBanks) }
    var allowPlayStore by remember { mutableStateOf(prefs.launcherAllowPlayStore) }
    var allowFacebook by remember { mutableStateOf(prefs.launcherAllowFacebook) }

    LaunchedEffect(Unit) {
        loading = true
        installedApps = withContext(Dispatchers.IO) {
            MultiBrandLauncherHelper.loadInstalledLaunchableApps(context)
        }
        loading = false
    }

    val currentConfig = remember(
        configVersion,
        showAllApps,
        allowWhatsapp,
        allowBanks,
        allowPlayStore,
        allowFacebook
    ) {
        MultiBrandLauncherHelper.loadConfig(prefs)
    }

    val selectedCount = remember(installedApps, currentConfig) {
        installedApps.count { candidate ->
            CuratedLauncherCatalog.resolveAllowedCategory(
                candidate = candidate,
                config = currentConfig,
                ownPackageName = context.packageName
            ) != null
        }
    }

    val filteredApps = remember(installedApps, searchQuery, filterSelectedOnly, currentConfig) {
        val q = searchQuery.trim().lowercase()
        installedApps.filter { candidate ->
            val matchesQuery = q.isEmpty() ||
                candidate.label.lowercase().contains(q) ||
                candidate.packageName.lowercase().contains(q)
            if (!matchesQuery) return@filter false
            if (!filterSelectedOnly) return@filter true
            CuratedLauncherCatalog.resolveAllowedCategory(
                candidate = candidate,
                config = currentConfig,
                ownPackageName = context.packageName
            ) != null
        }
    }

    fun toggleApp(candidate: InstalledLauncherCandidate, checked: Boolean) {
        val pkg = candidate.packageName
        val detectedCategory = CuratedLauncherCatalog.detectCategory(
            packageName = pkg,
            label = candidate.label,
            appCategory = candidate.appCategory,
            isSystemApp = candidate.isSystemApp
        )
        val autoEnabledByCategory = when (detectedCategory) {
            LauncherAppCategory.WHATSAPP -> allowWhatsapp
            LauncherAppCategory.BANKING -> allowBanks
            LauncherAppCategory.PLAY_STORE -> allowPlayStore
            LauncherAppCategory.FACEBOOK -> allowFacebook
            LauncherAppCategory.CUSTOM, null -> false
        }
        if (checked) {
            prefs.setLauncherExcludedPackage(pkg, false)
            if (!autoEnabledByCategory && !showAllApps) {
                prefs.setLauncherExtraPackage(pkg, true)
            }
        } else {
            prefs.setLauncherExtraPackage(pkg, false)
            if (autoEnabledByCategory || showAllApps) {
                prefs.setLauncherExcludedPackage(pkg, true)
            }
        }
        configVersion++
        onChanged()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = PgSurface,
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(1.dp, PgLine),
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.88f)
                .widthIn(max = 600.dp)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = PgAccentSoft,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Apps,
                                contentDescription = null,
                                tint = PgAccent,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Apps del launcher",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (loading) {
                                "Cargando aplicaciones instaladas…"
                            } else {
                                "$selectedCount de ${installedApps.size} visibles en el launcher"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("launcher_apps_dialog_close")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Cerrar"
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        color = if (showAllApps) PgAccentSoft else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Mostrar todas las apps",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "Muestra todas las apps instaladas excepto las que desactives",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = showAllApps,
                                onCheckedChange = { enabled ->
                                    showAllApps = enabled
                                    prefs.launcherShowAllApps = enabled
                                    configVersion++
                                    onChanged()
                                },
                                modifier = Modifier.testTag("launcher_show_all_apps_switch")
                            )
                        }
                    }

                    if (!showAllApps) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(vertical = 2.dp)
                        ) {
                            item {
                                FilterChip(
                                    selected = allowWhatsapp,
                                    onClick = {
                                        allowWhatsapp = !allowWhatsapp
                                        prefs.launcherAllowWhatsapp = allowWhatsapp
                                        configVersion++
                                        onChanged()
                                    },
                                    label = { Text("WhatsApp") }
                                )
                            }
                            item {
                                FilterChip(
                                    selected = allowBanks,
                                    onClick = {
                                        allowBanks = !allowBanks
                                        prefs.launcherAllowBanks = allowBanks
                                        configVersion++
                                        onChanged()
                                    },
                                    label = { Text("Bancos") }
                                )
                            }
                            item {
                                FilterChip(
                                    selected = allowPlayStore,
                                    onClick = {
                                        allowPlayStore = !allowPlayStore
                                        prefs.launcherAllowPlayStore = allowPlayStore
                                        configVersion++
                                        onChanged()
                                    },
                                    label = { Text("Play Store") }
                                )
                            }
                            item {
                                FilterChip(
                                    selected = allowFacebook,
                                    onClick = {
                                        allowFacebook = !allowFacebook
                                        prefs.launcherAllowFacebook = allowFacebook
                                        configVersion++
                                        onChanged()
                                    },
                                    label = { Text("Facebook") }
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Buscar app por nombre o paquete") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { searchQuery = "" },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Limpiar búsqueda")
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("launcher_apps_search_input")
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = !filterSelectedOnly,
                            onClick = { filterSelectedOnly = false },
                            label = { Text("Todas (${installedApps.size})") }
                        )
                        FilterChip(
                            selected = filterSelectedOnly,
                            onClick = { filterSelectedOnly = true },
                            label = { Text("Visibles ($selectedCount)") }
                        )
                    }
                }

                HorizontalDivider(
                    color = PgLine,
                    modifier = Modifier.padding(top = 8.dp)
                )

                if (loading) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                } else if (filteredApps.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No se encontraron aplicaciones con ese filtro.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(filteredApps, key = { it.packageName }) { candidate ->
                            val resolvedCategory = CuratedLauncherCatalog.resolveAllowedCategory(
                                candidate = candidate,
                                config = currentConfig,
                                ownPackageName = context.packageName
                            )
                            val isVisible = resolvedCategory != null
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { toggleApp(candidate, !isVisible) }
                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                AppIconImage(
                                    packageName = candidate.packageName,
                                    contentDescription = candidate.label,
                                    size = 40.dp,
                                    useOriginalIcon = true
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = candidate.label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (resolvedCategory != null) {
                                            "${resolvedCategory.label} · ${candidate.packageName}"
                                        } else {
                                            candidate.packageName
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Switch(
                                    checked = isVisible,
                                    onCheckedChange = { checked -> toggleApp(candidate, checked) },
                                    modifier = Modifier.testTag("launcher_app_toggle_${candidate.packageName}")
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = PgLine)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    Button(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("launcher_apps_dialog_done")
                    ) {
                        Text("Listo")
                    }
                }
            }
        }
    }
}
