package com.moufee.purduemenus.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.moufee.purduemenus.R
import com.moufee.purduemenus.repository.data.menus.Location
import com.moufee.purduemenus.ui.theme.MenusTextStyles
import com.moufee.purduemenus.ui.theme.MenusTheme

private val LocationRowHeight = 60.dp
private val DividerThickness = 1.dp

/** How far a drag must travel to swap two rows: one row plus the hairline between them. */
private val LocationRowPitch = LocationRowHeight + DividerThickness

/**
 * Lets the user reorder the locations that appear in the tab strip and toggle any location's
 * visibility (canvas artboard 8b). Shown and hidden locations are two separate lists, so position
 * already says which is which and only the shown ones carry a drag handle.
 */
@Composable
fun CustomOrderScreen(viewModel: LocationSettingsViewModel, onNavigateUp: () -> Unit) {
    val liveLocations by viewModel.locations.collectAsState(initial = null)
    LaunchedEffect(liveLocations) {
        liveLocations?.let { viewModel.initializeOnce(it) }
    }

    val colors = MenusTheme.colors
    val shown = viewModel.shownLocations
    val hidden = viewModel.hiddenLocations
    var draggedLocationId by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val rowPitchPx = with(LocalDensity.current) { LocationRowPitch.toPx() }

    Scaffold(
        containerColor = colors.page,
        contentColor = colors.ink,
        topBar = {
            SettingsTopAppBar(
                title = stringResource(R.string.title_activity_custom_order),
                onNavigateUp = onNavigateUp,
                subtitle = stringResource(R.string.custom_order_instructions),
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(start = SettingsScreenPadding, end = SettingsScreenPadding, top = 14.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (shown.isNotEmpty()) {
                SettingsSection(
                    title = stringResource(R.string.custom_order_shown, shown.size),
                    trailing = stringResource(R.string.custom_order_tab_order),
                ) {
                    shown.forEachIndexed { index, location ->
                        key(location.LocationId) {
                            if (index > 0) HorizontalDivider(color = colors.divider)
                            val isDragged = location.LocationId == draggedLocationId
                            ShownLocationRow(
                                location = location,
                                isDragged = isDragged,
                                onToggleVisibility = { viewModel.toggleVisibility(location) },
                                modifier = Modifier
                                    .zIndex(if (isDragged) 1f else 0f)
                                    .graphicsLayer {
                                        if (isDragged) {
                                            translationY = dragOffset
                                            shadowElevation = 10f
                                        }
                                    }
                                    .pointerInput(location.LocationId) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = {
                                                draggedLocationId = location.LocationId
                                                dragOffset = 0f
                                            },
                                            onDrag = { change, dragAmount ->
                                                change.consume()
                                                dragOffset += dragAmount.y
                                                val fromIndex = viewModel.shownLocations
                                                    .indexOfFirst { it.LocationId == draggedLocationId }
                                                if (fromIndex < 0) return@detectDragGesturesAfterLongPress
                                                val lastIndex = viewModel.shownLocations.lastIndex
                                                if (dragOffset > rowPitchPx / 2 && fromIndex < lastIndex) {
                                                    viewModel.moveShownLocation(fromIndex, fromIndex + 1)
                                                    dragOffset -= rowPitchPx
                                                } else if (dragOffset < -rowPitchPx / 2 && fromIndex > 0) {
                                                    viewModel.moveShownLocation(fromIndex, fromIndex - 1)
                                                    dragOffset += rowPitchPx
                                                }
                                            },
                                            onDragEnd = {
                                                draggedLocationId = null
                                                dragOffset = 0f
                                                viewModel.saveOrder()
                                            },
                                            onDragCancel = {
                                                draggedLocationId = null
                                                dragOffset = 0f
                                                viewModel.saveOrder()
                                            },
                                        )
                                    },
                            )
                        }
                    }
                }
            }

            if (hidden.isNotEmpty()) {
                SettingsSection(
                    title = stringResource(R.string.custom_order_hidden, hidden.size),
                    titleColor = colors.muted,
                ) {
                    hidden.forEachIndexed { index, location ->
                        key(location.LocationId) {
                            if (index > 0) HorizontalDivider(color = colors.divider)
                            HiddenLocationRow(
                                location = location,
                                onToggleVisibility = { viewModel.toggleVisibility(location) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShownLocationRow(
    location: Location,
    isDragged: Boolean,
    onToggleVisibility: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MenusTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .height(LocationRowHeight)
            .background(if (isDragged) colors.mealBg else Color.Transparent)
            .padding(start = 14.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_drag_indicator_24dp),
            contentDescription = stringResource(R.string.desc_reorder_handle),
            tint = if (isDragged) colors.mealInk else colors.dim,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = location.FormalName,
            style = MenusTextStyles.RowTitle,
            color = if (isDragged) colors.mealInk else colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        VisibilityToggle(
            isHidden = false,
            tint = if (isDragged) colors.mealInk else colors.accent,
            onClick = onToggleVisibility,
        )
    }
}

@Composable
private fun HiddenLocationRow(location: Location, onToggleVisibility: () -> Unit) {
    val colors = MenusTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .height(LocationRowHeight)
            .padding(start = 16.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = location.FormalName,
            style = MenusTextStyles.RowTitle,
            color = colors.dim,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        VisibilityToggle(isHidden = true, tint = colors.dim, onClick = onToggleVisibility)
    }
}

@Composable
private fun VisibilityToggle(isHidden: Boolean, tint: Color, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(36.dp).clip(CircleShape)) {
        Icon(
            painter = painterResource(
                if (isHidden) R.drawable.ic_not_visible_24dp else R.drawable.ic_visible_24dp
            ),
            contentDescription = stringResource(R.string.desc_toggle_visibility),
            tint = tint,
            modifier = Modifier.size(20.dp),
        )
    }
}
