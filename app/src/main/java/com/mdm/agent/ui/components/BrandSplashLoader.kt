package com.mdm.agent.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mdm.agent.R
import com.mdm.agent.ui.theme.EuGradientBlue
import com.mdm.agent.ui.theme.EuGradientGreen
import com.mdm.agent.ui.theme.EuGradientTeal
import com.mdm.agent.ui.theme.JetBrainsMonoFamily
import com.mdm.agent.ui.theme.PgMuted
import kotlinx.coroutines.delay

private val RingTrack = Color(0xFF151E28)

/**
 * Centered Exclusive Unlock brand logo inside a circular green-to-blue gradient
 * progress ring displaying progress from 1% to 100% on a pure black background.
 */
@Composable
fun BrandLogoProgressRing(
    progressPercent: Int,
    modifier: Modifier = Modifier,
    ringSize: Dp = 264.dp,
    strokeWidth: Dp = 7.dp,
    statusText: String? = null,
    showPercentage: Boolean = true
) {
    val clampedPercent = progressPercent.coerceIn(1, 100)
    val sweepFraction = clampedPercent / 100f

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier.size(ringSize),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokePx = strokeWidth.toPx()
                val glowPx = (strokeWidth + 8.dp).toPx()
                val inset = glowPx / 2f
                val arcSize = Size(size.width - glowPx, size.height - glowPx)
                val topLeft = Offset(inset, inset)

                // Soft ambient radial glow behind the Exclusive Unlock logo
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            EuGradientTeal.copy(alpha = 0.14f),
                            EuGradientBlue.copy(alpha = 0.06f),
                            Color.Transparent
                        ),
                        center = center,
                        radius = size.minDimension * 0.48f
                    )
                )

                // Subtle dark track
                drawArc(
                    color = RingTrack,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )

                val gradientColors = listOf(
                    EuGradientGreen,
                    EuGradientTeal,
                    EuGradientBlue,
                    EuGradientGreen
                )

                rotate(degrees = -90f, pivot = center) {
                    val gradientBrush = Brush.sweepGradient(
                        colors = gradientColors,
                        center = center
                    )
                    // Outer neon halo behind the active progress arc
                    drawArc(
                        brush = gradientBrush,
                        startAngle = 0f,
                        sweepAngle = 360f * sweepFraction,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        alpha = 0.30f,
                        style = Stroke(width = glowPx, cap = StrokeCap.Round)
                    )
                    // Crisp foreground green-to-blue gradient arc
                    drawArc(
                        brush = gradientBrush,
                        startAngle = 0f,
                        sweepAngle = 360f * sweepFraction,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )
                }
            }

            Image(
                painter = painterResource(id = R.drawable.exclusive_unlock_logo),
                contentDescription = "Exclusive Unlock",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 26.dp)
            )
        }

        if (showPercentage) {
            Spacer(modifier = Modifier.height(22.dp))
            Text(
                text = "$clampedPercent%",
                fontFamily = JetBrainsMonoFamily,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                color = EuGradientTeal,
                modifier = Modifier.testTag("brand_loader_percent")
            )
        }

        if (!statusText.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodyMedium,
                color = PgMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
        }
    }
}

/**
 * Full-screen pure-black splash screen that animates from 1% to 100% and calls [onFinished].
 */
@Composable
fun BrandLaunchSplashScreen(
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
    durationMs: Int = 450,
    statusText: String = "Iniciando Exclusive Unlock…"
) {
    val progress = remember { Animatable(1f) }

    LaunchedEffect(Unit) {
        progress.animateTo(
            targetValue = 100f,
            animationSpec = tween(durationMillis = durationMs, easing = FastOutSlowInEasing)
        )
        delay(80L)
        onFinished()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .testTag("brand_launch_splash"),
        contentAlignment = Alignment.Center
    ) {
        BrandLogoProgressRing(
            progressPercent = progress.value.toInt().coerceIn(1, 100),
            statusText = statusText
        )
    }
}

/**
 * Full-screen pure-black enrollment loading view that ticks smoothly from 1% up to 92%
 * while [isComplete] is false, then animates briskly to 100% when enrollment succeeds.
 */
@Composable
fun BrandEnrollmentLoadingScreen(
    isComplete: Boolean,
    statusText: String,
    modifier: Modifier = Modifier,
    onReachedHundred: (() -> Unit)? = null,
    bottomContent: (@Composable () -> Unit)? = null
) {
    val progress = remember { Animatable(1f) }

    LaunchedEffect(isComplete) {
        if (!isComplete) {
            progress.animateTo(
                targetValue = 92f,
                animationSpec = tween(durationMillis = 8500, easing = LinearEasing)
            )
        } else {
            progress.animateTo(
                targetValue = 100f,
                animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing)
            )
            delay(150L)
            onReachedHundred?.invoke()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .systemBarsPadding()
            .testTag("brand_enrollment_loading"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(
                    horizontal = 24.dp,
                    vertical = if (bottomContent != null) 20.dp else 32.dp
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            BrandLogoProgressRing(
                progressPercent = progress.value.toInt().coerceIn(1, 100),
                ringSize = if (bottomContent != null) 196.dp else 264.dp,
                statusText = statusText
            )
            if (bottomContent != null) {
                Spacer(modifier = Modifier.height(18.dp))
                bottomContent()
            }
        }
    }
}

/**
 * Full-screen black dialog wrapper used during manual token/QR enrollment inside [EnrollmentCard].
 */
@Composable
fun BrandEnrollmentLoadingDialog(
    isComplete: Boolean,
    statusText: String,
    onReachedHundred: (() -> Unit)? = null
) {
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false
        )
    ) {
        BrandEnrollmentLoadingScreen(
            isComplete = isComplete,
            statusText = statusText,
            onReachedHundred = onReachedHundred
        )
    }
}
