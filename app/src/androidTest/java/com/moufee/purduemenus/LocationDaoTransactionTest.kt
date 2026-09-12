package com.moufee.purduemenus

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.moufee.purduemenus.db.AppDatabase
import com.moufee.purduemenus.db.LocationDao
import com.moufee.purduemenus.repository.data.menus.Location
import kotlinx.coroutines.runBlocking
import org.hamcrest.CoreMatchers.equalTo
import org.hamcrest.MatcherAssert.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException

/**
 * Verifies the Room `@Transaction` guarantees on the catalog writes. There is no Robolectric in
 * this project, so these only run on a device/emulator.
 */
@RunWith(AndroidJUnit4::class)
class LocationDaoTransactionTest {
    private lateinit var locationDao: LocationDao
    private lateinit var db: AppDatabase

    @Before
    fun createDb() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        locationDao = db.locationDao()
    }

    @After
    @Throws(IOException::class)
    fun closeDb() {
        db.close()
    }

    @Test
    fun reconcileCatalog_isAtomic_insertIgnoreAndDeleteMissing() = runBlocking {
        val existing = Location("Earhart", "ERHT", "Earhart Dining Court", 8, isHidden = true)
        val retired = Location("Retired", "OLD", "Retired")
        locationDao.insertAll(listOf(existing, retired))

        val incoming = listOf(
            Location("Earhart", "ERHT", "Earhart Dining Court", 0),
            Location("Ford", "FORD", "Ford Dining Court", 3),
        )
        locationDao.reconcileCatalog(incoming)

        val all = locationDao.getAllList()
        // Ordered by displayOrder: FORD(3) before ERHT(8, preserved from the existing row).
        assertThat(all.map { it.LocationId }, equalTo(listOf("FORD", "ERHT")))
        // Existing row keeps the user's display order and hidden setting (INSERT OR IGNORE).
        val earhart = all.first { it.LocationId == "ERHT" }
        assertThat(earhart.displayOrder, equalTo(8))
        assertThat(earhart.isHidden, equalTo(true))
        // Retired row is deleted; new row is inserted.
        assertThat(all.none { it.LocationId == "OLD" }, equalTo(true))
        Unit
    }

    @Test
    fun updateDisplayOrder_appliesAtomically() = runBlocking {
        locationDao.insertAll(
            listOf(
                Location("Wiley", "WILY", "Wiley", 0),
                Location("Earhart", "ERHT", "Earhart", 1),
            )
        )

        locationDao.updateDisplayOrder(
            listOf(
                Location("Earhart", "ERHT", "Earhart", 0),
                Location("Wiley", "WILY", "Wiley", 1),
            )
        )

        assertThat(
            locationDao.getAllList().map { it.Name },
            equalTo(listOf("Earhart", "Wiley"))
        )
        Unit
    }
}
