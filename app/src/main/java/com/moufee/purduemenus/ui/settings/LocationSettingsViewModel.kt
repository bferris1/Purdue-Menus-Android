package com.moufee.purduemenus.ui.settings

import androidx.compose.runtime.mutableStateListOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.moufee.purduemenus.repository.MenuRepository
import com.moufee.purduemenus.repository.data.menus.Location
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class LocationSettingsViewModel
@Inject
constructor(private val menuRepository: MenuRepository) : ViewModel() {
    val locations: Flow<List<Location>> = menuRepository.observeLocations()

    /**
     * Once initialized, this list is the single source of truth for the location info.
     * If we updated it every time the database emits, updates could happen out of order
     * with respect to UI changes, resulting in bad data being saved.
     */
    val orderedLocations = mutableStateListOf<Location>()

    fun initializeOnce(list: List<Location>) {
        if (orderedLocations.isEmpty()) orderedLocations.addAll(list)
    }

    /** The locations that appear in the tab strip, in tab order. */
    val shownLocations: List<Location> get() = orderedLocations.filter { !it.isHidden }

    /** The locations kept out of the tab strip. They have no order of their own. */
    val hiddenLocations: List<Location> get() = orderedLocations.filter { it.isHidden }

    /**
     * Moves a shown location to another position among the shown ones. Both indices are positions
     * in [shownLocations]; hidden locations keep their place in [orderedLocations] and are stepped
     * over, so dragging never reshuffles something the user cannot see.
     */
    fun moveShownLocation(fromIndex: Int, toIndex: Int) {
        val shownIndices = orderedLocations.indices.filter { !orderedLocations[it].isHidden }
        val from = shownIndices.getOrNull(fromIndex) ?: return
        val to = shownIndices.getOrNull(toIndex) ?: return
        orderedLocations.add(to, orderedLocations.removeAt(from))
    }

    /** The repository takes each location's position in the list as its display order. */
    fun saveOrder() {
        val order = orderedLocations.toList()
        viewModelScope.launch { menuRepository.saveLocationOrder(order) }
    }

    fun toggleVisibility(location: Location) {
        val index = orderedLocations.indexOfFirst { it.LocationId == location.LocationId }
        if (index >= 0) {
            val updated = orderedLocations[index].copy(isHidden = !orderedLocations[index].isHidden)
            orderedLocations[index] = updated
            viewModelScope.launch { menuRepository.setLocationVisibility(updated, updated.isHidden) }
        }
    }
}
