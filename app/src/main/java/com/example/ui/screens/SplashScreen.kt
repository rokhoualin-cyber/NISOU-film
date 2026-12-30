package com.example.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import com.example.R
import com.example.ui.theme.EmeraldAbyss
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.RoyalDeep
import com.example.ui.theme.RoyalMidnight
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

const val SPLASH_DURATION_MS = 5000L

/**
 * Minimal, cinematic 5-second NISOU4K Splash Screen.
 * - Displays the transparent NISOU4K emblem ALONE centered on the screen (no box, circle, border, or black square).
 * - Smooth, lightweight fade + scale entrance with a subtle royal/emerald/gold radial aura.
 * - Automatically transitions to Home after exactly 5,000 ms without repeating or stalling.
 */
@Composable
fun SplashScreen(onFinished: () -> Unit) {
    val currentOnFinished by rememberUpdatedState(onFinished)
    val scale = remember { Animatable(0.82f) }
    val alpha = remember { Animatable(0f) }
    val glowAlpha = remember { Animatable(0f) }
    var completed by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val startMs = System.currentTimeMillis()
        // Smooth entrance (~1100ms) running in parallel so total duration stays exactly 5000ms
        launch {
            alpha.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 900, easing = FastOutSlowInEasing)
            )
        }
        launch {
            scale.animateTo(
                targetValue = 1.0f,
                animationSpec = tween(durationMillis = 1200, easing = FastOutSlowInEasing)
            )
        }
        launch {
            glowAlpha.animateTo(
                targetValue = 0.42f,
                animationSpec = tween(durationMillis = 1400, easing = FastOutSlowInEasing)
            )
        }

        // Wait until 4650ms mark, then gentle 350ms settle/fade before exact 5000ms hand-off
        val fadeOutStart = SPLASH_DURATION_MS - 350L
        val elapsedBeforeFade = System.currentTimeMillis() - startMs
        val waitBeforeFade = (fadeOutStart - elapsedBeforeFade).coerceAtLeast(0L)
        if (waitBeforeFade > 0L) delay(waitBeforeFade)

        launch {
            scale.animateTo(
                targetValue = 1.04f,
                animationSpec = tween(durationMillis = 350, easing = FastOutSlowInEasing)
            )
        }
        alpha.animateTo(
            targetValue = 0f,
            animationSpec = tween(durationMillis = 350, easing = FastOutSlowInEasing)
        )

        val remaining = (SPLASH_DURATION_MS - (System.currentTimeMillis() - startMs)).coerceAtLeast(0L)
        if (remaining > 0L) delay(remaining)

        if (!completed) {
            completed = true
            currentOnFinished()
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(RoyalMidnight, RoyalDeep, EmeraldAbyss)
                )
            )
            .testTag("splash_screen")
    ) {
        // Subtle cinematic artwork backdrop tinted smoothly into NISOU4K royal/emerald palette
        Image(
            painter = painterResource(R.drawable.img_royal_splash),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .alpha(0.55f)
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            RoyalMidnight.copy(alpha = 0.62f),
                            RoyalDeep.copy(alpha = 0.38f),
                            EmeraldAbyss.copy(alpha = 0.78f)
                        )
                    )
                )
        )
        // Soft ambient champagne-gold radial light (NO square, circle border, or solid frame)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .alpha(glowAlpha.value)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            GoldPrimary.copy(alpha = 0.24f),
                            Color.Transparent
                        ),
                        center = Offset.Unspecified,
                        radius = (minOf(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()) * 0.62f)
                    )
                )
        )

        // Responsive emblem size for both smartphones and Android TV without distortion or clipping
        val logoSize = (min(maxWidth, maxHeight) * 0.42f).coerceIn(148.dp, 260.dp)
        Image(
            painter = painterResource(R.drawable.ic_royal_nisou4k),
            contentDescription = "NISOU4K",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .align(Alignment.Center)
                .size(logoSize)
                .alpha(alpha.value)
                .scale(scale.value)
                .testTag("splash_logo")
        )
    }
}
