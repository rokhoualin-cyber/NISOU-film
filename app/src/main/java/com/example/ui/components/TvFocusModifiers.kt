package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.GoldBright
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.SilverHairline

/**
 * Luminous champagne-gold TV focus ring with subtle elevation glow for Android TV & Google TV D-pad navigation.
 */
fun Modifier.tvFocusRing(
    shape: Shape = RoundedCornerShape(18.dp),
    focusedScale: Float = 1.04f,
    ringWidth: Dp = 2.5.dp,
    unfocusedBorder: Color = SilverHairline
): Modifier = composed {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isFocused) focusedScale else 1f,
        animationSpec = spring(stiffness = 460f, dampingRatio = 0.72f),
        label = "tv_focus_scale"
    )
    val borderColor by animateColorAsState(
        targetValue = if (isFocused) GoldBright else unfocusedBorder,
        label = "tv_focus_border"
    )
    val strokeWidth by animateDpAsState(
        targetValue = if (isFocused) ringWidth else 1.dp,
        label = "tv_focus_width"
    )
    val elevation by animateDpAsState(
        targetValue = if (isFocused) 14.dp else 0.dp,
        label = "tv_focus_shadow"
    )
    this
        .scale(scale)
        .shadow(elevation = elevation, shape = shape, ambientColor = GoldPrimary, spotColor = GoldBright)
        .border(width = strokeWidth, color = borderColor, shape = shape)
        .onFocusChanged { isFocused = it.isFocused }
        .focusable()
}

@Composable
fun tvFocusBorderColor(isFocused: Boolean): Color =
    if (isFocused) GoldPrimary else SilverHairline
