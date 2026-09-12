package com.moufee.purduemenus.ui.menu

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.moufee.purduemenus.AppPreferences
import com.moufee.purduemenus.preferences.AppPreferenceManager
import com.moufee.purduemenus.preferences.AppPreferencesSerializer
import com.moufee.purduemenus.repository.FavoritesRepository
import com.moufee.purduemenus.repository.MenuRepository
import com.moufee.purduemenus.repository.data.menus.DayMenu
import com.moufee.purduemenus.repository.data.menus.DiningCourtMeal
import com.moufee.purduemenus.repository.data.menus.Location
import com.moufee.purduemenus.repository.data.menus.Meal
import com.moufee.purduemenus.repository.data.menus.MenuItem
import com.moufee.purduemenus.util.DateTimeHelper
import com.moufee.purduemenus.util.Resource
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.joda.time.LocalDate
import timber.log.Timber
import javax.inject.Inject

/**
 * A ViewModel representing all the dining menus for one day.
 */
@HiltViewModel
class MenuViewModel @Inject constructor(
    private val mMenuRepository: MenuRepository,
    private val preferenceManager: AppPreferenceManager,
    private val favoritesRepository: FavoritesRepository,
) : ViewModel() {

    private val mCurrentDate = MutableStateFlow<LocalDate>(LocalDate.now())
    private val mSelectedMeal = MutableStateFlow<String?>(null)

    val favoriteSet: StateFlow<Set<String>> = favoritesRepository.favoriteIDSet.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptySet()
    )
    private val visibleLocations = mMenuRepository.observeVisibleLocations()
    val locations: StateFlow<List<Location>> = visibleLocations.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )
    val dayMenu: StateFlow<Resource<DayMenu>>
    val selectedMenus: StateFlow<Map<String, DiningCourtMeal>> // menus for selected meal, location name to meal menu
    val sortedLocations: StateFlow<List<DiningCourtMeal>>
    val appPreferences: StateFlow<AppPreferences> by lazy {
        preferenceManager.preferencesFlow.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = AppPreferencesSerializer.defaultValue
        )
    }

    val selectedMeal: StateFlow<String?>
        get() = mSelectedMeal.asStateFlow()


    val currentDate: StateFlow<LocalDate>
        get() = mCurrentDate.asStateFlow()

    init {
        mSelectedMeal.value = DateTimeHelper.getCurrentMeal()
        // Nothing fetches the dining court list as a side effect of observing any more, so the
        // catalog is initialized here.
        viewModelScope.launch { mMenuRepository.refreshLocations() }
        // The repository fetches the whole catalog so that hiding a court does not re-download the
        // day; hidden courts are dropped here instead. Filtering the DayMenu rather than just the
        // tab list keeps hasLateLunch and the meal selector consistent with what is on screen.
        dayMenu = combine(
            mCurrentDate.flatMapLatest { mMenuRepository.observeMenus(it) },
            visibleLocations,
        ) { menu, visible ->
            menu.restrictedTo(visible)
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = Resource.Loading
        )
        val currentMeal = combine(dayMenu, selectedMeal) { menu, mealName ->
            if (menu is Resource.Success<DayMenu>) {
                if (mealName == "Late Lunch" && menu.data.hasLateLunch.not()) {
                    setSelectedMeal("Dinner")
                }
                menu.data.meals[mealName]
            } else null
        }
        selectedMenus = combine(currentMeal, preferenceManager.preferencesFlow) { meal, prefs ->
            if (prefs.hideClosedDiningCourts) meal?.openLocations ?: emptyMap() else meal?.locations ?: emptyMap()
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyMap()
        )
        sortedLocations = combine(selectedMenus, locations) { menus, locations ->
            locations.mapNotNull { menus[it.Name] }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

        viewModelScope.launch {
            dayMenu.collect {
                Timber.d(it.toString())
            }
        }
    }

    fun getMenuDetailsUiState(locationName: String) = selectedMenus.combine(favoriteSet, ::Pair).map { (meals, favoriteIds) ->
        val menu = meals[locationName]
        val stations = (menu?.stations ?: emptyList()).map { station ->
            StationViewObject(
                stationName = station.name,
                items = station.items.map {
                    MenuItemViewObject(
                        menuItem = it,
                        id = it.id,
                        name = it.name,
                        isVegetarian = it.isVegetarian,
                        isFavorite = it.id in favoriteIds
                    )
                }
            )
        }
        MealDetailUiState(stations, menu?.status)
    }

    data class MealDetailUiState(val stations: List<StationViewObject>, val status: String?)


    fun setSelectedMeal(meal: String) {
        mSelectedMeal.value = meal
    }

    fun setDate(date: LocalDate) {
        mCurrentDate.value = date
    }

    fun nextDay() {
        mCurrentDate.value = mCurrentDate.value.plusDays(1)
    }

    fun previousDay() {
        mCurrentDate.value = mCurrentDate.value.plusDays(-1)
    }

    fun currentDay() {
        mCurrentDate.value = LocalDate.now()
    }

    fun reloadData() {
        viewModelScope.launch { mMenuRepository.refreshDay(mCurrentDate.value) }
    }

    fun toggleFavorite(item: MenuItem): Boolean {
        // The repository decides from stored state: reading favoriteSet here let two fast taps
        // both see "not a favorite".
        viewModelScope.launch { favoritesRepository.toggleFavorite(item) }
        return true
    }
}

/** Drops the dining courts the user has hidden, leaving no empty meals behind. */
private fun Resource<DayMenu>.restrictedTo(visible: List<Location>): Resource<DayMenu> {
    if (this !is Resource.Success) return this
    val visibleNames = visible.mapTo(mutableSetOf()) { it.Name }
    val meals = data.meals
        .mapValues { (_, meal) -> Meal(meal.name, meal.locations.filterKeys { it in visibleNames }) }
        .filterValues { it.locations.isNotEmpty() }
    return Resource.Success(DayMenu(data.date, meals))
}
