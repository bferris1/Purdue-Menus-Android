package com.moufee.purduemenus.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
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

val MenusTypography = Typography(
    displayLarge = Default.displayLarge.copy(fontFamily = DMSans),
    displayMedium = Default.displayMedium.copy(fontFamily = DMSans),
    displaySmall = Default.displaySmall.copy(fontFamily = DMSans),
    headlineLarge = Default.headlineLarge.copy(fontFamily = DMSans),
    headlineMedium = Default.headlineMedium.copy(fontFamily = DMSans),
    headlineSmall = Default.headlineSmall.copy(fontFamily = DMSans),
    titleLarge = Default.titleLarge.copy(fontFamily = DMSans),
    titleMedium = Default.titleMedium.copy(fontFamily = DMSans),
    titleSmall = Default.titleSmall.copy(fontFamily = DMSans),
    bodyLarge = Default.bodyLarge.copy(fontFamily = DMSans),
    bodyMedium = Default.bodyMedium.copy(fontFamily = DMSans),
    bodySmall = Default.bodySmall.copy(fontFamily = DMSans),
    labelLarge = Default.labelLarge.copy(fontFamily = DMSans),
    labelMedium = Default.labelMedium.copy(fontFamily = DMSans),
    labelSmall = Default.labelSmall.copy(fontFamily = DMSans),
)

/**
 * The handful of styles the redesigned screens call out specifically. Sizes are taken straight from
 * the 390dp-wide artboards, where one CSS pixel is one dp.
 */
object MenusTextStyles {
    val AppBarTitle = TextStyle(fontFamily = DMSans, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp)
    val Tab = TextStyle(fontFamily = DMSans, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    val TabSelected = TextStyle(fontFamily = DMSans, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    val Badge = TextStyle(fontFamily = DMSans, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    val MealName = TextStyle(fontFamily = DMSans, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    val MealTime = TextStyle(fontFamily = DMSans, fontSize = 13.sp)
    val StationHeader = TextStyle(fontFamily = DMSans, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp)
    val ItemName = TextStyle(fontFamily = DMSans, fontSize = 15.sp)
    val Chip = TextStyle(fontFamily = DMSans, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
    val DateLabel = TextStyle(fontFamily = DMSans, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)

    /** The title of a settings row, and the name of a location on the order screen. */
    val RowTitle = TextStyle(fontFamily = DMSans, fontSize = 15.sp)
    /** The current value a settings row carries under its title. */
    val RowSummary = TextStyle(fontFamily = DMSans, fontSize = 12.5f.sp, lineHeight = 17.sp)
    /** A segment of the appearance picker. */
    val SegmentLabel = TextStyle(fontFamily = DMSans, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    /** The version line under the last settings card. */
    val Footer = TextStyle(fontFamily = DMSans, fontSize = 12.sp, lineHeight = 16.sp)

    /** The sentence a screen opens with, above its first card. */
    val Headline = TextStyle(fontFamily = DMSans, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, lineHeight = 25.sp, letterSpacing = (-0.2).sp)
    /** Explanatory prose under a [Headline]. */
    val Body = TextStyle(fontFamily = DMSans, fontSize = 14.sp, lineHeight = 21.sp)
    /** The label above a text field. It stays put rather than floating away as you type. */
    val FieldLabel = TextStyle(fontFamily = DMSans, fontSize = 12.5f.sp, fontWeight = FontWeight.SemiBold)
}
