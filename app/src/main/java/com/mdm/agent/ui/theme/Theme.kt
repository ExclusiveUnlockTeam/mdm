package com.mdm.agent.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.dp
import com.mdm.agent.kiosk.DeviceBrandFamily
import com.mdm.agent.kiosk.MultiBrandLauncherHelper

val LocalBrandStyle = staticCompositionLocalOf {
    BrandVisualStyle.forBrand(DeviceBrandFamily.GENERIC)
}

@Composable
fun MdmeuTheme(
    brandFamily: DeviceBrandFamily = remember { MultiBrandLauncherHelper.currentBrandFamily() },
    content: @Composable () -> Unit
) {
    val brandStyle = remember(brandFamily) { BrandVisualStyle.forBrand(brandFamily) }
    val colorScheme = remember(brandStyle) {
        darkColorScheme(
            primary = PgAccent,
            onPrimary = PgOnAccent,
            primaryContainer = PgAccentSoft,
            onPrimaryContainer = PgAccentCyan,
            secondary = EuGradientTeal,
            onSecondary = PgBg,
            secondaryContainer = PgKeyBg,
            onSecondaryContainer = PgInk,
            tertiary = PgOk,
            onTertiary = PgBg,
            tertiaryContainer = PgOkSoft,
            onTertiaryContainer = PgOk,
            background = PgBg,
            onBackground = PgInk,
            surface = PgSurface,
            onSurface = PgInk,
            surfaceVariant = PgKeyBg,
            onSurfaceVariant = PgMuted,
            outline = PgLine,
            outlineVariant = PgLine,
            error = PgDanger,
            onError = PgBg,
            errorContainer = PgDangerSoft,
            onErrorContainer = PgDanger
        )
    }
    val shapes = remember(brandStyle) {
        Shapes(
            small = RoundedCornerShape(10.dp),
            medium = RoundedCornerShape(brandStyle.controlCorner),
            large = RoundedCornerShape(brandStyle.cardCorner),
            extraLarge = RoundedCornerShape(brandStyle.dockCorner)
        )
    }

    CompositionLocalProvider(LocalBrandStyle provides brandStyle) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = MdmeuTypography,
            shapes = shapes,
            content = content
        )
    }
}
