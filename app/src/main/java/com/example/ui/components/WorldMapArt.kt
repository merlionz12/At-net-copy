package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.EmeraldBright
import com.example.ui.theme.EmeraldDeep
import com.example.ui.theme.EmeraldPrimary
import kotlin.math.PI
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sin

/**
 * Crisp geometric world-map silhouette rendered on Canvas behind the AT NET VPN emblem.
 */
@Composable
fun WorldMapBackdrop(
    modifier: Modifier = Modifier,
    dotColor: Color = Color(0xFFE0E8E2),
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        fun drawContinent(points: List<Pair<Float, Float>>) {
            if (points.isEmpty()) return
            val path = Path().apply {
                moveTo(points[0].first * w, points[0].second * h)
                for (i in 1 until points.size) {
                    lineTo(points[i].first * w, points[i].second * h)
                }
                close()
            }
            drawPath(path = path, color = dotColor)
        }

        // North America
        drawContinent(
            listOf(
                0.08f to 0.16f, 0.25f to 0.10f, 0.34f to 0.20f, 0.30f to 0.36f,
                0.23f to 0.44f, 0.20f to 0.50f, 0.15f to 0.40f, 0.10f to 0.28f,
            ),
        )
        // South America
        drawContinent(
            listOf(
                0.23f to 0.54f, 0.32f to 0.58f, 0.35f to 0.70f, 0.28f to 0.90f,
                0.24f to 0.88f, 0.22f to 0.70f,
            ),
        )
        // Europe + Africa
        drawContinent(
            listOf(
                0.44f to 0.18f, 0.55f to 0.14f, 0.58f to 0.28f, 0.52f to 0.35f,
                0.44f to 0.34f,
            ),
        )
        drawContinent(
            listOf(
                0.43f to 0.39f, 0.56f to 0.39f, 0.61f to 0.54f, 0.54f to 0.80f,
                0.49f to 0.78f, 0.47f to 0.58f, 0.40f to 0.49f,
            ),
        )
        // Asia
        drawContinent(
            listOf(
                0.57f to 0.14f, 0.84f to 0.16f, 0.91f to 0.28f, 0.82f to 0.48f,
                0.73f to 0.54f, 0.65f to 0.45f, 0.58f to 0.36f,
            ),
        )
        // Australia
        drawContinent(
            listOf(
                0.76f to 0.64f, 0.88f to 0.64f, 0.90f to 0.78f, 0.79f to 0.80f,
            ),
        )

        // Subtle network ping nodes
        val nodes = listOf(
            0.22f to 0.28f, 0.50f to 0.25f, 0.76f to 0.40f, 0.83f to 0.70f,
        )
        nodes.forEach { (nx, ny) ->
            drawCircle(
                color = EmeraldPrimary.copy(alpha = 0.25f),
                radius = 5.dp.toPx(),
                center = Offset(nx * w, ny * h),
            )
        }
    }
}

/**
 * 3D isometric/perspective telemetry graph rendered behind the main AT NET VPN logo.
 */
@Composable
fun Traffic3DGraphBackdrop(
    downSamples: List<Long>,
    upSamples: List<Long>,
    isConnected: Boolean,
    isConnecting: Boolean,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "traffic3d")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isConnecting) 1600 else 3200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "wavePhase",
    )

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        // Perspective 3D floor trapezoid
        val backTopY = h * 0.26f
        val frontBottomY = h * 0.92f
        val backInsetX = w * 0.14f
        val frontInsetX = w * 0.03f

        fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

        // Subtle 3D floor surface gradient
        val floorPath = Path().apply {
            moveTo(backInsetX, backTopY)
            lineTo(w - backInsetX, backTopY)
            lineTo(w - frontInsetX, frontBottomY)
            lineTo(frontInsetX, frontBottomY)
            close()
        }
        drawPath(
            path = floorPath,
            brush = Brush.verticalGradient(
                colors = listOf(
                    EmeraldPrimary.copy(alpha = if (isConnected) 0.10f else 0.05f),
                    EmeraldDeep.copy(alpha = if (isConnected) 0.18f else 0.09f),
                ),
                startY = backTopY,
                endY = frontBottomY,
            ),
        )

        // Horizontal perspective depth lines
        val rows = 5
        for (r in 0..rows) {
            val t = r.toFloat() / rows.toFloat()
            val y = lerp(backTopY, frontBottomY, t * t * 0.35f + t * 0.65f)
            val leftX = lerp(backInsetX, frontInsetX, t)
            val rightX = lerp(w - backInsetX, w - frontInsetX, t)
            drawLine(
                color = EmeraldPrimary.copy(alpha = if (isConnected) 0.22f else 0.13f),
                start = Offset(leftX, y),
                end = Offset(rightX, y),
                strokeWidth = 1.dp.toPx(),
            )
        }

        // Vertical perspective meridian lines
        val cols = 10
        for (c in 0..cols) {
            val ct = c.toFloat() / cols.toFloat()
            val topX = lerp(backInsetX, w - backInsetX, ct)
            val botX = lerp(frontInsetX, w - frontInsetX, ct)
            drawLine(
                color = EmeraldPrimary.copy(alpha = if (isConnected) 0.18f else 0.10f),
                start = Offset(topX, backTopY),
                end = Offset(botX, frontBottomY),
                strokeWidth = 0.9.dp.toPx(),
            )
        }

        val count = 14
        val downNorm = normalizeSpeedSeries(downSamples, count, phase, isConnected, isConnecting, offsetRad = 0f)
        val upNorm = normalizeSpeedSeries(upSamples, count, phase, isConnected, isConnecting, offsetRad = 1.3f)

        fun drawExtruded3DSeries(
            values: List<Float>,
            depthT: Float,
            maxLiftPx: Float,
            frontColorTop: Color,
            frontColorBottom: Color,
            sideColor: Color,
            topCapColor: Color,
            ridgeColor: Color,
        ) {
            val baseLeft = lerp(backInsetX, frontInsetX, depthT)
            val baseRight = lerp(w - backInsetX, w - frontInsetX, depthT)
            val baseY = lerp(backTopY, frontBottomY, depthT * depthT * 0.35f + depthT * 0.65f)
            val span = (baseRight - baseLeft).coerceAtLeast(1f)
            val slotW = span / values.size
            val barW = slotW * 0.44f
            val depthDx = slotW * 0.26f
            val depthDy = -6.dp.toPx()

            val ridgePoints = ArrayList<Offset>(values.size)

            values.forEachIndexed { idx, v ->
                val centerX = baseLeft + (idx + 0.5f) * slotW
                val barLeft = centerX - barW * 0.5f
                val barRight = centerX + barW * 0.5f
                val barHeight = (v.coerceIn(0.06f, 1f) * maxLiftPx)
                val topY = baseY - barHeight

                ridgePoints += Offset(centerX, topY)

                // Right 3D extruded face
                val rightFace = Path().apply {
                    moveTo(barRight, topY)
                    lineTo(barRight + depthDx, topY + depthDy)
                    lineTo(barRight + depthDx, baseY + depthDy)
                    lineTo(barRight, baseY)
                    close()
                }
                drawPath(path = rightFace, color = sideColor)

                // Top oblique 3D face
                val topFace = Path().apply {
                    moveTo(barLeft, topY)
                    lineTo(barLeft + depthDx, topY + depthDy)
                    lineTo(barRight + depthDx, topY + depthDy)
                    lineTo(barRight, topY)
                    close()
                }
                drawPath(path = topFace, color = topCapColor)

                // Front 3D bar face
                val frontFace = Path().apply {
                    moveTo(barLeft, topY)
                    lineTo(barRight, topY)
                    lineTo(barRight, baseY)
                    lineTo(barLeft, baseY)
                    close()
                }
                drawPath(
                    path = frontFace,
                    brush = Brush.verticalGradient(
                        colors = listOf(frontColorTop, frontColorBottom),
                        startY = topY,
                        endY = baseY,
                    ),
                )
            }

            // Glowing 3D ridge line connecting bar peaks
            if (ridgePoints.size >= 2) {
                val ridgePath = Path().apply {
                    moveTo(ridgePoints[0].x, ridgePoints[0].y)
                    for (i in 1 until ridgePoints.size) {
                        val prev = ridgePoints[i - 1]
                        val curr = ridgePoints[i]
                        val midX = (prev.x + curr.x) * 0.5f
                        cubicTo(midX, prev.y, midX, curr.y, curr.x, curr.y)
                    }
                }
                drawPath(
                    path = ridgePath,
                    color = ridgeColor,
                    style = Stroke(
                        width = 2.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )
            }
        }

        // Back Z-plane: Upload 3D bars (cyan/blue accent)
        drawExtruded3DSeries(
            values = upNorm,
            depthT = 0.54f,
            maxLiftPx = h * 0.38f,
            frontColorTop = Color(0xFF39B7FF).copy(alpha = if (isConnected) 0.78f else 0.45f),
            frontColorBottom = Color(0xFF0F4C81).copy(alpha = if (isConnected) 0.55f else 0.28f),
            sideColor = Color(0xFF0A3458).copy(alpha = if (isConnected) 0.72f else 0.35f),
            topCapColor = Color(0xFF9CE0FF).copy(alpha = if (isConnected) 0.85f else 0.48f),
            ridgeColor = Color(0xFF53C6FF).copy(alpha = if (isConnected) 0.90f else 0.45f),
        )

        // Front Z-plane: Download 3D bars (emerald neon accent)
        drawExtruded3DSeries(
            values = downNorm,
            depthT = 0.82f,
            maxLiftPx = h * 0.48f,
            frontColorTop = EmeraldBright.copy(alpha = if (isConnected) 0.88f else 0.52f),
            frontColorBottom = EmeraldDeep.copy(alpha = if (isConnected) 0.68f else 0.32f),
            sideColor = Color(0xFF004714).copy(alpha = if (isConnected) 0.82f else 0.40f),
            topCapColor = Color(0xFFB5FFBE).copy(alpha = if (isConnected) 0.92f else 0.55f),
            ridgeColor = EmeraldBright.copy(alpha = if (isConnected) 0.96f else 0.55f),
        )
    }
}

private fun normalizeSpeedSeries(
    raw: List<Long>,
    targetCount: Int,
    phase: Float,
    isConnected: Boolean,
    isConnecting: Boolean,
    offsetRad: Float,
): List<Float> {
    val padded = if (raw.size >= targetCount) {
        raw.takeLast(targetCount)
    } else {
        List(targetCount - raw.size) { 0L } + raw
    }
    val peakBps = max(padded.maxOrNull() ?: 0L, 64_000L).toFloat()
    val useLogScale = peakBps > 128_000f
    return padded.mapIndexed { idx, bps ->
        val idleWave = 0.14f + 0.09f * (0.5f + 0.5f * sin(phase + idx * 0.52f + offsetRad))
        val connectingPulse = if (isConnecting) {
            0.22f + 0.25f * (0.5f + 0.5f * sin(phase * 1.4f + idx * 0.65f + offsetRad))
        } else {
            0f
        }
        val measured = if (bps <= 0L) {
            0f
        } else if (useLogScale) {
            (ln((bps + 1024f).toDouble()) / ln((peakBps + 1024f).toDouble())).toFloat().coerceIn(0.18f, 1f)
        } else {
            (bps.toFloat() / peakBps).coerceIn(0.18f, 1f)
        }
        when {
            isConnected && bps > 0L -> max(measured, idleWave * 0.9f)
            isConnected -> 0.20f + 0.14f * (0.5f + 0.5f * sin(phase + idx * 0.6f + offsetRad))
            isConnecting -> connectingPulse
            else -> idleWave
        }
    }
}

@Composable
fun AtNetEmblem(
    size: Dp = 118.dp,
    isConnected: Boolean = false,
) {
    val ringColor = if (isConnected) EmeraldBright else Color.White
    Box(
        modifier = Modifier
            .size(size)
            .shadow(14.dp, CircleShape, ambientColor = EmeraldPrimary.copy(alpha = 0.35f))
            .clip(CircleShape)
            .background(
                Brush.linearGradient(
                    colors = listOf(EmeraldBright, EmeraldPrimary, EmeraldDeep),
                ),
            )
            .border(3.dp, ringColor.copy(alpha = 0.9f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val path = Path().apply {
                moveTo(0f, this@Canvas.size.height * 0.64f)
                quadraticTo(
                    this@Canvas.size.width * 0.5f,
                    this@Canvas.size.height * 0.48f,
                    this@Canvas.size.width,
                    this@Canvas.size.height * 0.64f,
                )
                lineTo(this@Canvas.size.width, this@Canvas.size.height)
                lineTo(0f, this@Canvas.size.height)
                close()
            }
            drawPath(path, color = Color(0xFF003B11).copy(alpha = 0.72f))
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(top = 6.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.WifiTethering,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.85f),
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = "AT",
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 34.sp,
                lineHeight = 34.sp,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "NET VPN",
                color = Color(0xFFB5FFB8),
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                letterSpacing = 1.sp,
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}
