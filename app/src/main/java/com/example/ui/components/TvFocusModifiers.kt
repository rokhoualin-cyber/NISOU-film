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
    unfocusedBorder: Color = SilverHairline,
    addFocusable: Boolean = false
): Modifier = composed {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isFocused) focusedScale else 1f,
        animationSpec = spring(stiffness = 520f, dampingRatio = 0.80f),
        label = "tv_focus_scale"
    )
    val base = this
        .then(
            if (isFocused) {
                Modifier
                    .scale(scale)
                    .shadow(elevation = 10.dp, shape = shape, ambientColor = GoldPrimary, spotColor = GoldBright)
                    .border(width = ringWidth, color = GoldBright, shape = shape)
            } else {
                Modifier.border(width = 1.dp, color = unfocusedBorder, shape = shape)
            }
        )
        .onFocusChanged { isFocused = it.isFocused || it.hasFocus }
    if (addFocusable) base.focusable() else base
}

@Composable
fun tvFocusBorderColor(isFocused: Boolean): Color =
    if (isFocused) GoldPrimary else SilverHairline
