package com.example.ui.components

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.EmeraldBright
import com.example.ui.theme.EmeraldDeep
import com.example.ui.theme.EmeraldPrimary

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
