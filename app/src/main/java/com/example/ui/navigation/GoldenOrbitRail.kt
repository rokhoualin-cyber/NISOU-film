package com.example.ui.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.core.model.AppSection
import com.example.ui.components.NisouLogoMark
import com.example.ui.theme.GoldBright
import com.example.ui.theme.GoldDim
import com.example.ui.theme.GoldOrbitBright
import com.example.ui.theme.GoldOrbitDeep
import com.example.ui.theme.GoldOrbitFlash
import com.example.ui.theme.GoldOrbitFocusedFill
import com.example.ui.theme.GoldOrbitPressedFill
import com.example.ui.theme.GoldOrbitSelectedFill
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.OrbitBackdropBottom
import com.example.ui.theme.OrbitBackdropMid
import com.example.ui.theme.OrbitBackdropTop
import com.example.ui.theme.OrbitDisabledGray
import com.example.ui.theme.OrbitGlassInner
import com.example.ui.theme.OrbitGlassSheen
import com.example.ui.theme.OrbitNormalSilver
import com.example.ui.theme.SilverBright
import com.example.ui.theme.SilverHairline
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Exclusive Right-Side Golden Orbit Navigation Rail for Android TV, Google TV, and Tablets.
 *
 * Features:
 * - Always anchored to the physical RIGHT edge across Arabic (RTL), French, and English (LTR).
 * - Semi-circular / capsule glassmorphic navigation orbs for all 20 AppSection entries in exact order.
 * - Single shared rotation clock driving the luminous Golden Orbit ring ONLY around the focused orb
 *   (the icon itself remains completely steady and upright).
 * - Five strictly separated visual states: Normal, Focused, Selected, Pressed, and Disabled.
 * - Smooth vertical scroll position indicator + current index counter (e.g., 01 / 20).
 * - Floating section title capsule emerging to the left on D-pad focus with zero layout jumping
 *   and vertical screen-bounds clamping.
 */
@Composable
fun GoldenOrbitRightRail(
    currentSection: AppSection,
    contentLayoutDirection: LayoutDirection,
    onSelect: (AppSection) -> Unit,
    restoreFocusSignal: Int,
    disabledSections: Set<AppSection> = emptySet(),
    modifier: Modifier = Modifier
) {
    val allSections = remember { AppSection.entries }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    // Single lightweight shared orbit clock (only rendered on the focused item)
    val orbitTransition = rememberInfiniteTransition(label = "golden_orbit_clock")
    val orbitAngle by orbitTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "golden_orbit_angle"
    )
    val shimmerPulse by orbitTransition.animateFloat(
        initialValue = 0.72f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "golden_orbit_pulse"
    )

    // Focus bookkeeping to preserve exact focus & prevent jumps on fast D-pad moves or Back
    val focusRequesters = remember {
        allSections.associateWith { FocusRequester() }
    }
    var focusedSection by remember { mutableStateOf<AppSection?>(null) }
    var lastFocusedSection by remember { mutableStateOf(currentSection) }
    val itemCentersRootY = remember { mutableStateMapOf<AppSection, Float>() }
    var railRootTopY by remember { mutableFloatStateOf(0f) }
    var railContainerHeightPx by remember { mutableIntStateOf(0) }

    val highlightedIndex by remember(focusedSection, currentSection) {
        derivedStateOf {
            allSections.indexOf(focusedSection ?: currentSection).coerceAtLeast(0)
        }
    }

    fun moveFocusToIndex(targetIndex: Int) {
        if (targetIndex !in allSections.indices) return
        val target = allSections[targetIndex]
        lastFocusedSection = target
        val isComposed = listState.layoutInfo.visibleItemsInfo.any { it.index == targetIndex }
        if (isComposed) {
            val moved = runCatching { focusRequesters[target]?.requestFocus(); true }.getOrDefault(false)
            if (moved) return
        }
        scope.launch {
            listState.scrollToItem(targetIndex)
            withFrameNanos { }
            runCatching { focusRequesters[target]?.requestFocus() }
        }
    }

    // Keep the selected section visible when changed externally (e.g., voice command / deep link)
    LaunchedEffect(currentSection) {
        lastFocusedSection = currentSection
        val targetIndex = allSections.indexOf(currentSection)
        if (targetIndex >= 0) {
            val isVisible = listState.layoutInfo.visibleItemsInfo.any { it.index == targetIndex }
            if (!isVisible) {
                listState.animateScrollToItem((targetIndex - 2).coerceAtLeast(0))
            }
        }
    }

    // Restore focus cleanly to the active/last focused orb when returning from a sub-screen or Back
    LaunchedEffect(restoreFocusSignal) {
        if (restoreFocusSignal > 0) {
            val target = lastFocusedSection
            val targetIndex = allSections.indexOf(target).coerceAtLeast(0)
            listState.scrollToItem((targetIndex - 2).coerceAtLeast(0))
            delay(40)
            runCatching { focusRequesters[target]?.requestFocus() }
        }
    }

    // Outer overlay box is always LTR so the dock stays strictly on the physical RIGHT edge
    // while allowing the floating label pill to expand cleanly to the LEFT over the cinema canvas.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(
            modifier = modifier
                .fillMaxHeight()
                .onGloballyPositioned {
                    railContainerHeightPx = it.size.height
                    railRootTopY = it.positionInRoot().y
                },
            contentAlignment = Alignment.CenterEnd
        ) {
            // Floating section name capsule anchored to the LEFT of the focused semi-circular orb
            val labelSection = focusedSection
            AnimatedVisibility(
                visible = labelSection != null,
                enter = fadeIn(tween(150)) + slideInHorizontally(
                    initialOffsetX = { it / 3 },
                    animationSpec = spring(stiffness = 520f, dampingRatio = 0.82f)
                ),
                exit = fadeOut(tween(120)) + slideOutHorizontally(
                    targetOffsetX = { it / 3 },
                    animationSpec = tween(120)
                ),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 106.dp)
                    .offset {
                        val pillHeightPx = with(density) { 46.dp.roundToPx() }
                        val minPadPx = with(density) { 18.dp.roundToPx() }
                        val maxY = (railContainerHeightPx - pillHeightPx - minPadPx).coerceAtLeast(minPadPx)
                        val rawCenter = labelSection?.let { itemCentersRootY[it]?.minus(railRootTopY) } ?: (railContainerHeightPx / 2f)
                        val clampedY = (rawCenter - pillHeightPx / 2f).roundToInt().coerceIn(minPadPx, maxY)
                        IntOffset(x = 0, y = clampedY)
                    }
            ) {
                labelSection?.let { sec ->
                    val isSecSelected = currentSection == sec
                    CompositionLocalProvider(LocalLayoutDirection provides contentLayoutDirection) {
                        GoldenOrbitLabelCapsule(
                            title = stringResource(sec.titleRes),
                            positionText = "${(allSections.indexOf(sec) + 1).toString().padStart(2, '0')} / ${allSections.size}",
                            isSelected = isSecSelected
                        )
                    }
                }
            }

            // Glassmorphic semi-circular right-edge dock
            Box(
                modifier = Modifier
                    .width(98.dp)
                    .fillMaxHeight()
                    .padding(top = 12.dp, bottom = 12.dp, start = 4.dp)
                    .clip(RoundedCornerShape(topStart = 38.dp, bottomStart = 38.dp))
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(OrbitBackdropTop, OrbitBackdropMid, OrbitBackdropBottom)
                        )
                    )
                    .drawBehind {
                        // Subtle left-side inner glass sheen + fine champagne gold hairline rim
                        drawLine(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    OrbitGlassSheen,
                                    GoldOrbitDeep.copy(alpha = 0.52f),
                                    OrbitGlassSheen,
                                    Color.Transparent
                                )
                            ),
                            start = Offset(1.5f, 28f),
                            end = Offset(1.5f, size.height - 28f),
                            strokeWidth = 2f
                        )
                        // Faint inner radial warmth near top brand emblem
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(GoldPrimary.copy(alpha = 0.12f), Color.Transparent),
                                center = Offset(size.width * 0.5f, 48f),
                                radius = size.width * 1.1f
                            ),
                            radius = size.width * 1.1f,
                            center = Offset(size.width * 0.5f, 48f)
                        )
                    }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = 14.dp, bottom = 12.dp, start = 4.dp, end = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Brand emblem at top
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(OrbitGlassInner)
                            .border(1.dp, GoldOrbitDeep.copy(alpha = 0.45f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        NisouLogoMark(34.dp)
                    }

                    Spacer(Modifier.height(10.dp))

                    // Delicate golden separator dot row
                    Box(
                        modifier = Modifier
                            .width(34.dp)
                            .height(1.dp)
                            .background(
                                Brush.horizontalGradient(
                                    listOf(Color.Transparent, GoldOrbitDeep.copy(alpha = 0.65f), Color.Transparent)
                                )
                            )
                    )

                    Spacer(Modifier.height(6.dp))

                    // Scrollable 20-item capsule list paired with slim right-edge position indicator
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .onGloballyPositioned { /* tracked per item below */ }
                        ) {
                            itemsIndexed(
                                items = allSections,
                                key = { _, sec -> sec.route }
                            ) { index, sec ->
                                val showGroupDivider = index > 0 && allSections[index - 1].group != sec.group
                                val isSelected = currentSection == sec
                                val isDisabled = sec in disabledSections

                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.onGloballyPositioned { coords ->
                                        itemCentersRootY[sec] = coords.positionInRoot().y + coords.size.height / 2f
                                    }
                                ) {
                                    if (showGroupDivider) {
                                        Box(
                                            modifier = Modifier
                                                .padding(bottom = 8.dp)
                                                .width(24.dp)
                                                .height(1.dp)
                                                .background(SilverHairline)
                                        )
                                    }
                                    GoldenOrbitNavOrb(
                                        section = sec,
                                        isSelected = isSelected,
                                        isEnabled = !isDisabled,
                                        orbitAngle = orbitAngle,
                                        shimmerPulse = shimmerPulse,
                                        focusRequester = focusRequesters[sec] ?: FocusRequester.Default,
                                        onMoveUp = {
                                            if (index > 0) moveFocusToIndex(index - 1)
                                            true
                                        },
                                        onMoveDown = {
                                            if (index < allSections.lastIndex) moveFocusToIndex(index + 1)
                                            true
                                        },
                                        onFocused = {
                                            focusedSection = sec
                                            lastFocusedSection = sec
                                            scope.launch {
                                                // Gently keep focused item centered away from rail edges
                                                val layout = listState.layoutInfo
                                                val itemInfo = layout.visibleItemsInfo.firstOrNull { it.index == index }
                                                if (itemInfo != null) {
                                                    val topMargin = layout.viewportStartOffset + with(density) { 28.dp.roundToPx() }
                                                    val bottomMargin = layout.viewportEndOffset - with(density) { 28.dp.roundToPx() }
                                                    if (itemInfo.offset < topMargin || itemInfo.offset + itemInfo.size > bottomMargin) {
                                                        listState.animateScrollToItem((index - 2).coerceAtLeast(0))
                                                    }
                                                }
                                            }
                                        },
                                        onUnfocused = {
                                            if (focusedSection == sec) focusedSection = null
                                        },
                                        onActivate = { onSelect(sec) }
                                    )
                                }
                            }
                        }

                        // Ultra-slim golden scroll position track on outer right edge
                        OrbitScrollIndicator(
                            listState = listState,
                            totalItems = allSections.size,
                            highlightedIndex = highlightedIndex,
                            modifier = Modifier
                                .padding(start = 2.dp, top = 12.dp, bottom = 12.dp)
                                .width(3.dp)
                                .fillMaxHeight()
                        )
                    }

                    Spacer(Modifier.height(6.dp))

                    // Compact position indicator (e.g., 01 / 20)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(OrbitGlassInner)
                            .border(0.75.dp, GoldOrbitDeep.copy(alpha = 0.35f), RoundedCornerShape(999.dp))
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "${(highlightedIndex + 1).toString().padStart(2, '0')}/${allSections.size}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (focusedSection != null) GoldOrbitBright else GoldPrimary.copy(alpha = 0.85f)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Single semi-circular / capsule navigation orb with strictly distinct states:
 * - Normal: calm silver icon over subtle translucent dark glass.
 * - Focused: bright luminous gold, smooth scale-up, continuously rotating Golden Orbit ring.
 * - Selected: deep antique gold icon + warm dark obsidian inner fill + static deep-gold rim + anchor dot.
 * - Pressed (OK / Enter / Tap): short brilliant gold flash + expanding radial pulse wave.
 * - Disabled: dimmed gray, non-focusable.
 */
@Composable
private fun GoldenOrbitNavOrb(
    section: AppSection,
    isSelected: Boolean,
    isEnabled: Boolean,
    orbitAngle: Float,
    shimmerPulse: Float,
    focusRequester: FocusRequester,
    onMoveUp: () -> Boolean,
    onMoveDown: () -> Boolean,
    onFocused: () -> Unit,
    onUnfocused: () -> Unit,
    onActivate: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val interactionSource = remember { MutableInteractionSource() }
    val pointerPressed by interactionSource.collectIsPressedAsState()
    var isFocused by remember { mutableStateOf(false) }
    var okFlashActive by remember { mutableStateOf(false) }
    val pulseProgress = remember { Animatable(0f) }

    val isPressed = pointerPressed || okFlashActive

    fun triggerActivate() {
        if (!isEnabled) return
        scope.launch {
            okFlashActive = true
            pulseProgress.snapTo(0f)
            pulseProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing)
            )
            okFlashActive = false
        }
        onActivate()
    }

    // Distinct smooth scale per state (icon itself NEVER rotates)
    val targetScale = when {
        !isEnabled -> 0.96f
        isPressed -> 1.04f
        isFocused -> 1.12f
        isSelected -> 1.04f
        else -> 1f
    }
    val animatedScale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = spring(stiffness = 480f, dampingRatio = 0.72f),
        label = "orb_scale"
    )

    // Distinct icon tint per state
    val targetIconColor = when {
        !isEnabled -> OrbitDisabledGray
        isPressed -> GoldOrbitFlash
        isFocused -> GoldOrbitBright
        isSelected -> GoldOrbitDeep
        else -> OrbitNormalSilver
    }
    val iconColor by animateColorAsState(
        targetValue = targetIconColor,
        animationSpec = tween(durationMillis = 150),
        label = "orb_icon_color"
    )

    // Distinct inner background fill per state
    val targetBgColor = when {
        !isEnabled -> OrbitGlassInner.copy(alpha = 0.03f)
        isPressed -> GoldOrbitPressedFill
        isFocused -> GoldOrbitFocusedFill
        isSelected -> GoldOrbitSelectedFill
        else -> OrbitGlassInner
    }
    val innerBg by animateColorAsState(
        targetValue = targetBgColor,
        animationSpec = tween(durationMillis = 160),
        label = "orb_inner_bg"
    )

    val label = stringResource(section.titleRes)

    // Reserve outer 68.dp container so the Golden Orbit glow & 1.12x scale NEVER clip
    Box(
        modifier = Modifier
            .size(64.dp)
            .semantics { selected = isSelected }
            .focusRequester(focusRequester)
            .onFocusChanged { state ->
                val nowFocused = state.isFocused
                isFocused = nowFocused
                if (nowFocused) onFocused() else onUnfocused()
            }
            .onPreviewKeyEvent { event ->
                if (!isEnabled) return@onPreviewKeyEvent false
                if (event.type == KeyEventType.KeyDown) {
                    when (event.key) {
                        Key.DirectionUp -> onMoveUp()
                        Key.DirectionDown -> onMoveDown()
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                            triggerActivate()
                            true
                        }
                        else -> false
                    }
                } else {
                    false
                }
            }
            .focusable(enabled = isEnabled, interactionSource = interactionSource)
            .clickable(
                enabled = isEnabled,
                role = Role.Tab,
                interactionSource = interactionSource,
                indication = null, // Custom golden pulse ripple replaces default rectangle
                onClick = ::triggerActivate
            )
            .testTag("nav_section_${section.route}"),
        contentAlignment = Alignment.Center
    ) {
        // Layer 1: Independent rotating Golden Orbit ring + soft halo + OK expanding pulse
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .scale(animatedScale)
        ) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val orbRadius = size.minDimension * 0.37f
            val orbitRadius = orbRadius + 4.dp.toPx()

            // Soft Gold Glow ONLY when Focused or Pressed
            if (isFocused || isPressed) {
                val glowAlpha = if (isPressed) 0.42f else 0.24f * shimmerPulse
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            GoldOrbitBright.copy(alpha = glowAlpha),
                            GoldPrimary.copy(alpha = glowAlpha * 0.4f),
                            Color.Transparent
                        ),
                        center = center,
                        radius = size.minDimension * 0.52f
                    ),
                    radius = size.minDimension * 0.52f,
                    center = center
                )
            }

            // Static deep-gold aura ring for Selected (distinct from rotating Focus ring)
            if (isSelected && !isFocused) {
                drawCircle(
                    color = GoldOrbitDeep.copy(alpha = 0.62f),
                    radius = orbRadius + 1.5.dp.toPx(),
                    center = center,
                    style = Stroke(width = 1.6.dp.toPx())
                )
            }

            // Subtle hairline glass ring for Normal state
            if (!isSelected && !isFocused && isEnabled) {
                drawCircle(
                    color = SilverHairline.copy(alpha = 0.45f),
                    radius = orbRadius,
                    center = center,
                    style = Stroke(width = 0.9.dp.toPx())
                )
            }

            // Rotating Golden Orbit ring strictly around the Focused orb (icon does NOT rotate!)
            if (isFocused) {
                // Dark gold track ring for precision contrast
                drawCircle(
                    color = GoldDim.copy(alpha = 0.26f),
                    radius = orbitRadius,
                    center = center,
                    style = Stroke(width = 2.dp.toPx())
                )

                rotate(degrees = orbitAngle, pivot = center) {
                    val cometBrush = Brush.sweepGradient(
                        colorStops = arrayOf(
                            0.00f to Color.Transparent,
                            0.35f to GoldDim.copy(alpha = 0.18f),
                            0.62f to GoldPrimary.copy(alpha = 0.78f),
                            0.84f to GoldOrbitBright,
                            0.94f to GoldOrbitFlash,
                            1.00f to Color.Transparent
                        ),
                        center = center
                    )
                    drawCircle(
                        brush = cometBrush,
                        radius = orbitRadius,
                        center = center,
                        style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
                    )

                    // Opposite specular glint arc for luxury orbital symmetry
                    drawArc(
                        color = GoldOrbitBright.copy(alpha = 0.58f),
                        startAngle = 125f,
                        sweepAngle = 42f,
                        useCenter = false,
                        topLeft = Offset(center.x - orbitRadius, center.y - orbitRadius),
                        size = Size(orbitRadius * 2f, orbitRadius * 2f),
                        style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round)
                    )

                    // Luminous orbiting spark node at head of sweep
                    drawCircle(
                        color = GoldOrbitFlash,
                        radius = 2.6.dp.toPx(),
                        center = Offset(center.x + orbitRadius, center.y)
                    )
                }
            }

            // Expanding golden confirmation Pulse on OK / Enter / Tap
            val p = pulseProgress.value
            if (p > 0f && p < 1f) {
                val pulseRadius = orbRadius + (size.minDimension * 0.16f) * p
                drawCircle(
                    color = GoldOrbitFlash.copy(alpha = (1f - p) * 0.75f),
                    radius = pulseRadius,
                    center = center,
                    style = Stroke(width = (3.2f * (1f - p) + 0.6f).dp.toPx())
                )
            }
        }

        // Layer 2: Semi-circular / capsule inner glass button housing the UPRIGHT icon
        Box(
            modifier = Modifier
                .size(48.dp)
                .scale(animatedScale)
                .clip(CircleShape)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            innerBg.copy(alpha = if (isFocused || isSelected || isPressed) 0.92f else 0.55f),
                            innerBg.copy(alpha = if (isFocused || isSelected || isPressed) 0.78f else 0.35f)
                        )
                    )
                )
                .alpha(if (isEnabled) 1f else 0.45f),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = section.icon,
                contentDescription = label,
                tint = iconColor,
                modifier = Modifier.size(if (isFocused) 24.dp else 22.dp)
            )
        }

        // Layer 3: Selected anchor dot on the right shoulder of the orb
        if (isSelected) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 1.dp)
                    .size(width = 3.5.dp, height = 14.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (isFocused) GoldOrbitBright else GoldOrbitDeep)
            )
        }
    }
}

@Composable
private fun GoldenOrbitLabelCapsule(
    title: String,
    positionText: String,
    isSelected: Boolean
) {
    Row(
        modifier = Modifier
            .height(46.dp)
            .clip(RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp, topEnd = 12.dp, bottomEnd = 12.dp))
            .background(
                Brush.horizontalGradient(
                    listOf(
                        OrbitBackdropTop.copy(alpha = 0.96f),
                        if (isSelected) GoldOrbitSelectedFill.copy(alpha = 0.96f) else OrbitBackdropMid.copy(alpha = 0.95f)
                    )
                )
            )
            .border(
                width = 1.dp,
                brush = Brush.horizontalGradient(
                    listOf(GoldOrbitBright.copy(alpha = 0.78f), GoldOrbitDeep.copy(alpha = 0.45f))
                ),
                shape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp, topEnd = 12.dp, bottomEnd = 12.dp)
            )
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = GoldOrbitBright,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = positionText,
            style = MaterialTheme.typography.labelSmall,
            color = SilverBright.copy(alpha = 0.7f),
            maxLines = 1
        )
    }
}

@Composable
private fun OrbitScrollIndicator(
    listState: LazyListState,
    totalItems: Int,
    highlightedIndex: Int,
    modifier: Modifier = Modifier
) {
    val thumbFraction by remember(listState, totalItems, highlightedIndex) {
        derivedStateOf {
            val layout = listState.layoutInfo
            val visibleCount = layout.visibleItemsInfo.size.coerceAtLeast(1)
            val ratio = (visibleCount.toFloat() / totalItems.toFloat()).coerceIn(0.14f, 1f)
            ratio
        }
    }
    val offsetFraction by remember(listState, totalItems, highlightedIndex) {
        derivedStateOf {
            if (totalItems <= 1) 0f
            else (highlightedIndex.toFloat() / (totalItems - 1).toFloat()).coerceIn(0f, 1f)
        }
    }
    val smoothOffset by animateFloatAsState(
        targetValue = offsetFraction,
        animationSpec = spring(stiffness = 380f, dampingRatio = 0.85f),
        label = "orbit_scroll_thumb"
    )

    Canvas(modifier = modifier) {
        val trackWidth = size.width
        drawRoundRect(
            color = SilverHairline.copy(alpha = 0.25f),
            cornerRadius = CornerRadius(trackWidth, trackWidth),
            size = size
        )
        val thumbHeight = (size.height * thumbFraction).coerceAtLeast(22f)
        val maxTop = (size.height - thumbHeight).coerceAtLeast(0f)
        val top = maxTop * smoothOffset
        drawRoundRect(
            brush = Brush.verticalGradient(listOf(GoldOrbitBright, GoldOrbitDeep)),
            topLeft = Offset(0f, top),
            size = Size(trackWidth, thumbHeight),
            cornerRadius = CornerRadius(trackWidth, trackWidth)
        )
    }
}

/**
 * Capsule-styled 20-section list for mobile modal drawer so phone users enjoy the same
 * Golden Orbit semi-circular identity and strictly distinct states.
 */
@Composable
fun GoldenOrbitDrawerList(
    currentSection: AppSection,
    onSelect: (AppSection) -> Unit
) {
    val allSections = remember { AppSection.entries }
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        itemsIndexed(items = allSections, key = { _, sec -> sec.route }) { index, sec ->
            val selected = currentSection == sec
            val showDivider = index > 0 && allSections[index - 1].group != sec.group
            val bgColor by animateColorAsState(
                targetValue = if (selected) GoldOrbitSelectedFill else Color.Transparent,
                label = "drawer_item_bg"
            )
            val borderColor by animateColorAsState(
                targetValue = if (selected) GoldOrbitDeep.copy(alpha = 0.72f) else Color.Transparent,
                label = "drawer_item_border"
            )
            val rowWidthPadding by animateDpAsState(
                targetValue = if (selected) 16.dp else 12.dp,
                label = "drawer_item_pad"
            )
            Column {
                if (showDivider) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp, horizontal = 14.dp)
                            .height(1.dp)
                            .background(SilverHairline)
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(bgColor)
                        .border(1.dp, borderColor, RoundedCornerShape(999.dp))
                        .clickable { onSelect(sec) }
                        .padding(horizontal = rowWidthPadding)
                        .testTag("nav_section_${sec.route}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(if (selected) GoldOrbitFocusedFill else OrbitGlassInner)
                            .border(
                                1.dp,
                                if (selected) GoldOrbitBright else SilverHairline.copy(alpha = 0.5f),
                                CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = sec.icon,
                            contentDescription = stringResource(sec.titleRes),
                            tint = if (selected) GoldOrbitBright else OrbitNormalSilver,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Text(
                        text = stringResource(sec.titleRes),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) GoldOrbitBright else SilverBright,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (selected) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(GoldBright)
                        )
                    }
                }
            }
        }
    }
}
