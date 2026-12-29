package com.example.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.ui.theme.EmeraldAbyss
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.GoldBright
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.RoyalMidnight
import com.example.ui.theme.SilverBright
import com.example.ui.theme.SilverHairline
import kotlinx.coroutines.delay

@Composable
fun SplashScreen(onFinished: () -> Unit) {
    val scale = remember { Animatable(0.8f) }
    val alpha = remember { Animatable(0f) }
    val progress = remember { Animatable(0f) }
    val previewPainter = if (LocalInspectionMode.current) painterResource(R.drawable.img_royal_splash) else null
    val logoPreview = if (LocalInspectionMode.current) painterResource(R.drawable.ic_royal_nisou4k) else null

    LaunchedEffect(Unit) {
        alpha.animateTo(1f, animationSpec = tween(550, easing = FastOutSlowInEasing))
        scale.animateTo(1f, animationSpec = tween(700, easing = FastOutSlowInEasing))
        progress.animateTo(1f, animationSpec = tween(780, easing = FastOutSlowInEasing))
        delay(220L)
        onFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(RoyalMidnight)
    ) {
        AsyncImage(
            model = R.drawable.img_royal_splash,
            contentDescription = null,
            placeholder = previewPainter,
            error = previewPainter,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .alpha(0.88f)
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            RoyalMidnight.copy(alpha = 0.35f),
                            RoyalMidnight.copy(alpha = 0.25f),
                            EmeraldAbyss.copy(alpha = 0.92f)
                        )
                    )
                )
        )

        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .alpha(alpha.value)
                .scale(scale.value)
                .padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(124.dp)
                    .shadow(24.dp, RoundedCornerShape(30.dp), ambientColor = GoldPrimary, spotColor = GoldBright)
                    .clip(RoundedCornerShape(30.dp))
                    .border(
                        2.dp,
                        Brush.linearGradient(listOf(GoldBright, SilverBright, EmeraldGlow)),
                        RoundedCornerShape(30.dp)
                    )
            ) {
                AsyncImage(
                    model = R.drawable.ic_royal_nisou4k,
                    contentDescription = "NISOU4K",
                    placeholder = logoPreview,
                    error = logoPreview,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Spacer(Modifier.height(26.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = "NISOU",
                    style = MaterialTheme.typography.displayLarge.copy(letterSpacing = 3.sp),
                    color = SilverBright,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "4K",
                    style = MaterialTheme.typography.displayLarge.copy(letterSpacing = 2.sp),
                    color = GoldPrimary,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.tagline),
                style = MaterialTheme.typography.bodyMedium,
                color = SilverBright.copy(alpha = 0.85f)
            )
            Spacer(Modifier.height(30.dp))
            LinearProgressIndicator(
                progress = { progress.value },
                color = GoldPrimary,
                trackColor = SilverHairline,
                modifier = Modifier
                    .width(190.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(999.dp))
            )
        }
    }
}
