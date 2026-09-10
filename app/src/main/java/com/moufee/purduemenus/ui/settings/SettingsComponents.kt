package com.moufee.purduemenus.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.unit.dp
import com.moufee.purduemenus.ui.theme.MenusTextStyles
import com.moufee.purduemenus.ui.theme.MenusTheme
import java.util.Locale as JavaLocale

/** The gutter between the settings cards and the edge of the screen. */
internal val SettingsScreenPadding = 16.dp

/** The gap between one labelled section and the next. */
internal val SettingsSectionSpacing = 16.dp

/**
 * A labelled group of settings rows: a small caps heading, then the card the rows live in. Grouping
 * is what tells the reader a switch, a sub-screen and an external link are different kinds of row.
 */
@Composable
internal fun SettingsSection(
    title: String,
    modifier: Modifier = Modifier,
    titleColor: Color = MenusTheme.colors.station,
    trailing: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val locale = JavaLocale.forLanguageTag(Locale.current.toLanguageTag())
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title.uppercase(locale),
                style = MenusTextStyles.StationHeader,
                color = titleColor,
                modifier = Modifier.weight(1f),
            )
            if (trailing != null) {
                Text(trailing, style = MenusTextStyles.Footer, color = MenusTheme.colors.muted)
            }
        }
        SettingsCard(content = content)
    }
}

/** The surface a section's rows are drawn on, one tone lighter than the page behind it. */
@Composable
internal fun SettingsCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val colors = MenusTheme.colors
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = colors.card,
        contentColor = colors.ink,
        shadowElevation = 1.dp,
        tonalElevation = 0.dp,
        content = { Column(content = content) },
    )
}

/**
 * A row inside a [SettingsCard]. [summary] carries the setting's current value, so the reader
 * doesn't have to open a sub-screen to find out what it is set to.
 */
@Composable
internal fun SettingsRow(
    title: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    onClick: (() -> Unit)? = null,
    leading: @Composable (() -> Unit)? = null,
    trailing: @Composable (RowScope.() -> Unit)? = null,
) {
    val colors = MenusTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(start = 16.dp, end = 14.dp, top = 13.dp, bottom = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        leading?.invoke()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MenusTextStyles.RowTitle, color = colors.ink)
            if (summary != null) {
                Text(summary, style = MenusTextStyles.RowSummary, color = colors.muted)
            }
        }
        trailing?.invoke(this)
    }
}

/** The chevron on a row that opens another screen. */
@Composable
internal fun SettingsChevron() {
    Icon(
        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
        contentDescription = null,
        tint = MenusTheme.colors.muted,
        modifier = Modifier.size(20.dp),
    )
}

/** A row whose whole width toggles the switch at its end. */
@Composable
internal fun SettingsSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
) {
    SettingsRow(
        title = title,
        modifier = modifier,
        summary = summary,
        onClick = { onCheckedChange(!checked) },
        trailing = {
            Switch(checked = checked, onCheckedChange = onCheckedChange, colors = settingsSwitchColors())
        },
    )
}

@Composable
private fun settingsSwitchColors() = with(MenusTheme.colors) {
    SwitchDefaults.colors(
        checkedThumbColor = page,
        checkedTrackColor = accent,
        checkedBorderColor = Color.Transparent,
        uncheckedThumbColor = toggleKnob,
        uncheckedTrackColor = toggleTrack,
        uncheckedBorderColor = hairline,
    )
}
