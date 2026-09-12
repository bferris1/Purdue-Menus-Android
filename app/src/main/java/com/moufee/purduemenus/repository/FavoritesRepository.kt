package com.moufee.purduemenus.repository

import com.moufee.purduemenus.repository.data.menus.Favorite
import com.moufee.purduemenus.repository.data.menus.MenuItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

/**
 * Favorites live only on this device. The app used to mirror them to Purdue Dining for signed-in
 * users, but that depended on BoilerKey sign-in, which Purdue has retired.
 */
class FavoritesRepository @Inject constructor(
    private val localDataSource: FavoritesDataSource,
) {
    // Serializes toggles per item id so two fast taps cannot both read "not a favorite" and both
    // insert. Toggles for different items are not serialized against each other.
    private val toggles = ConcurrentHashMap<String, Mutex>()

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

    /**
     * Atomically flips [item]'s favorite state and returns the new state (true = now a favorite).
     * The decision is made from the database inside the same serialized coroutine, not from a
     * cached [Flow] snapshot that may be stale.
     */
    suspend fun toggleFavorite(item: MenuItem): Boolean =
        toggles.getOrPut(item.id) { Mutex() }.withLock {
            val existing = localDataSource.getFavoriteByItemId(item.id)
            if (existing != null) {
                localDataSource.removeFavorite(existing)
                false
            } else {
                localDataSource.addFavorite(
                    Favorite(
                        itemName = item.name,
                        favoriteId = UUID.randomUUID().toString(),
                        itemId = item.id,
                        isVegetarian = item.isVegetarian,
                    )
                )
                true
            }
        }

    suspend fun clearLocalFavorites() {
        localDataSource.removeAllFavorites()
    }
}
