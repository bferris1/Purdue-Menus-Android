package com.moufee.purduemenus.repository

import com.moufee.purduemenus.repository.data.menus.Favorite
import com.moufee.purduemenus.repository.data.menus.MenuItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject

/**
 * Favorites live only on this device. The app used to mirror them to Purdue Dining for signed-in
 * users, but that depended on BoilerKey sign-in, which Purdue has retired.
 */
class FavoritesRepository @Inject constructor(
    private val localDataSource: FavoritesDataSource,
) {
    val favorites: Flow<List<Favorite>>
        get() = localDataSource.observeFavorites()
    val favoriteIDSet: Flow<Set<String>>
        get() = favorites.map { favoriteList -> favoriteList.map { it.itemId }.toSet() }

    suspend fun addFavorite(item: MenuItem) {
        localDataSource.addFavorite(
            Favorite(
                itemName = item.name,
                favoriteId = UUID.randomUUID().toString(),
                itemId = item.id,
                isVegetarian = item.isVegetarian,
            )
        )
    }

    suspend fun removeFavorite(item: MenuItem) {
        localDataSource.getFavoriteByItemId(item.id)?.let { favorite ->
            localDataSource.removeFavorite(favorite)
        }
    }

    suspend fun clearLocalFavorites() {
        localDataSource.removeAllFavorites()
    }
}
