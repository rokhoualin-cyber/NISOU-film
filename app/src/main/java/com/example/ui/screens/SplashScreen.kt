package com.example.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.ui.components.NisouLuxuryAnimatedLogo
import com.example.ui.theme.EmeraldAbyss
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.GoldBright
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.RoyalDeep
import com.example.ui.theme.RoyalMidnight
import com.example.ui.theme.SilverBright
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

const val SPLASH_DURATION_MS = 5000L

/**
 * Ultra-luxury animated 5-second NISOU4K Splash Screen.
 * - Showcases the sculpted champagne-gold & emerald N-play prism emblem with rotating light sweep
 *   and diagonal specular shimmer over a modern royal sapphire backdrop.
 * - Staggered wordmark entrance (`NISOU4K` / `ROYAL CINEMA`) smoothly fades out at 5,000 ms.
 */
@Composable
fun SplashScreen(onFinished: () -> Unit) {
    val currentOnFinished by rememberUpdatedState(onFinished)
    val scale = remember { Animatable(0.78f) }
    val alpha = remember { Animatable(0f) }
    val glowAlpha = remember { Animatable(0f) }
    val titleAlpha = remember { Animatable(0f) }
    val titleOffsetY = remember { Animatable(18f) }
    var completed by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val startMs = System.currentTimeMillis()
        launch {
            alpha.animateTo(1f, tween(durationMillis = 820, easing = FastOutSlowInEasing))
        }
        launch {
            scale.animateTo(1.0f, tween(durationMillis = 1100, easing = FastOutSlowInEasing))
        }
        launch {
            glowAlpha.animateTo(0.48f, tween(durationMillis = 1350, easing = FastOutSlowInEasing))
        }
        launch {
            delay(360L)
            launch { titleAlpha.animateTo(1f, tween(durationMillis = 760, easing = FastOutSlowInEasing)) }
            titleOffsetY.animateTo(0f, tween(durationMillis = 760, easing = FastOutSlowInEasing))
        }

        val fadeOutStart = SPLASH_DURATION_MS - 380L
        val elapsedBeforeFade = System.currentTimeMillis() - startMs
        val waitBeforeFade = (fadeOutStart - elapsedBeforeFade).coerceAtLeast(0L)
        if (waitBeforeFade > 0L) delay(waitBeforeFade)

        launch { scale.animateTo(1.05f, tween(durationMillis = 380, easing = FastOutSlowInEasing)) }
        launch { titleAlpha.animateTo(0f, tween(durationMillis = 320, easing = FastOutSlowInEasing)) }
        alpha.animateTo(0f, tween(durationMillis = 380, easing = FastOutSlowInEasing))

        val remaining = (SPLASH_DURATION_MS - (System.currentTimeMillis() - startMs)).coerceAtLeast(0L)
        if (remaining > 0L) delay(remaining)

        if (!completed) {
            completed = true
            currentOnFinished()
        }
    }

    val previewBackdrop = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_cinema_bg_royal)
    } else null

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF061228), RoyalMidnight, EmeraldAbyss)
                )
            )
            .testTag("splash_screen")
    ) {
        AsyncImage(
            model = R.drawable.img_cinema_bg_royal,
            contentDescription = null,
            placeholder = previewBackdrop,
            error = previewBackdrop,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .alpha(0.32f)
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0xFF061228).copy(alpha = 0.72f),
                            RoyalDeep.copy(alpha = 0.45f),
                            Color(0xFF061228).copy(alpha = 0.86f)
                        )
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .alpha(glowAlpha.value)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            GoldPrimary.copy(alpha = 0.24f),
                            EmeraldGlow.copy(alpha = 0.08f),
                            Color.Transparent
                        ),
                        center = Offset.Unspecified,
                        radius = minOf(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()) * 0.65f
                    )
                )
        )

        val logoSize = (min(maxWidth, maxHeight) * 0.42f).coerceIn(152.dp, 260.dp)
        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            NisouLuxuryAnimatedLogo(
                size = logoSize,
                animated = true,
                modifier = Modifier
                    .alpha(alpha.value)
                    .scale(scale.value)
                    .testTag("splash_logo")
            )
            Spacer(Modifier.height(22.dp))
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .alpha(titleAlpha.value)
                    .offset(y = titleOffsetY.value.dp)
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = "NISOU",
                            style = MaterialTheme.typography.headlineLarge,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 5.sp,
                            color = SilverBright
                        )
                        Text(
                            text = "4K",
                            style = MaterialTheme.typography.headlineLarge,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 3.sp,
                            color = GoldBright
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "ROYAL CINEMA",
                    style = MaterialTheme.typography.labelMedium,
                    letterSpacing = 4.sp,
                    color = EmeraldGlow.copy(alpha = 0.92f)
                )
            }
        }
    }
}
