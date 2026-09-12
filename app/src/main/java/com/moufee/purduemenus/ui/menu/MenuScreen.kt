@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package com.moufee.purduemenus.ui.menu

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.moufee.purduemenus.R
import com.moufee.purduemenus.repository.data.menus.DayMenu
import com.moufee.purduemenus.repository.data.menus.DiningCourtMeal
import com.moufee.purduemenus.ui.theme.MenusTextStyles
import com.moufee.purduemenus.ui.theme.MenusTheme
import com.moufee.purduemenus.util.DateTimeHelper
import com.moufee.purduemenus.util.Resource
import com.moufee.purduemenus.util.rememberCurrentHour
import kotlinx.coroutines.launch
import org.joda.time.LocalDate
import org.joda.time.LocalTime
import org.joda.time.format.DateTimeFormat
import java.util.Locale

private val ServingTimeFormatter = DateTimeFormat.shortTime()

private const val OPEN_STATUS = "Open"

/** The meals the selector offers, in the order they are served. */
private val MEAL_NAMES = listOf("Breakfast", "Lunch", "Late Lunch", "Dinner")

/**
 * The main screen: dining court tabs, the meal selector, the menu pager and the date bar.
 */
@Composable
fun MenuScreen(
    viewModel: MenuViewModel,
    snackbarHostState: SnackbarHostState,
    onSettingsClicked: () -> Unit,
    onFeedbackClicked: () -> Unit,
) {
    val context = LocalContext.current
    val locale = Locale.forLanguageTag(androidx.compose.ui.text.intl.Locale.current.toLanguageTag())
    val networkErrorMessage by rememberUpdatedState(stringResource(R.string.network_error_message))
    val colors = MenusTheme.colors
    val dayMenu by viewModel.dayMenu.collectAsState()
    val sortedLocations by viewModel.sortedLocations.collectAsState()
    val favoriteSet by viewModel.favoriteSet.collectAsState()
    val appPreferences by viewModel.appPreferences.collectAsState()
    val selectedMeal by viewModel.selectedMeal.collectAsState()
    val currentDate by viewModel.currentDate.collectAsState()
    val currentHour by rememberCurrentHour()
    val notServingText = stringResource(R.string.not_serving)
    val scope = rememberCoroutineScope()

    LaunchedEffect(viewModel) {
        viewModel.dayMenu.collect { result ->
            if (result is Resource.Error) {
                snackbarHostState.showSnackbar(networkErrorMessage)
            }
        }
    }

    val pagerState = rememberPagerState(pageCount = { sortedLocations.size })
    var mealMenuExpanded by remember { mutableStateOf(false) }
    // The meal menu is drawn in-layout rather than in a popup, so back has to be handled here.
    BackHandler(enabled = mealMenuExpanded) { mealMenuExpanded = false }

    Scaffold(
        containerColor = colors.shell,
        contentColor = colors.ink,
        topBar = { MenuTopAppBar(onSettingsClicked, onFeedbackClicked) },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (sortedLocations.isNotEmpty()) {
                DiningCourtTabs(
                    diningCourts = sortedLocations,
                    selectedIndex = pagerState.currentPage.coerceIn(0, sortedLocations.lastIndex),
                    favoriteItemIds = favoriteSet,
                    showFavoriteCounts = appPreferences.showFavoriteCounts,
                    onTabSelected = { index -> scope.launch { pagerState.animateScrollToPage(index) } },
                )
                HorizontalDivider(color = colors.tabLine)
            }
            // The pager is the source of truth for which court is in front, so the selector reads
            // its serving times from the page currently shown — and shows none when there is none.
            val currentCourt = sortedLocations.getOrNull(pagerState.currentPage)
            // The dot marks the meal being served at this moment, so it belongs to today alone, and
            // it has to follow the clock — the screen is often left open for hours at a time.
            val nowServingMeal = remember(currentDate, currentHour) {
                if (currentDate == LocalDate.now()) DateTimeHelper.getMealBeingServed(currentHour) else null
            }
            val currentCourtServingTime = servingTimeText(currentCourt?.startTime, currentCourt?.endTime)
            MealSelector(
                selectedMeal = selectedMeal,
                // A court in front that is not serving this meal says so; with no court at all
                // there is nothing to report.
                servingTime = if (currentCourt == null) null else currentCourtServingTime ?: notServingText,
                isNowServing = selectedMeal != null &&
                        selectedMeal == nowServingMeal &&
                        currentCourtServingTime != null,
                showServingTimes = appPreferences.showServingTimes,
                enabled = dayMenu.isSuccess,
                expanded = mealMenuExpanded,
                onClick = { mealMenuExpanded = !mealMenuExpanded },
            )
            // Everything the open meal menu dims sits in this box, so the scrim reaches the date
            // bar the way it does on artboard 5b.
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                Column(Modifier.fillMaxSize()) {
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        when (dayMenu) {
                            is Resource.Loading -> CircularProgressIndicator(
                                Modifier.align(Alignment.Center),
                                color = colors.accent,
                            )

                            is Resource.Success -> HorizontalPager(
                                state = pagerState,
                                modifier = Modifier.fillMaxSize(),
                                key = { sortedLocations[it].diningCourtName },
                            ) { page ->
                                MenuItemListPage(viewModel, sortedLocations[page].diningCourtName)
                            }

                            is Resource.Error -> {}
                        }
                    }
                    DateBar(
                        // Recomputed on the hour: the label spells out the day only late at
                        // night, and "Today" stops being true once the date rolls over.
                        dateText = remember(currentDate, currentHour, locale, context) {
                            DateTimeHelper.getFriendlyDateFormat(currentDate, locale, context)
                        },
                        onPreviousDay = viewModel::previousDay,
                        onNextDay = viewModel::nextDay,
                        onDateClicked = viewModel::currentDay,
                    )
                }
                if (mealMenuExpanded) {
                    MealMenuOverlay(
                        meals = mealOptions(
                            dayMenu = dayMenu.asSuccess()?.data,
                            courtName = currentCourt?.diningCourtName,
                            nowServingMeal = nowServingMeal,
                        ),
                        selectedMeal = selectedMeal,
                        // With no court in front there is nothing to report hours for.
                        showServingTimes = appPreferences.showServingTimes && currentCourt != null,
                        onMealSelected = {
                            mealMenuExpanded = false
                            viewModel.setSelectedMeal(it)
                        },
                        onDismiss = { mealMenuExpanded = false },
                    )
                }
            }
        }
    }
}

/**
 * The hours a dining court serves a meal, or null when it does not serve it at all: the API leaves
 * the hours off a meal a court is closed for, and leaves the meal out entirely on days it never
 * opens for it (Windsor serves no breakfast).
 */
private fun servingTimeText(start: LocalTime?, end: LocalTime?): String? =
    if (start != null && end != null) {
        "${ServingTimeFormatter.print(start)} – ${ServingTimeFormatter.print(end)}"
    } else {
        null
    }

/** One entry in the meal selector's dropdown. */
private data class MealOption(val name: String, val servingTime: String?, val isNowServing: Boolean)

/**
 * The meals available for the day, with the serving times of the dining court currently in front.
 * Late Lunch only appears on days that have one, matching the meals the old button row offered.
 *
 * [nowServingMeal] is the one meal that carries the dot; it is null on any day but today.
 */
private fun mealOptions(
    dayMenu: DayMenu?,
    courtName: String?,
    nowServingMeal: String?,
): List<MealOption> =
    MEAL_NAMES
        .filter { it != "Late Lunch" || dayMenu?.hasLateLunch == true }
        .map { mealName ->
            val court = courtName?.let { dayMenu?.meals?.get(mealName)?.locations?.get(it) }
            val servingTime = servingTimeText(court?.startTime, court?.endTime)
            MealOption(
                name = mealName,
                servingTime = servingTime,
                // A court that is not serving this meal gets no dot, whatever the hour.
                isNowServing = mealName == nowServingMeal && servingTime != null,
            )
        }

@Composable
private fun mealLabel(mealName: String): String = when (mealName) {
    "Breakfast" -> stringResource(R.string.breakfast)
    "Lunch" -> stringResource(R.string.lunch)
    "Late Lunch" -> stringResource(R.string.late_lunch)
    "Dinner" -> stringResource(R.string.dinner)
    else -> mealName
}

@Composable
private fun MenuTopAppBar(onSettingsClicked: () -> Unit, onFeedbackClicked: () -> Unit) {
    val colors = MenusTheme.colors
    var menuExpanded by remember { mutableStateOf(false) }
    TopAppBar(
        title = { Text(stringResource(R.string.app_name), style = MenusTextStyles.AppBarTitle) },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = colors.shell,
            titleContentColor = colors.strongInk,
            actionIconContentColor = colors.muted2,
        ),
        actions = {
            IconButton(onClick = { menuExpanded = true }) {
                Icon(Icons.Default.MoreVert, contentDescription = null)
            }
            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_settings), style = MenusTextStyles.RowTitle) },
                    onClick = {
                        menuExpanded = false
                        onSettingsClicked()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_send_feedback), style = MenusTextStyles.RowTitle) },
                    onClick = {
                        menuExpanded = false
                        onFeedbackClicked()
                    },
                )
            }
        },
    )
}

@Composable
private fun DiningCourtTabs(
    diningCourts: List<DiningCourtMeal>,
    selectedIndex: Int,
    favoriteItemIds: Set<String>,
    showFavoriteCounts: Boolean,
    onTabSelected: (Int) -> Unit,
) {
    val colors = MenusTheme.colors
    ScrollableTabRow(
        selectedTabIndex = selectedIndex,
        containerColor = colors.shell,
        contentColor = colors.accent,
        edgePadding = 8.dp,
        // The positions come from the row's last layout pass, so they lag a change in the number
        // of courts by a frame: the selected index can point past the end until layout catches up,
        // and there is nothing to underline in the meantime.
        indicator = { tabPositions ->
            tabPositions.getOrNull(selectedIndex)?.let { position ->
                Box(
                    Modifier
                        .tabIndicatorOffset(position)
                        .height(3.dp)
                        .clip(RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp))
                        .background(colors.accent)
                )
            }
        },
        // The built-in divider is laid out inside the scrolling row, so it stops at the last tab;
        // the design's rule runs the full width of the screen. Drawn below the row instead.
        divider = {},
    ) {
        diningCourts.forEachIndexed { index, diningCourt ->
            val selected = index == selectedIndex
            val favoriteCount = diningCourt.favoriteCount(favoriteItemIds, showFavoriteCounts)
            Tab(
                selected = selected,
                onClick = { onTabSelected(index) },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Row(
                    Modifier.padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = diningCourt.diningCourtName,
                        style = if (selected) MenusTextStyles.TabSelected else MenusTextStyles.Tab,
                        color = if (selected) colors.accent else colors.muted,
                        maxLines = 1,
                    )
                    if (favoriteCount > 0) {
                        FavoriteCount(
                            count = favoriteCount,
                            color = if (selected) colors.heart else colors.heartInactive,
                            iconSize = 13.dp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FavoriteCount(
    count: Int,
    color: Color,
    iconSize: Dp,
    modifier: Modifier = Modifier,
    countColor: Color = color,
) {
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Default.Favorite,
            contentDescription = stringResource(R.string.description_favorite_button),
            tint = color,
            modifier = Modifier.size(iconSize),
        )
        Text(count.toString(), style = MenusTextStyles.Badge, color = countColor)
    }
}

/**
 * The number of saved items on this dining court's menu, or 0 when the counts are switched off.
 * An item served at more than one station is only counted once.
 */
private fun DiningCourtMeal.favoriteCount(favoriteItemIds: Set<String>, showFavoriteCount: Boolean): Int {
    if (!showFavoriteCount || favoriteItemIds.isEmpty()) return 0
    return stations
        .flatMap { station -> station.items.filter { it.id in favoriteItemIds } }
        .toSet()
        .size
}

@Composable
private fun MealSelector(
    selectedMeal: String?,
    servingTime: String?,
    isNowServing: Boolean,
    showServingTimes: Boolean,
    enabled: Boolean,
    expanded: Boolean,
    onClick: () -> Unit,
) {
    val colors = MenusTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 10.dp)
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(colors.mealBg)
            .border(1.dp, colors.mealBorder, RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .alpha(if (enabled) 1f else 0.38f)
            .padding(start = 16.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isNowServing) NowServingDot()
            Text(
                text = mealLabel(selectedMeal ?: ""),
                style = MenusTextStyles.MealName,
                color = colors.mealInk,
            )
            if (showServingTimes && servingTime != null) {
                Text(
                    text = servingTime,
                    style = MenusTextStyles.MealTime,
                    color = colors.mealSub,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Icon(
            imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
            contentDescription = null,
            tint = colors.mealSub,
            modifier = Modifier.size(22.dp),
        )
    }
}

/** The dot beside the meal that is being served at this moment. */
@Composable
private fun NowServingDot() {
    Box(
        Modifier
            .size(7.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(MenusTheme.colors.openDot)
    )
}

/**
 * The meal list, dropped over the menu behind a scrim (artboard 5b).
 */
@Composable
private fun MealMenuOverlay(
    meals: List<MealOption>,
    selectedMeal: String?,
    showServingTimes: Boolean,
    onMealSelected: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MenusTheme.colors
    Box(
        Modifier
            .fillMaxSize()
            .background(colors.scrim)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            )
    )
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 0.dp),
        shape = RoundedCornerShape(16.dp),
        color = colors.menuSurface,
        contentColor = colors.ink,
        shadowElevation = 12.dp,
        tonalElevation = 0.dp,
    ) {
        Column(
            // Unlike a popup this panel is bounded by the space below the selector, which is short
            // in landscape — let it scroll rather than clip the last meals.
            Modifier
                .border(1.dp, colors.hairline, RoundedCornerShape(16.dp))
                .verticalScroll(rememberScrollState())
        ) {
            meals.forEachIndexed { index, meal ->
                if (index > 0) HorizontalDivider(color = colors.tabLine)
                val selected = meal.name == selectedMeal
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(if (selected) colors.mealBg else Color.Transparent)
                        .clickable { onMealSelected(meal.name) }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (meal.isNowServing) NowServingDot()
                        Text(
                            text = mealLabel(meal.name),
                            style = if (selected) MenusTextStyles.MealName else MenusTextStyles.ItemName,
                            color = if (selected) colors.mealInk else colors.ink,
                        )
                    }
                    if (showServingTimes) {
                        Text(
                            text = meal.servingTime ?: stringResource(R.string.not_serving),
                            style = MenusTextStyles.MealTime,
                            color = if (selected) colors.mealSub else colors.muted,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DateBar(
    dateText: String,
    onPreviousDay: () -> Unit,
    onNextDay: () -> Unit,
    onDateClicked: () -> Unit,
) {
    val colors = MenusTheme.colors
    Column(Modifier.background(colors.bar)) {
        HorizontalDivider(color = colors.divider)
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onPreviousDay, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    contentDescription = stringResource(R.string.previous_day_button_description),
                    tint = colors.muted2,
                    modifier = Modifier.size(24.dp),
                )
            }
            Row(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onDateClicked)
                    .padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Default.DateRange,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = dateText,
                    style = MenusTextStyles.DateLabel,
                    color = colors.ink,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            IconButton(onClick = onNextDay, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = stringResource(R.string.next_day_button_description),
                    tint = colors.muted2,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

/**
 * The menu for one meal at one dining court: one card per station.
 */
@Composable
fun MenuItemListPage(viewModel: MenuViewModel, diningCourtName: String) {
    val uiState by remember(viewModel, diningCourtName) { viewModel.getMenuDetailsUiState(diningCourtName) }
        .collectAsState(initial = MenuViewModel.MealDetailUiState(emptyList(), null))

    if (uiState.stations.isNotEmpty()) {
        val columns = if (LocalConfiguration.current.screenWidthDp > 500) 2 else 1
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            itemsIndexed(
                items = uiState.stations,
                key = { index, station -> "$index-${station.stationName}" },
            ) { _, station ->
                StationCard(station) { viewModel.toggleFavorite(it.menuItem) }
            }
        }
    } else {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val status = uiState.status
            Text(
                text = if (status != null && status != OPEN_STATUS) status else stringResource(R.string.no_data),
                style = MenusTextStyles.ItemName,
                color = MenusTheme.colors.muted,
            )
        }
    }
}

@Composable
private fun StationCard(station: StationViewObject, onItemLongPressed: (MenuItemViewObject) -> Unit) {
    val colors = MenusTheme.colors
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = colors.card,
        contentColor = colors.ink,
        shadowElevation = 1.dp,
        tonalElevation = 0.dp,
    ) {
        Column {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = station.stationName.uppercase(Locale.forLanguageTag(androidx.compose.ui.text.intl.Locale.current.toLanguageTag())),
                    style = MenusTextStyles.StationHeader,
                    color = colors.station,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (station.favoriteCount > 0) {
                    FavoriteCount(
                        count = station.favoriteCount,
                        color = colors.heart,
                        iconSize = 15.dp,
                        modifier = Modifier.padding(start = 8.dp),
                        countColor = colors.muted2,
                    )
                }
            }
            station.items.forEach { item ->
                HorizontalDivider(color = colors.divider)
                MenuItemRow(item, onItemLongPressed)
            }
        }
    }
}

@Composable
private fun MenuItemRow(item: MenuItemViewObject, onLongPressed: (MenuItemViewObject) -> Unit) {
    val colors = MenusTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = {}, onLongClick = { onLongPressed(item) })
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = item.name,
            style = MenusTextStyles.ItemName,
            color = colors.ink,
            modifier = Modifier.weight(1f),
        )
        if (item.isVegetarian) {
            Text(
                text = stringResource(R.string.vegetarian_chip_label),
                style = MenusTextStyles.Chip,
                color = colors.vegChipInk,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(colors.vegChipBg)
                    .padding(horizontal = 6.dp, vertical = 3.dp),
            )
        }
        if (item.isFavorite) {
            Icon(
                imageVector = Icons.Default.Favorite,
                contentDescription = stringResource(R.string.description_favorite_button),
                tint = colors.heart,
                modifier = Modifier.size(19.dp),
            )
        }
    }
}
