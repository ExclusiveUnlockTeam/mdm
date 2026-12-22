package com.mdm.agent.ui.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mdm.agent.kiosk.DeviceBrandFamily

enum class BrandIconShape {
    SQUIRCLE,
    ROUNDED_SQUARE,
    CIRCLE,
    PEBBLE
}

enum class BrandClockWidgetStyle {
    ONE_UI_CENTERED,
    HYPEROS_SPLIT,
    MOTO_RING,
    MAGIC_CARD,
    COLOROS_DUAL,
    ORIGIN_TILE,
    PIXEL_AT_A_GLANCE
}

data class BrandStyleSpec(
    val brandFamily: DeviceBrandFamily,
    val uiName: String,
    val accentColor: Color,
    val accentSoftColor: Color,
    val headerGradient: List<Color>,
    val wallpaperGradient: List<Color>,
    val cardCorner: Dp,
    val controlCorner: Dp,
    val dockCorner: Dp,
    val iconShapeKind: BrandIconShape,
    val clockWidgetStyle: BrandClockWidgetStyle,
    val dockGlassAlpha: Float,
    val dockBorderAlpha: Float,
    val defaultColumnsCompact: Int
) {
    fun iconShape(): Shape = when (iconShapeKind) {
        BrandIconShape.SQUIRCLE -> RoundedCornerShape(20.dp)
        BrandIconShape.ROUNDED_SQUARE -> RoundedCornerShape(16.dp)
        BrandIconShape.CIRCLE -> CircleShape
        BrandIconShape.PEBBLE -> RoundedCornerShape(22.dp)
    }
}

object BrandVisualStyle {
    private val brandWallpaper = listOf(Color(0xFF04070B), Color(0xFF08223A), Color(0xFF09424B))

    fun forBrand(brandFamily: DeviceBrandFamily): BrandStyleSpec = when (brandFamily) {
        DeviceBrandFamily.SAMSUNG -> BrandStyleSpec(
            brandFamily = DeviceBrandFamily.SAMSUNG,
            uiName = "One UI",
            accentColor = PgAccent,
            accentSoftColor = PgAccentSoft,
            headerGradient = EuHeroGradient,
            wallpaperGradient = brandWallpaper,
            cardCorner = 24.dp,
            controlCorner = 18.dp,
            dockCorner = 28.dp,
            iconShapeKind = BrandIconShape.SQUIRCLE,
            clockWidgetStyle = BrandClockWidgetStyle.ONE_UI_CENTERED,
            dockGlassAlpha = 0.18f,
            dockBorderAlpha = 0.28f,
            defaultColumnsCompact = 4
        )
        DeviceBrandFamily.XIAOMI -> BrandStyleSpec(
            brandFamily = DeviceBrandFamily.XIAOMI,
            uiName = "HyperOS",
            accentColor = PgAccent,
            accentSoftColor = PgAccentSoft,
            headerGradient = EuHeroGradient,
            wallpaperGradient = brandWallpaper,
            cardCorner = 20.dp,
            controlCorner = 15.dp,
            dockCorner = 26.dp,
            iconShapeKind = BrandIconShape.ROUNDED_SQUARE,
            clockWidgetStyle = BrandClockWidgetStyle.HYPEROS_SPLIT,
            dockGlassAlpha = 0.20f,
            dockBorderAlpha = 0.26f,
            defaultColumnsCompact = 4
        )
        DeviceBrandFamily.MOTOROLA -> BrandStyleSpec(
            brandFamily = DeviceBrandFamily.MOTOROLA,
            uiName = "Hello UI",
            accentColor = PgAccent,
            accentSoftColor = PgAccentSoft,
            headerGradient = EuHeroGradient,
            wallpaperGradient = brandWallpaper,
            cardCorner = 22.dp,
            controlCorner = 16.dp,
            dockCorner = 30.dp,
            iconShapeKind = BrandIconShape.CIRCLE,
            clockWidgetStyle = BrandClockWidgetStyle.MOTO_RING,
            dockGlassAlpha = 0.16f,
            dockBorderAlpha = 0.22f,
            defaultColumnsCompact = 4
        )
        DeviceBrandFamily.HONOR_HUAWEI -> BrandStyleSpec(
            brandFamily = DeviceBrandFamily.HONOR_HUAWEI,
            uiName = "MagicOS",
            accentColor = PgAccent,
            accentSoftColor = PgAccentSoft,
            headerGradient = EuHeroGradient,
            wallpaperGradient = brandWallpaper,
            cardCorner = 18.dp,
            controlCorner = 14.dp,
            dockCorner = 24.dp,
            iconShapeKind = BrandIconShape.ROUNDED_SQUARE,
            clockWidgetStyle = BrandClockWidgetStyle.MAGIC_CARD,
            dockGlassAlpha = 0.20f,
            dockBorderAlpha = 0.28f,
            defaultColumnsCompact = 4
        )
        DeviceBrandFamily.OPPO_REALME -> BrandStyleSpec(
            brandFamily = DeviceBrandFamily.OPPO_REALME,
            uiName = "ColorOS",
            accentColor = EuGradientTeal,
            accentSoftColor = Color(0xFF0A2A2D),
            headerGradient = EuHeroGradient,
            wallpaperGradient = brandWallpaper,
            cardCorner = 20.dp,
            controlCorner = 16.dp,
            dockCorner = 26.dp,
            iconShapeKind = BrandIconShape.PEBBLE,
            clockWidgetStyle = BrandClockWidgetStyle.COLOROS_DUAL,
            dockGlassAlpha = 0.19f,
            dockBorderAlpha = 0.26f,
            defaultColumnsCompact = 4
        )
        DeviceBrandFamily.VIVO -> BrandStyleSpec(
            brandFamily = DeviceBrandFamily.VIVO,
            uiName = "OriginOS",
            accentColor = PgAccent,
            accentSoftColor = PgAccentSoft,
            headerGradient = EuHeroGradient,
            wallpaperGradient = brandWallpaper,
            cardCorner = 20.dp,
            controlCorner = 16.dp,
            dockCorner = 24.dp,
            iconShapeKind = BrandIconShape.ROUNDED_SQUARE,
            clockWidgetStyle = BrandClockWidgetStyle.ORIGIN_TILE,
            dockGlassAlpha = 0.18f,
            dockBorderAlpha = 0.25f,
            defaultColumnsCompact = 4
        )
        DeviceBrandFamily.GENERIC -> BrandStyleSpec(
            brandFamily = DeviceBrandFamily.GENERIC,
            uiName = "Android",
            accentColor = PgAccent,
            accentSoftColor = PgAccentSoft,
            headerGradient = EuHeroGradient,
            wallpaperGradient = brandWallpaper,
            cardCorner = 22.dp,
            controlCorner = 16.dp,
            dockCorner = 28.dp,
            iconShapeKind = BrandIconShape.CIRCLE,
            clockWidgetStyle = BrandClockWidgetStyle.PIXEL_AT_A_GLANCE,
            dockGlassAlpha = 0.18f,
            dockBorderAlpha = 0.24f,
            defaultColumnsCompact = 4
        )
    }
}
