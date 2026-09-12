package com.moufee.purduemenus.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import com.moufee.purduemenus.R

/** DM Sans, the typeface the redesign is set in. Bundled under the SIL OFL (see licenses/). */
val DMSans = FontFamily(
    Font(R.font.dm_sans_regular, FontWeight.Normal),
    Font(R.font.dm_sans_medium, FontWeight.Medium),
    Font(R.font.dm_sans_semibold, FontWeight.SemiBold),
    Font(R.font.dm_sans_bold, FontWeight.Bold),
)

private val Default = Typography()

/**
 * How much larger than the artboards the app sets its text, for legibility. Everything scales by
 * this together — the M3 roles below and [MenusTextStyles] alike — so the hierarchy between the
 * sizes survives a change to it.
 */
private const val TypeScale = 1.07f

/** [DMSans] at [TypeScale], keeping whatever line height and spacing the role already carried. */
private fun TextStyle.branded() = copy(
    fontFamily = DMSans,
    fontSize = if (fontSize.isSpecified) fontSize * TypeScale else fontSize,
    lineHeight = if (lineHeight.isSpecified) lineHeight * TypeScale else lineHeight,
)

/**
 * The M3 roles. Only components that draw their own text read these — the snackbar, mostly; every
 * screen in the app names a style from [MenusTextStyles] instead.
 */
val MenusTypography = Typography(
    displayLarge = Default.displayLarge.branded(),
    displayMedium = Default.displayMedium.branded(),
    displaySmall = Default.displaySmall.branded(),
    headlineLarge = Default.headlineLarge.branded(),
    headlineMedium = Default.headlineMedium.branded(),
    headlineSmall = Default.headlineSmall.branded(),
    titleLarge = Default.titleLarge.branded(),
    titleMedium = Default.titleMedium.branded(),
    titleSmall = Default.titleSmall.branded(),
    bodyLarge = Default.bodyLarge.branded(),
    bodyMedium = Default.bodyMedium.branded(),
    bodySmall = Default.bodySmall.branded(),
    labelLarge = Default.labelLarge.branded(),
    labelMedium = Default.labelMedium.branded(),
    labelSmall = Default.labelSmall.branded(),
)

/**
 * The handful of styles the redesigned screens call out specifically. Sizes come from the 390dp-wide
 * artboards, where one CSS pixel is one dp, with [TypeScale] already applied and rounded to the
 * nearest half point — so they are written out literally rather than computed.
 */
object MenusTextStyles {
    val AppBarTitle = TextStyle(fontFamily = DMSans, fontSize = 21.5f.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp)
    val Tab = TextStyle(fontFamily = DMSans, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    val TabSelected = TextStyle(fontFamily = DMSans, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    val Badge = TextStyle(fontFamily = DMSans, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    val MealName = TextStyle(fontFamily = DMSans, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    val MealTime = TextStyle(fontFamily = DMSans, fontSize = 14.sp)
    val StationHeader = TextStyle(fontFamily = DMSans, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp)
    val ItemName = TextStyle(fontFamily = DMSans, fontSize = 16.sp)
    val Chip = TextStyle(fontFamily = DMSans, fontSize = 10.5f.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
    val DateLabel = TextStyle(fontFamily = DMSans, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)

    /** The title of a settings row, and the name of a location on the order screen. */
    val RowTitle = TextStyle(fontFamily = DMSans, fontSize = 16.sp)
    /** The current value a settings row carries under its title. */
    val RowSummary = TextStyle(fontFamily = DMSans, fontSize = 13.5f.sp, lineHeight = 18.sp)
    /** A segment of the appearance picker. */
    val SegmentLabel = TextStyle(fontFamily = DMSans, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    /** The version line under the last settings card. */
    val Footer = TextStyle(fontFamily = DMSans, fontSize = 13.sp, lineHeight = 17.sp)

    /** The sentence a screen opens with, above its first card. */
    val Headline = TextStyle(fontFamily = DMSans, fontSize = 20.5f.sp, fontWeight = FontWeight.SemiBold, lineHeight = 27.sp, letterSpacing = (-0.2).sp)
    /** Explanatory prose under a [Headline]. */
    val Body = TextStyle(fontFamily = DMSans, fontSize = 15.sp, lineHeight = 22.5f.sp)
    /** The label above a text field. It stays put rather than floating away as you type. */
    val FieldLabel = TextStyle(fontFamily = DMSans, fontSize = 13.5f.sp, fontWeight = FontWeight.SemiBold)
}
