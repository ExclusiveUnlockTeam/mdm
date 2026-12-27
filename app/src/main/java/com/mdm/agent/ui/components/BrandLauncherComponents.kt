package com.mdm.agent.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mdm.agent.ui.theme.BrandClockWidgetStyle
import com.mdm.agent.ui.theme.BrandStyleSpec
import com.mdm.agent.ui.theme.JetBrainsMonoFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class BrandLauncherEntry(
    val id: String,
    val label: String,
    val detail: String?,
    val packageName: String?,
    val mimeType: String?,
    val enabled: Boolean,
    val testTag: String? = null,
    val onClick: () -> Unit
)

@Composable
fun BrandClockHeroWidget(
    brandStyle: BrandStyleSpec,
    clockText: String,
    batteryPercent: Int?,
    subtitle: String? = null,
    modifier: Modifier = Modifier
) {
    val dateLabel = remember(clockText) {
        SimpleDateFormat("EEE, d MMM", Locale.getDefault())
            .format(Date())
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
    }
    val statusDetail = buildString {
        append(dateLabel)
        if (batteryPercent != null) append(" · $batteryPercent%")
        if (!subtitle.isNullOrBlank()) append(" · $subtitle")
    }

    val textShadow = Shadow(
        color = Color.Black.copy(alpha = 0.42f),
        offset = Offset(0f, 2f),
        blurRadius = 6f
    )

    when (brandStyle.clockWidgetStyle) {
        BrandClockWidgetStyle.ONE_UI_CENTERED -> {
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = clockText,
                    style = TextStyle(
                        fontSize = 48.sp,
                        fontWeight = FontWeight.Light,
                        letterSpacing = (-1).sp,
                        color = Color.White,
                        shadow = textShadow
                    )
                )
                Text(
                    text = statusDetail,
                    style = MaterialTheme.typography.bodyMedium.copy(shadow = textShadow),
                    color = Color.White.copy(alpha = 0.90f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        BrandClockWidgetStyle.HYPEROS_SPLIT -> {
            Row(
                modifier = modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = clockText,
                    style = TextStyle(
                        fontSize = 44.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-1).sp,
                        color = Color.White,
                        shadow = textShadow
                    )
                )
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = dateLabel,
                        style = MaterialTheme.typography.titleMedium.copy(shadow = textShadow),
                        color = Color.White
                    )
                    if (batteryPercent != null || !subtitle.isNullOrBlank()) {
                        Surface(
                            color = Color.White.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (batteryPercent != null) {
                                    Icon(
                                        imageVector = Icons.Rounded.BatteryStd,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = "$batteryPercent%",
                                        fontFamily = JetBrainsMonoFamily,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White
                                    )
                                }
                                if (!subtitle.isNullOrBlank()) {
                                    Text(
                                        text = subtitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.92f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        BrandClockWidgetStyle.MOTO_RING -> {
            Row(
                modifier = modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Surface(
                    color = Color.White.copy(alpha = 0.12f),
                    shape = CircleShape,
                    border = BorderStroke(2.dp, Color.White.copy(alpha = 0.48f)),
                    modifier = Modifier.size(76.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = clockText,
                            style = TextStyle(
                                fontSize = 20.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                shadow = textShadow
                            )
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = dateLabel,
                        style = MaterialTheme.typography.titleLarge.copy(shadow = textShadow),
                        color = Color.White
                    )
                    val motoDetail = buildString {
                        if (!subtitle.isNullOrBlank()) append(subtitle)
                        if (batteryPercent != null) {
                            if (isNotEmpty()) append(" · ")
                            append("$batteryPercent%")
                        }
                    }
                    if (motoDetail.isNotEmpty()) {
                        Text(
                            text = motoDetail,
                            style = MaterialTheme.typography.bodySmall.copy(shadow = textShadow),
                            color = Color.White.copy(alpha = 0.85f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        BrandClockWidgetStyle.MAGIC_CARD, BrandClockWidgetStyle.ORIGIN_TILE -> {
            Surface(
                color = Color.White.copy(alpha = 0.14f),
                shape = RoundedCornerShape(brandStyle.cardCorner),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
                modifier = modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = clockText,
                            style = TextStyle(
                                fontSize = 36.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color.White,
                                shadow = textShadow
                            )
                        )
                        Text(
                            text = dateLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.88f)
                        )
                    }
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (batteryPercent != null) {
                            Surface(
                                color = Color.White.copy(alpha = 0.18f),
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Text(
                                    text = "$batteryPercent%",
                                    fontFamily = JetBrainsMonoFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                        if (!subtitle.isNullOrBlank()) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.85f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        BrandClockWidgetStyle.COLOROS_DUAL -> {
            val parts = clockText.split(":")
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (parts.size == 2) {
                    Text(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(color = Color(0xFF7CE7DF), fontWeight = FontWeight.Bold)) {
                                append(parts[0])
                            }
                            withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.Light)) {
                                append(":${parts[1]}")
                            }
                        },
                        style = TextStyle(fontSize = 44.sp, shadow = textShadow)
                    )
                } else {
                    Text(
                        text = clockText,
                        style = TextStyle(fontSize = 44.sp, fontWeight = FontWeight.Medium, color = Color.White, shadow = textShadow)
                    )
                }
                Text(
                    text = statusDetail,
                    style = MaterialTheme.typography.bodyMedium.copy(shadow = textShadow),
                    color = Color.White.copy(alpha = 0.88f)
                )
            }
        }

        BrandClockWidgetStyle.PIXEL_AT_A_GLANCE -> {
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = statusDetail,
                    style = MaterialTheme.typography.titleMedium.copy(shadow = textShadow),
                    color = Color.White.copy(alpha = 0.94f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = clockText,
                    style = TextStyle(
                        fontSize = 42.sp,
                        fontWeight = FontWeight.Normal,
                        letterSpacing = (-0.5).sp,
                        color = Color.White,
                        shadow = textShadow
                    )
                )
            }
        }
    }
}

@Composable
fun BrandLauncherAppTile(
    entry: BrandLauncherEntry,
    brandStyle: BrandStyleSpec,
    iconSize: Dp = 58.dp,
    showLabel: Boolean = true,
    useOriginalIcons: Boolean = false,
    modifier: Modifier = Modifier
) {
    val iconShape = brandStyle.iconShape()
    val labelShadow = Shadow(
        color = Color.Black.copy(alpha = 0.65f),
        offset = Offset(0f, 1.5f),
        blurRadius = 4f
    )
    val baseModifier = modifier
        .minimumInteractiveComponentSize()
        .clip(RoundedCornerShape(18.dp))
        .alpha(if (entry.enabled) 1f else 0.55f)
        .clickable(enabled = entry.enabled) { entry.onClick() }
        .let { m -> if (!entry.testTag.isNullOrBlank()) m.testTag(entry.testTag) else m }

    Column(
        modifier = baseModifier.padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        val iconBoxModifier = if (useOriginalIcons) {
            Modifier.size(iconSize)
        } else {
            Modifier
                .size(iconSize)
                .shadow(elevation = 4.dp, shape = iconShape, clip = false)
        }
        Box(modifier = iconBoxModifier) {
            if (entry.packageName != null) {
                AppIconImage(
                    packageName = entry.packageName,
                    contentDescription = entry.label,
                    size = iconSize,
                    shape = iconShape,
                    backgroundColor = if (useOriginalIcons) Color.Transparent else Color.White.copy(alpha = 0.18f),
                    useOriginalIcon = useOriginalIcons
                )
            } else {
                BrandFileMimeIcon(
                    mimeType = entry.mimeType.orEmpty(),
                    size = iconSize,
                    shape = iconShape
                )
            }
        }
        if (showLabel) {
            Text(
                text = entry.label,
                style = MaterialTheme.typography.labelMedium.copy(shadow = labelShadow),
                color = Color.White,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
            if (!entry.detail.isNullOrBlank()) {
                Text(
                    text = entry.detail,
                    style = MaterialTheme.typography.labelSmall.copy(shadow = labelShadow),
                    color = Color.White.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
fun BrandLauncherDock(
    dockEntries: List<BrandLauncherEntry>,
    brandStyle: BrandStyleSpec,
    useOriginalIcons: Boolean = false,
    modifier: Modifier = Modifier
) {
    if (dockEntries.isEmpty()) return
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Subtle home-screen page indicator dot
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(width = 16.dp, height = 5.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.85f))
            )
        }
        Surface(
            color = Color.White.copy(alpha = brandStyle.dockGlassAlpha),
            shape = RoundedCornerShape(brandStyle.dockCorner),
            border = BorderStroke(1.dp, Color.White.copy(alpha = brandStyle.dockBorderAlpha)),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                dockEntries.take(4).forEach { entry ->
                    BrandLauncherAppTile(
                        entry = entry,
                        brandStyle = brandStyle,
                        iconSize = 54.dp,
                        showLabel = true,
                        useOriginalIcons = useOriginalIcons,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
fun BrandFileMimeIcon(
    mimeType: String,
    size: Dp = 58.dp,
    shape: Shape = RoundedCornerShape(16.dp)
) {
    val (icon, tint) = when {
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
        color = Color.White.copy(alpha = 0.18f),
        shape = shape,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
        modifier = Modifier.size(size)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(size * 0.54f)
            )
        }
    }
}
