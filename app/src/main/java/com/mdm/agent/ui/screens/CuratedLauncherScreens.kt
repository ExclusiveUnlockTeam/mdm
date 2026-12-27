package com.mdm.agent.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mdm.agent.kiosk.CuratedLauncherApp
import com.mdm.agent.kiosk.DeviceBrandFamily
import com.mdm.agent.kiosk.LauncherAppCategory
import com.mdm.agent.ui.components.BrandClockHeroWidget
import com.mdm.agent.ui.components.BrandLauncherAppTile
import com.mdm.agent.ui.components.BrandLauncherDock
import com.mdm.agent.ui.components.BrandLauncherEntry
import com.mdm.agent.ui.theme.BrandVisualStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CuratedHomeLauncherScreen(
    apps: List<CuratedLauncherApp>,
    brandFamily: DeviceBrandFamily,
    clockText: String = "",
    batteryPercent: Int? = null,
    onLaunchApp: (CuratedLauncherApp) -> Unit,
    onOpenDashboard: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var selectedCategory by remember { mutableStateOf<LauncherAppCategory?>(null) }
    val brandStyle = remember(brandFamily) { BrandVisualStyle.forBrand(brandFamily) }
    val effectiveClock = clockText.ifBlank {
        remember { SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date()) }
    }

    BackHandler(enabled = selectedCategory != null) {
        selectedCategory = null
    }

    val availableCategories = remember(apps) {
        apps.map { it.category }.distinct().sortedBy { it.ordinal }
    }
    val effectiveCategory = if (selectedCategory in availableCategories) selectedCategory else null
    val visibleApps = remember(apps, effectiveCategory) {
        if (effectiveCategory == null) apps else apps.filter { it.category == effectiveCategory }
    }

    val allEntries = remember(visibleApps) {
        visibleApps.map { app ->
            BrandLauncherEntry(
                id = app.packageName,
                label = app.label,
                detail = null,
                packageName = app.packageName,
                mimeType = null,
                enabled = true,
                testTag = "launcher_app_${app.packageName}",
                onClick = { onLaunchApp(app) }
            )
        }
    }
    val showDock = effectiveCategory == null && allEntries.size > 4
    val dockEntries = if (showDock) allEntries.take(4) else emptyList()
    val gridEntries = if (showDock) allEntries.drop(4) else allEntries

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(brandStyle.wallpaperGradient))
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        val columns = when {
            maxWidth >= 900.dp -> 6
            maxWidth >= 600.dp -> 5
            else -> brandStyle.defaultColumnsCompact
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 8.dp)
        ) {
            val clockModifier = if (onOpenDashboard != null) {
                Modifier.combinedClickable(
                    onClick = {},
                    onLongClick = onOpenDashboard
                )
            } else {
                Modifier
            }
            BrandClockHeroWidget(
                brandStyle = brandStyle,
                clockText = effectiveClock,
                batteryPercent = batteryPercent,
                subtitle = null,
                modifier = clockModifier
            )

            if (availableCategories.size > 1) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        FilterChip(
                            selected = effectiveCategory == null,
                            onClick = { selectedCategory = null },
                            label = { Text("Todas (${apps.size})") },
                            shape = RoundedCornerShape(999.dp),
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = Color.White.copy(alpha = 0.14f),
                                labelColor = Color.White,
                                selectedContainerColor = Color.White,
                                selectedLabelColor = brandStyle.headerGradient.first()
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
                            shape = RoundedCornerShape(999.dp),
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = Color.White.copy(alpha = 0.14f),
                                labelColor = Color.White,
                                selectedContainerColor = Color.White,
                                selectedLabelColor = brandStyle.headerGradient.first()
                            )
                        )
                    }
                }
            }

            if (allEntries.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.28f),
                        shape = RoundedCornerShape(brandStyle.cardCorner),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.20f)),
                        modifier = Modifier.widthIn(max = 420.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Apps,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(34.dp)
                            )
                            Text(
                                text = "Sin aplicaciones habilitadas",
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "No hay aplicaciones autorizadas disponibles para mostrar.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.85f),
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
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
                            useOriginalIcons = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                if (showDock) {
                    BrandLauncherDock(
                        dockEntries = dockEntries,
                        brandStyle = brandStyle,
                        useOriginalIcons = true
                    )
                }
            }
        }
    }
}
