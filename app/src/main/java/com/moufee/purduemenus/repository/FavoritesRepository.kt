package com.moufee.purduemenus.repository

import com.moufee.purduemenus.repository.data.menus.Favorite
import com.moufee.purduemenus.repository.data.menus.MenuItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Favorites live only on this device. The app used to mirror them to Purdue Dining for signed-in
 * users, but that depended on BoilerKey sign-in, which Purdue has retired.
 */
@Singleton
class FavoritesRepository @Inject constructor(
    private val localDataSource: FavoritesDataSource,
) {
    val favorites: Flow<List<Favorite>>
        get() = localDataSource.observeFavorites()
    val favoriteIDSet: Flow<Set<String>>
        get() = favorites.map { favoriteList -> favoriteList.map { it.itemId }.toSet() }

    // One lock per item, so two taps on the same dish serialize while taps on different dishes
    // do not wait on each other.
    private val itemLocks = mutableMapOf<String, Mutex>()
    private val itemLocksGuard = Mutex()

    /**
     * Adds or removes [item] as a favorite, deciding from the stored state rather than from a
     * snapshot the caller read earlier. Two fast taps cannot both see "not a favorite" and each
     * insert a row.
     *
     * @return true if the item is a favorite now.
     */
    suspend fun toggleFavorite(item: MenuItem): Boolean {
        val lock = itemLocksGuard.withLock { itemLocks.getOrPut(item.id) { Mutex() } }
        return lock.withLock {
            val existing = localDataSource.getFavoriteByItemId(item.id)
            if (existing == null) {
                addFavorite(item)
                true
            } else {
                localDataSource.removeFavorite(existing)
                false
            }
        }
    }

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
