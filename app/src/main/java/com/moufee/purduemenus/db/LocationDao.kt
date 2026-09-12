package com.moufee.purduemenus.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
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
     * Atomically brings the table to match [locations]: existing rows keep the user's display
     * order and hidden setting (INSERT OR IGNORE), and rows absent from the response are deleted.
     * A failure midway must not leave the table half-updated; the caller validates the response
     * before calling, so partial data never reaches this transaction.
     */
    @Transaction
    suspend fun reconcileCatalog(locations: List<Location>) {
        insertAll(locations)
        getAllList().forEach { current ->
            if (locations.none { it.LocationId == current.LocationId }) delete(current)
        }
    }

    /** Applies a new display order in one transaction. */
    @Transaction
    suspend fun updateDisplayOrder(order: List<Location>) {
        updateLocations(order)
    }
}
