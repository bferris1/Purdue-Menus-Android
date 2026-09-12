@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.moufee.purduemenus.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.moufee.purduemenus.AppPreferences
import com.moufee.purduemenus.R
import com.moufee.purduemenus.ui.theme.MenusTextStyles
import com.moufee.purduemenus.ui.theme.MenusTheme

/**
 * Displays preferences for the app, grouped into labelled cards (canvas artboard 8a) so the shape
 * of a row says what tapping it does. Rows that open another screen carry their current value as a
 * summary, and appearance is picked inline rather than through a dialog whose only button is Cancel.
 */
@Composable
fun SettingsScreen(
    preferences: AppPreferences,
    shownLocationCount: Int,
    hiddenLocationCount: Int,
    versionName: String,
    onShowServingTimesChanged: (Boolean) -> Unit,
    onShowFavoriteCountsChanged: (Boolean) -> Unit,
    onHideClosedLocationsChanged: (Boolean) -> Unit,
    onNightModeSelected: (AppPreferences.NightMode) -> Unit,
    onDiningCourtOrderClicked: () -> Unit,
    onPrivacyPolicyClicked: () -> Unit,
    onNavigateUp: () -> Unit,
) {
    val colors = MenusTheme.colors

    Scaffold(
        containerColor = colors.page,
        contentColor = colors.ink,
        topBar = { SettingsTopAppBar(stringResource(R.string.title_settings), onNavigateUp) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(start = SettingsScreenPadding, end = SettingsScreenPadding, top = 14.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(SettingsSectionSpacing),
        ) {
            SettingsSection(stringResource(R.string.settings_section_menu_display)) {
                SettingsSwitchRow(
                    title = stringResource(R.string.pref_show_serving_times),
                    checked = preferences.showServingTimes,
                    onCheckedChange = onShowServingTimesChanged,
                )
                HorizontalDivider(color = colors.divider)
                SettingsSwitchRow(
                    title = stringResource(R.string.pref_title_show_favorite_count),
                    checked = preferences.showFavoriteCounts,
                    onCheckedChange = onShowFavoriteCountsChanged,
                )
            }

            SettingsSection(stringResource(R.string.settings_section_locations)) {
                SettingsSwitchRow(
                    title = stringResource(R.string.pref_title_hide_closed_locations),
                    summary = stringResource(R.string.pref_summary_hide_closed_locations),
                    checked = preferences.hideClosedDiningCourts,
                    onCheckedChange = onHideClosedLocationsChanged,
                )
                HorizontalDivider(color = colors.divider)
                SettingsRow(
                    title = stringResource(R.string.title_pref_dining_court_order),
                    summary = stringResource(
                        R.string.pref_summary_dining_court_order,
                        shownLocationCount,
                        hiddenLocationCount,
                    ),
                    onClick = onDiningCourtOrderClicked,
                    trailing = { SettingsChevron() },
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsSection(stringResource(R.string.settings_section_app)) {
                    AppearanceRow(preferences.nightMode, onNightModeSelected)
                    HorizontalDivider(color = colors.divider)
                    SettingsRow(
                        title = stringResource(R.string.title_privacy_policy),
                        onClick = onPrivacyPolicyClicked,
                        trailing = {
                            Icon(
                                painter = painterResource(R.drawable.ic_open_in_new_24dp),
                                contentDescription = null,
                                tint = colors.muted,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                    )
                }
                Text(
                    text = stringResource(R.string.settings_version_footer, versionName),
                    style = MenusTextStyles.Footer,
                    color = colors.dim,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
    }

}

/** The app bar shared by the settings screens: a back arrow and a title, drawn on the shell tone. */
@Composable
internal fun SettingsTopAppBar(
    title: String,
    onNavigateUp: () -> Unit,
    subtitle: String? = null,
) {
    val colors = MenusTheme.colors
    Column(Modifier.background(colors.shell)) {
        TopAppBar(
            title = { Text(title, style = MenusTextStyles.AppBarTitle) },
            navigationIcon = {
                IconButton(onClick = onNavigateUp) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.desc_navigate_up),
                    )
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = colors.shell,
                titleContentColor = colors.strongInk,
                navigationIconContentColor = colors.muted2,
            ),
        )
        if (subtitle != null) {
            Text(
                text = subtitle,
                style = MenusTextStyles.RowSummary,
                color = colors.muted,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
            )
        }
    }
}

/**
 * The three-way appearance picker. It applies as soon as it is tapped and stays on screen, so the
 * choice can be compared against the thing it changes.
 */
@Composable
private fun AppearanceRow(
    nightMode: AppPreferences.NightMode,
    onNightModeSelected: (AppPreferences.NightMode) -> Unit,
) {
    val options = listOf(
        AppPreferences.NightMode.OFF to stringResource(R.string.appearance_light),
        AppPreferences.NightMode.ON to stringResource(R.string.appearance_dark),
        AppPreferences.NightMode.FOLLOW_SYSTEM to stringResource(R.string.appearance_system),
    )
    Column(
        Modifier.padding(start = 16.dp, end = 16.dp, top = 13.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.pref_title_appearance),
            style = MenusTextStyles.RowTitle,
            color = MenusTheme.colors.ink,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEach { (mode, label) ->
                AppearanceSegment(
                    label = label,
                    selected = nightMode == mode,
                    onClick = { onNightModeSelected(mode) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun AppearanceSegment(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MenusTheme.colors
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier
            .heightIn(min = 36.dp)
            .clip(shape)
            .let { if (selected) it.background(colors.accent) else it.border(1.dp, colors.hairline, shape) }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MenusTextStyles.SegmentLabel,
            color = if (selected) colors.onAccent else colors.muted,
        )
    }
}
