package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.core.model.AppLanguage
import com.example.core.model.BackdropStyle

val NisouShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

private fun buildColorScheme(style: BackdropStyle) = when (style) {
    BackdropStyle.OBSIDIAN_GOLD -> darkColorScheme(
        primary = GoldPrimary,
        onPrimary = RoyalMidnight,
        primaryContainer = RoyalSurfaceElevated,
        onPrimaryContainer = GoldBright,
        secondary = EmeraldGlow,
        onSecondary = RoyalMidnight,
        secondaryContainer = EmeraldSurface,
        onSecondaryContainer = SilverBright,
        tertiary = SilverBright,
        onTertiary = RoyalMidnight,
        background = RoyalMidnight,
        onBackground = TextPrimary,
        surface = RoyalDeep,
        onSurface = TextPrimary,
        surfaceVariant = RoyalSurface,
        onSurfaceVariant = TextSecondary,
        outline = SilverBorder,
        outlineVariant = SilverHairline,
        error = StatusError,
        onError = RoyalMidnight
    )
    BackdropStyle.MIDNIGHT_SAPPHIRE -> darkColorScheme(
        primary = SilverBright,
        onPrimary = RoyalMidnight,
        primaryContainer = RoyalSurfaceElevated,
        onPrimaryContainer = GoldBright,
        secondary = RoyalHighlight,
        onSecondary = RoyalMidnight,
        secondaryContainer = EmeraldDeep,
        onSecondaryContainer = TextPrimary,
        background = RoyalDeep,
        onBackground = TextPrimary,
        surface = RoyalDeep,
        onSurface = TextPrimary,
        surfaceVariant = RoyalSurface,
        onSurfaceVariant = TextSecondary,
        outline = SilverBorder,
        outlineVariant = SilverHairline,
        error = StatusError,
        onError = RoyalMidnight
    )
    BackdropStyle.CINEMA_ONYX -> darkColorScheme(
        primary = GoldBright,
        onPrimary = EmeraldAbyss,
        primaryContainer = EmeraldSurface,
        onPrimaryContainer = GoldBright,
        secondary = SilverPrimary,
        onSecondary = EmeraldAbyss,
        background = EmeraldAbyss,
        onBackground = TextPrimary,
        surface = EmeraldDeep,
        onSurface = TextPrimary,
        surfaceVariant = EmeraldSurface,
        onSurfaceVariant = TextSecondary,
        outline = SilverBorder,
        outlineVariant = SilverHairline,
        error = StatusError,
        onError = EmeraldAbyss
    )
}

@Composable
fun Nisou4kTheme(
    language: AppLanguage = AppLanguage.ARABIC,
    backdropStyle: BackdropStyle = BackdropStyle.OBSIDIAN_GOLD,
    content: @Composable () -> Unit
) {
    val direction = if (language == AppLanguage.ARABIC) LayoutDirection.Rtl else LayoutDirection.Ltr
    CompositionLocalProvider(LocalLayoutDirection provides direction) {
        MaterialTheme(
            colorScheme = buildColorScheme(backdropStyle),
            typography = buildNisouTypography(isArabic = language == AppLanguage.ARABIC),
            shapes = NisouShapes,
            content = content
        )
    }
}
