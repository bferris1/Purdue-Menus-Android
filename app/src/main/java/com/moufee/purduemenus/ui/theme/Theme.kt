package com.moufee.purduemenus.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color

/**
 * Builds the Material 3 scheme the menus screen is drawn from. Only the roles that M3 components
 * actually read are mapped; the rest of the palette lives in [MenusColors]. `surfaceTint` is
 * transparent on purpose — the design separates surfaces by tone, not by M3's tonal elevation
 * overlay, which would otherwise tint the warm neutrals with the gold accent.
 */
private fun MenusColors.toColorScheme(darkTheme: Boolean) = if (darkTheme) {
    darkColorScheme(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = mealBg,
        onPrimaryContainer = mealInk,
        secondary = accent,
        onSecondary = onAccent,
        secondaryContainer = mealBg,
        onSecondaryContainer = mealInk,
        tertiary = station,
        background = shell,
        onBackground = ink,
        surface = shell,
        onSurface = ink,
        surfaceVariant = card,
        onSurfaceVariant = muted,
        surfaceTint = Color.Transparent,
        outline = hairline,
        outlineVariant = divider,
        error = warn,
        onError = onWarn,
        inverseSurface = ink,
        inverseOnSurface = shell,
        inversePrimary = accent,
        scrim = scrim,
    )
} else {
    lightColorScheme(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = mealBg,
        onPrimaryContainer = mealInk,
        secondary = accent,
        onSecondary = onAccent,
        secondaryContainer = mealBg,
        onSecondaryContainer = mealInk,
        tertiary = station,
        background = shell,
        onBackground = ink,
        surface = shell,
        onSurface = ink,
        surfaceVariant = card,
        onSurfaceVariant = muted,
        surfaceTint = Color.Transparent,
        outline = hairline,
        outlineVariant = divider,
        error = warn,
        onError = onWarn,
        inverseSurface = ink,
        inverseOnSurface = shell,
        inversePrimary = accent,
        scrim = scrim,
    )
}

@Composable
fun MenusTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colors = if (darkTheme) DarkMenusColors else LightMenusColors
    CompositionLocalProvider(LocalMenusColors provides colors) {
        MaterialTheme(
            colorScheme = colors.toColorScheme(darkTheme),
            typography = MenusTypography,
            content = content,
        )
    }
}

/** Design tokens for the current theme, read as `MenusTheme.colors`. */
object MenusTheme {
    val colors: MenusColors
        @Composable
        @ReadOnlyComposable
        get() = LocalMenusColors.current
}
