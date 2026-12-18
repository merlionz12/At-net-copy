package com.example.ui.screens

import android.graphics.BlurMaskFilter
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.AtNetEmblem
import com.example.ui.components.WorldMapBackdrop
import com.example.ui.theme.DarkInkPrimary
import com.example.ui.theme.DarkInkSecondary
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.SplashBackgroundBottom
import com.example.ui.theme.SplashBackgroundTop
import com.example.ui.theme.SplashGlowColors
import kotlin.math.floor

@Composable
fun AtNetSplashScreen(
    onFinished: () -> Unit,
) {
    val totalRotations = 4f
    val rotationProgress = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        rotationProgress.animateTo(
            targetValue = totalRotations,
            animationSpec = tween(
                durationMillis = 3200,
                easing = LinearEasing,
            ),
        )
        onFinished()
    }

    val currentTurn = rotationProgress.value
    val lapIndex = floor(currentTurn).toInt().coerceIn(0, SplashGlowColors.lastIndex)
    val targetGlowColor = SplashGlowColors[lapIndex % SplashGlowColors.size]
    val glowingColor by animateColorAsState(
        targetValue = targetGlowColor,
        animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
        label = "splashRingColor",
    )

    val sweepAngleDeg = -90f + (currentTurn * 360f)
    val overallFraction = (currentTurn / totalRotations).coerceIn(0f, 1f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(SplashBackgroundTop, SplashBackgroundBottom, SplashBackgroundTop),
                ),
            )
            .safeDrawingPadding()
            .testTag("splash_screen"),
        contentAlignment = Alignment.Center,
    ) {
        WorldMapBackdrop(
            modifier = Modifier
                .fillMaxWidth()
                .height(260.dp)
                .align(Alignment.Center),
            dotColor = glowingColor.copy(alpha = 0.08f),
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier.size(214.dp),
                contentAlignment = Alignment.Center,
            ) {
                GlowingCircularProgressRing(
                    headAngleDeg = sweepAngleDeg,
                    progressFraction = overallFraction,
                    glowColor = glowingColor,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("splash_glow_progress_ring"),
                )

                Box(modifier = Modifier.testTag("splash_center_logo")) {
                    AtNetEmblem(
                        size = 128.dp,
                        isConnected = true,
                    )
                }
            }

            Spacer(Modifier.height(28.dp))

            Text(
                text = "AT NET VPN",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold,
                color = DarkInkPrimary,
                letterSpacing = 1.6.sp,
            )

            Spacer(Modifier.height(6.dp))

            Text(
                text = "Multi-Protocol Secure Tunnel",
                style = MaterialTheme.typography.bodyMedium,
                color = DarkInkSecondary,
            )

            Spacer(Modifier.height(18.dp))

            LinearProgressIndicator(
                progress = { overallFraction },
                color = glowingColor,
                trackColor = glowingColor.copy(alpha = 0.16f),
                modifier = Modifier
                    .width(180.dp)
                    .height(5.dp)
                    .clip(RoundedCornerShape(50)),
            )

            Spacer(Modifier.height(8.dp))

            Text(
                text = "${(overallFraction * 100).toInt()}%",
                fontFamily = JetBrainsMono,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = glowingColor,
            )
        }
    }
}

@Composable
private fun GlowingCircularProgressRing(
    headAngleDeg: Float,
    progressFraction: Float,
    glowColor: Color,
    modifier: Modifier = Modifier,
) {
    val coreHighlight = remember(glowColor) { lerp(glowColor, Color.White, 0.55f) }
    val blurPaint = remember {
        Paint().apply {
            style = PaintingStyle.Stroke
            strokeCap = StrokeCap.Round
        }
    }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val minDim = minOf(w, h)
        if (minDim <= 0f) return@Canvas

        val strokePx = 7.dp.toPx()
        val inset = strokePx * 2.4f
        val arcSize = Size(minDim - inset * 2f, minDim - inset * 2f)
        val topLeft = Offset((w - arcSize.width) / 2f, (h - arcSize.height) / 2f)
        val center = Offset(w / 2f, h / 2f)
        val radius = arcSize.width / 2f

        // Ambient radial neon aura behind the centered logo
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    glowColor.copy(alpha = 0.36f),
                    glowColor.copy(alpha = 0.14f),
                    Color.Transparent,
                ),
                center = center,
                radius = minDim * 0.64f,
            ),
            radius = minDim * 0.64f,
            center = center,
        )

        // Subtle circular track
        drawArc(
            color = glowColor.copy(alpha = 0.14f),
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokePx),
        )

        // Overall progressive ring fill (0% -> 100%)
        val totalSweep = (progressFraction * 360f).coerceAtLeast(10f)
        drawArc(
            color = glowColor.copy(alpha = 0.30f),
            startAngle = -90f,
            sweepAngle = totalSweep,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokePx, cap = StrokeCap.Round),
        )

        // Rotating glowing sweep arc (230 deg tail)
        val rotatingSweep = 230f
        val startAngle = headAngleDeg - rotatingSweep

        // Outer neon Gaussian blur halo via native Paint
        blurPaint.strokeWidth = strokePx * 2.3f
        blurPaint.color = glowColor.copy(alpha = 0.72f)
        blurPaint.asFrameworkPaint().maskFilter = BlurMaskFilter(14.dp.toPx(), BlurMaskFilter.Blur.NORMAL)
        drawIntoCanvas { canvas ->
            canvas.drawArc(
                left = topLeft.x,
                top = topLeft.y,
                right = topLeft.x + arcSize.width,
                bottom = topLeft.y + arcSize.height,
                startAngle = startAngle,
                sweepAngle = rotatingSweep,
                useCenter = false,
                paint = blurPaint,
            )
        }

        // Mid bloom stroke
        drawArc(
            color = glowColor.copy(alpha = 0.44f),
            startAngle = startAngle,
            sweepAngle = rotatingSweep,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokePx * 1.85f, cap = StrokeCap.Round),
        )

        // Rotating sweep-gradient bright neon core + leading glow orb
        rotate(degrees = headAngleDeg, pivot = center) {
            drawArc(
                brush = Brush.sweepGradient(
                    colorStops = arrayOf(
                        0.0f to coreHighlight,
                        0.02f to Color.Transparent,
                        (1f - rotatingSweep / 360f) to glowColor.copy(alpha = 0.08f),
                        0.85f to glowColor,
                        1.0f to coreHighlight,
                    ),
                    center = center,
                ),
                startAngle = -rotatingSweep,
                sweepAngle = rotatingSweep,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )

            val headCenter = Offset(center.x + radius, center.y)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        coreHighlight,
                        glowColor.copy(alpha = 0.78f),
                        Color.Transparent,
                    ),
                    center = headCenter,
                    radius = 18.dp.toPx(),
                ),
                radius = 18.dp.toPx(),
                center = headCenter,
            )
            drawCircle(
                color = Color.White,
                radius = strokePx * 0.65f,
                center = headCenter,
            )
        }
    }
}
