package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.GoldBright
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.RoyalMidnight

/**
 * NISOU4K luxury sculpted N-play prism emblem.
 *
 * - In hero moments (`animated = true`, such as SplashScreen and ExitConfirmDialog), displays
 *   a precision rotating champagne-gold & emerald light-ring, gentle breathing aura, and diagonal
 *   platinum specular shimmer sweeping across the monogram.
 * - In headers/rails (`animated = false`), renders a razor-sharp static gold-rimmed medallion
 *   with zero idle GPU/CPU overhead.
 */
@Composable
fun NisouLuxuryAnimatedLogo(
    size: Dp = 44.dp,
    animated: Boolean = false,
    modifier: Modifier = Modifier
) {
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_nisou_luxury_emblem)
    } else {
        null
    }

    val ringAngle: Float
    val pulse: Float
    val shimmerProgress: Float
    if (animated) {
        val transition = rememberInfiniteTransition(label = "nisou_luxury_logo")
        val animAngle by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 5200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "logo_ring_angle"
        )
        val animPulse by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "logo_pulse"
        )
        val animShimmer by transition.animateFloat(
            initialValue = -0.6f,
            targetValue = 1.6f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2800, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "logo_shimmer"
        )
        ringAngle = animAngle
        pulse = animPulse
        shimmerProgress = animShimmer
    } else {
        ringAngle = 0f
        pulse = 0.5f
        shimmerProgress = -1f
    }

    val ringPadding = (size * 0.085f).coerceAtLeast(2.dp)
    val strokePxFactor = if (size >= 96.dp) 3.2f else 1.8f

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        if (animated) {
            // Soft outer royal champagne & emerald aura halo + precision rotating light-sweep arc
            Canvas(modifier = Modifier.fillMaxSize()) {
                val r = this.size.minDimension / 2f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            GoldPrimary.copy(alpha = 0.24f + 0.14f * pulse),
                            EmeraldGlow.copy(alpha = 0.10f + 0.06f * pulse),
                            Color.Transparent
                        ),
                        center = center,
                        radius = r
                    ),
                    radius = r,
                    center = center
                )
                // Fine static silver-gold base ring
                val ringRadius = r - strokePxFactor.dp.toPx() * 0.6f
                drawCircle(
                    color = GoldPrimary.copy(alpha = 0.26f),
                    radius = ringRadius,
                    center = center,
                    style = Stroke(width = 1.dp.toPx())
                )
                // Rotating dual-tone specular sweep arcs
                val arcStroke = strokePxFactor.dp.toPx()
                val arcSize = androidx.compose.ui.geometry.Size(ringRadius * 2f, ringRadius * 2f)
                val arcTopLeft = Offset(center.x - ringRadius, center.y - ringRadius)
                rotate(degrees = ringAngle, pivot = center) {
                    drawArc(
                        brush = Brush.sweepGradient(
                            colors = listOf(
                                Color.Transparent,
                                GoldPrimary.copy(alpha = 0.35f),
                                GoldBright,
                                Color.White.copy(alpha = 0.92f),
                                EmeraldGlow,
                                Color.Transparent
                            )
                        ),
                        startAngle = 0f,
                        sweepAngle = 128f,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = arcStroke, cap = StrokeCap.Round)
                    )
                    drawArc(
                        brush = Brush.sweepGradient(
                            colors = listOf(
                                Color.Transparent,
                                EmeraldGlow.copy(alpha = 0.85f),
                                GoldPrimary,
                                Color.Transparent
                            )
                        ),
                        startAngle = 195f,
                        sweepAngle = 82f,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = arcStroke * 0.72f, cap = StrokeCap.Round)
                    )
                }
            }
        }

        val innerModifier = Modifier
            .fillMaxSize()
            .padding(if (animated) ringPadding else 0.dp)
            .clip(CircleShape)
            .background(RoyalMidnight)
            .border(
                width = if (animated) 1.dp else 1.2.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        GoldBright.copy(alpha = 0.88f),
                        EmeraldGlow.copy(alpha = 0.55f),
                        GoldPrimary.copy(alpha = 0.75f)
                    )
                ),
                shape = CircleShape
            )
            .then(
                if (animated) {
                    Modifier
                        .graphicsLayer {
                            val s = 0.985f + 0.03f * pulse
                            scaleX = s
                            scaleY = s
                        }
                        .drawWithContent {
                            drawContent()
                            // Subtle diagonal platinum-gold specular sheen across the monogram
                            val w = this.size.width
                            val h = this.size.height
                            val bandStart = w * shimmerProgress
                            val bandWidth = w * 0.42f
                            drawRect(
                                brush = Brush.linearGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        Color.White.copy(alpha = 0.22f),
                                        GoldBright.copy(alpha = 0.14f),
                                        Color.Transparent
                                    ),
                                    start = Offset(bandStart - bandWidth, 0f),
                                    end = Offset(bandStart, h)
                                )
                            )
                        }
                } else {
                    Modifier
                }
            )

        AsyncImage(
            model = R.drawable.img_nisou_luxury_emblem,
            contentDescription = "NISOU4K",
            placeholder = previewPainter,
            error = previewPainter,
            contentScale = ContentScale.Crop,
            modifier = innerModifier
        )
    }
}
