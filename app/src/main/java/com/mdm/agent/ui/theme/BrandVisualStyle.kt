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
    fun forBrand(brandFamily: DeviceBrandFamily): BrandStyleSpec = when (brandFamily) {
        DeviceBrandFamily.SAMSUNG -> BrandStyleSpec(
            brandFamily = DeviceBrandFamily.SAMSUNG,
            uiName = "One UI",
            accentColor = Color(0xFF1259C3),
            accentSoftColor = Color(0xFFE6F0FF),
            headerGradient = listOf(Color(0xFF0A1D3B), Color(0xFF1259C3)),
            wallpaperGradient = listOf(Color(0xFF091B3A), Color(0xFF144485), Color(0xFF2B6EC2)),
            cardCorner = 24.dp,
            controlCorner = 18.dp,
            dockCorner = 28.dp,
            iconShapeKind = BrandIconShape.SQUIRCLE,
            clockWidgetStyle = BrandClockWidgetStyle.ONE_UI_CENTERED,
            dockGlassAlpha = 0.20f,
            dockBorderAlpha = 0.26f,
            defaultColumnsCompact = 4
        )
        DeviceBrandFamily.XIAOMI -> BrandStyleSpec(
            brandFamily = DeviceBrandFamily.XIAOMI,
            uiName = "HyperOS",
            accentColor = Color(0xFF1D63DC),
            accentSoftColor = Color(0xFFE8F1FF),
            headerGradient = listOf(Color(0xFF0D172A), Color(0xFF1A4B8C)),
            wallpaperGradient = listOf(Color(0xFF0B162C), Color(0xFF15416E), Color(0xFF1B6C8F)),
            cardCorner = 20.dp,
            controlCorner = 15.dp,
            dockCorner = 26.dp,
            iconShapeKind = BrandIconShape.ROUNDED_SQUARE,
            clockWidgetStyle = BrandClockWidgetStyle.HYPEROS_SPLIT,
            dockGlassAlpha = 0.22f,
            dockBorderAlpha = 0.24f,
            defaultColumnsCompact = 4
        )
        DeviceBrandFamily.MOTOROLA -> BrandStyleSpec(
            brandFamily = DeviceBrandFamily.MOTOROLA,
            uiName = "Hello UI",
            accentColor = Color(0xFF1C5D99),
            accentSoftColor = Color(0xFFE5EFFA),
            headerGradient = listOf(Color(0xFF111528), Color(0xFF23396B)),
            wallpaperGradient = listOf(Color(0xFF101326), Color(0xFF232B57), Color(0xFF394E8A)),
            cardCorner = 22.dp,
            controlCorner = 16.dp,
            dockCorner = 30.dp,
            iconShapeKind = BrandIconShape.CIRCLE,
            clockWidgetStyle = BrandClockWidgetStyle.MOTO_RING,
            dockGlassAlpha = 0.16f,
            dockBorderAlpha = 0.18f,
            defaultColumnsCompact = 4
        )
        DeviceBrandFamily.HONOR_HUAWEI -> BrandStyleSpec(
            brandFamily = DeviceBrandFamily.HONOR_HUAWEI,
            uiName = "MagicOS",
            accentColor = Color(0xFF1A4FD6),
            accentSoftColor = Color(0xFFE9EEFF),
            headerGradient = listOf(Color(0xFF10192E), Color(0xFF223D7A)),
            wallpaperGradient = listOf(Color(0xFF10192D), Color(0xFF233A6B), Color(0xFF405D99)),
            cardCorner = 18.dp,
            controlCorner = 14.dp,
            dockCorner = 24.dp,
            iconShapeKind = BrandIconShape.ROUNDED_SQUARE,
            clockWidgetStyle = BrandClockWidgetStyle.MAGIC_CARD,
            dockGlassAlpha = 0.22f,
            dockBorderAlpha = 0.28f,
            defaultColumnsCompact = 4
        )
        DeviceBrandFamily.OPPO_REALME -> BrandStyleSpec(
            brandFamily = DeviceBrandFamily.OPPO_REALME,
            uiName = "ColorOS",
            accentColor = Color(0xFF0E7470),
            accentSoftColor = Color(0xFFE4F4F3),
            headerGradient = listOf(Color(0xFF0B1C26), Color(0xFF12545B)),
            wallpaperGradient = listOf(Color(0xFF0B1B26), Color(0xFF134454), Color(0xFF1E7278)),
            cardCorner = 20.dp,
            controlCorner = 16.dp,
            dockCorner = 26.dp,
            iconShapeKind = BrandIconShape.PEBBLE,
            clockWidgetStyle = BrandClockWidgetStyle.COLOROS_DUAL,
            dockGlassAlpha = 0.19f,
            dockBorderAlpha = 0.24f,
            defaultColumnsCompact = 4
        )
        DeviceBrandFamily.VIVO -> BrandStyleSpec(
            brandFamily = DeviceBrandFamily.VIVO,
            uiName = "OriginOS",
            accentColor = Color(0xFF1D56B8),
            accentSoftColor = Color(0xFFE7EFFD),
            headerGradient = listOf(Color(0xFF0D172B), Color(0xFF1A4384)),
            wallpaperGradient = listOf(Color(0xFF0C162B), Color(0xFF1C3D6E), Color(0xFF3869A8)),
            cardCorner = 20.dp,
            controlCorner = 16.dp,
            dockCorner = 24.dp,
            iconShapeKind = BrandIconShape.ROUNDED_SQUARE,
            clockWidgetStyle = BrandClockWidgetStyle.ORIGIN_TILE,
            dockGlassAlpha = 0.20f,
            dockBorderAlpha = 0.25f,
            defaultColumnsCompact = 4
        )
        DeviceBrandFamily.GENERIC -> BrandStyleSpec(
            brandFamily = DeviceBrandFamily.GENERIC,
            uiName = "Android",
            accentColor = PgAccent,
            accentSoftColor = PgAccentSoft,
            headerGradient = listOf(Color(0xFF0E1620), Color(0xFF0A3A82)),
            wallpaperGradient = listOf(Color(0xFF121826), Color(0xFF1F3254), Color(0xFF2C4E86)),
            cardCorner = 22.dp,
            controlCorner = 16.dp,
            dockCorner = 28.dp,
            iconShapeKind = BrandIconShape.CIRCLE,
            clockWidgetStyle = BrandClockWidgetStyle.PIXEL_AT_A_GLANCE,
            dockGlassAlpha = 0.16f,
            dockBorderAlpha = 0.20f,
            defaultColumnsCompact = 4
        )
    }
}
