package com.moufee.purduemenus.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * The palette from the menus redesign (canvas artboards 5a/5b).
 *
 * The design is a single set of tokens rendered in two tones, so the light and dark schemes below
 * differ only in their values — no screen branches on [MenusTheme]'s `darkTheme` flag. Only the
 * subset of these that Material 3 components consume is mapped onto a `ColorScheme`; everything
 * else is read through `MenusTheme.colors`.
 */
@Immutable
data class MenusColors(
    /** Behind the app shell, one step darker/lighter than [shell]. */
    val page: Color,
    /** The app bar, tab row and menu list background. */
    val shell: Color,
    /** Station cards — one step lighter than [shell] so grouping survives without borders. */
    val card: Color,
    /** The date bar at the bottom of the screen. */
    val bar: Color,
    /** The surface of the meal dropdown. */
    val menuSurface: Color,
    /** The inside of a text field, one step darker/lighter than the card holding it. */
    val field: Color,
    /** Hairline between rows inside a card. */
    val divider: Color,
    /** The rule under the dining court tabs. */
    val tabLine: Color,
    /** Outline for surfaces that float above the shell. */
    val hairline: Color,
    /** Body text. */
    val ink: Color,
    /** Headings and emphasised text. */
    val strongInk: Color,
    /** Supporting text. */
    val muted: Color,
    /** Supporting text, one step stronger than [muted]. */
    val muted2: Color,
    /** Text that is present but switched off — hidden locations, the version line. */
    val dim: Color,
    /** Selected tab, indicator and date icon. */
    val accent: Color,
    val onAccent: Color,
    /** Station name headings. */
    val station: Color,
    val mealBg: Color,
    val mealBorder: Color,
    val mealInk: Color,
    val mealSub: Color,
    /** The "serving now" dot on the meal selector. */
    val openDot: Color,
    /** A saved item, on the active dining court. */
    val heart: Color,
    /** A saved item, on a dining court that isn't in front. */
    val heartInactive: Color,
    val vegChipBg: Color,
    val vegChipInk: Color,
    /** The track of a switch that is off. */
    val toggleTrack: Color,
    /** The knob of a switch that is off. */
    val toggleKnob: Color,
    val scrim: Color,
    val warn: Color,
    val onWarn: Color,
)

val DarkMenusColors = MenusColors(
    page = Color(0xFF12100B),
    shell = Color(0xFF14120C),
    card = Color(0xFF211D16),
    bar = Color(0xFF1C1811),
    menuSurface = Color(0xFF252017),
    field = Color(0xFF1A1710),
    divider = Color(0xFF2E2921),
    tabLine = Color(0xFF332E24),
    hairline = Color(0xFF3A3327),
    ink = Color(0xFFEAE2D2),
    strongInk = Color(0xFFF3EBDB),
    muted = Color(0xFFA79E8B),
    muted2 = Color(0xFFBDB4A0),
    dim = Color(0xFF9A9184),
    accent = Color(0xFFF5CE72),
    onAccent = Color(0xFF12100B),
    station = Color(0xFFE9C877),
    mealBg = Color(0xFF3A3016),
    mealBorder = Color(0xFF574722),
    mealInk = Color(0xFFFBE3AC),
    mealSub = Color(0xFFD6C093),
    openDot = Color(0xFF6ED08D),
    heart = Color(0xFFFFB4A8),
    heartInactive = Color(0xFFD08D82),
    vegChipBg = Color(0xFF1B3A26),
    vegChipInk = Color(0xFF9BDBAE),
    toggleTrack = Color(0xFF2A2620),
    toggleKnob = Color(0xFF58513F),
    scrim = Color(0x8C000000),
    warn = Color(0xFFE5A79B),
    onWarn = Color(0xFF2A0F0B),
)

val LightMenusColors = MenusColors(
    page = Color(0xFFEFE9DE),
    shell = Color(0xFFFFFBF3),
    card = Color(0xFFFFFDF8),
    bar = Color(0xFFF6EFE3),
    menuSurface = Color(0xFFFFFBF3),
    field = Color(0xFFF6EFE3),
    divider = Color(0xFFF1EADC),
    tabLine = Color(0xFFE4DBC9),
    hairline = Color(0xFFDCD2BE),
    ink = Color(0xFF1E1B16),
    strongInk = Color(0xFF1E1B16),
    muted = Color(0xFF6B6353),
    muted2 = Color(0xFF4E4639),
    dim = Color(0xFF7A7266),
    accent = Color(0xFF7A5C00),
    onAccent = Color(0xFFFFFBF3),
    station = Color(0xFF3D2F00),
    mealBg = Color(0xFFEADFBE),
    mealBorder = Color(0xFFDCCB9F),
    mealInk = Color(0xFF3D2F00),
    mealSub = Color(0xFF5C4600),
    openDot = Color(0xFF2E7D46),
    heart = Color(0xFF8A2318),
    heartInactive = Color(0xFFA85449),
    vegChipBg = Color(0xFFDFEDE2),
    vegChipInk = Color(0xFF1F5B33),
    toggleTrack = Color(0xFFE7DFCF),
    toggleKnob = Color(0xFF8A8171),
    scrim = Color(0x521E1B16),
    warn = Color(0xFF8A2318),
    onWarn = Color(0xFFFFFFFF),
)

val LocalMenusColors = staticCompositionLocalOf { DarkMenusColors }
