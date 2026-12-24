package com.moufee.purduemenus.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material.darkColors
import androidx.compose.material.lightColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.material.MaterialTheme as MaterialTheme2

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

/**
 * The Material 2 scheme, kept so the login, settings and custom-order screens — which are still
 * built from M2 components — pick up the same palette instead of falling back to M2's defaults.
 */
private fun MenusColors.toM2Colors(darkTheme: Boolean) = if (darkTheme) {
    darkColors(
        primary = accent,
        primaryVariant = mealBg,
        secondary = accent,
        secondaryVariant = accent,
        background = shell,
        surface = shell,
        error = warn,
        onPrimary = onAccent,
        onSecondary = onAccent,
        onBackground = ink,
        onSurface = ink,
        onError = onWarn,
    )
} else {
    lightColors(
        primary = accent,
        primaryVariant = station,
        secondary = accent,
        secondaryVariant = accent,
        background = shell,
        surface = shell,
        error = warn,
        onPrimary = onAccent,
        onSecondary = onAccent,
        onBackground = ink,
        onSurface = ink,
        onError = onWarn,
    )
}

@Composable
fun MenusTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colors = if (darkTheme) DarkMenusColors else LightMenusColors
    CompositionLocalProvider(LocalMenusColors provides colors) {
        MaterialTheme2(
            colors = colors.toM2Colors(darkTheme),
            typography = androidx.compose.material.Typography(defaultFontFamily = DMSans),
        ) {
            MaterialTheme(
                colorScheme = colors.toColorScheme(darkTheme),
                typography = MenusTypography,
                content = content,
            )
        }
    }
}

/** Design tokens for the current theme, read as `MenusTheme.colors`. */
object MenusTheme {
    val colors: MenusColors
        @Composable
        @ReadOnlyComposable
        get() = LocalMenusColors.current
}
