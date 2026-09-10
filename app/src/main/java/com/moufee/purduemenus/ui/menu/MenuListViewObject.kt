package com.moufee.purduemenus.ui.menu

import androidx.compose.runtime.Immutable
import com.moufee.purduemenus.repository.data.menus.MenuItem

/**
 * One station and the items served at it, rendered as a single card.
 */
@Immutable
data class StationViewObject(
    val stationName: String,
    val items: List<MenuItemViewObject>,
) {
    val favoriteCount = items.count { it.isFavorite }
}

@Immutable
data class MenuItemViewObject(
    val menuItem: MenuItem,
    val id: String,
    val name: String,
    val isVegetarian: Boolean,
    val isFavorite: Boolean,
)
