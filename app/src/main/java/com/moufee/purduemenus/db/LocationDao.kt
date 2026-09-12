package com.moufee.purduemenus.db

import androidx.room.*
import com.moufee.purduemenus.repository.data.menus.Location
import kotlinx.coroutines.flow.Flow

@Dao
interface LocationDao {
    @Query("SELECT * from location ORDER BY displayOrder")
    fun getAll(): Flow<List<Location>>

    @Query("SELECT * from location ORDER BY displayOrder")
    suspend fun getAllList(): List<Location>

    @Query("SELECT * from location WHERE isHidden = 0 ORDER BY displayOrder")
    fun getVisible(): Flow<List<Location>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(locations: List<Location>)

    @Update
    suspend fun updateLocations(locations: List<Location>)

    @Update
    suspend fun updateLocations(vararg locations: Location)

    @Delete
    suspend fun delete(location: Location)

    /**
     * Brings the stored catalog in line with [locations] in one transaction: courts the API still
     * lists are inserted (IGNORE, so the user's display order and hidden flag survive), and courts
     * it no longer lists are removed. Doing both under one transaction means a failure partway
     * cannot leave the table holding half of one catalog and half of another.
     */
    @Transaction
    suspend fun reconcileCatalog(locations: List<Location>) {
        insertAll(locations)
        getAllList().forEach { current ->
            if (locations.none { it.LocationId == current.LocationId }) delete(current)
        }
    }

    /** Applies a whole ordering at once, so the tab strip is never observed mid-reorder. */
    @Transaction
    suspend fun updateDisplayOrder(order: List<Location>) {
        updateLocations(order)
    }
}
