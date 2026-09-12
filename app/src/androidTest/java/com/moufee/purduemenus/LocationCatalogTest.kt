package com.moufee.purduemenus

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.moufee.purduemenus.db.AppDatabase
import com.moufee.purduemenus.db.LocationDao
import com.moufee.purduemenus.repository.data.menus.Location
import io.mockk.coEvery
import io.mockk.spyk
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException

/**
 * The catalog transactions need a real database: Room's `@Transaction` guarantees cannot be
 * exercised from the JVM test source set, which has no Robolectric here.
 */
@RunWith(AndroidJUnit4::class)
class LocationCatalogTest {
    private lateinit var db: AppDatabase
    private lateinit var dao: LocationDao

    @Before
    fun createDb() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        dao = db.locationDao()
    }

    @After
    fun closeDb() = db.close()

    @Test
    fun reconcileKeepsUserSettingsAddsNewCourtsAndDropsRetiredOnes() = runBlocking {
        dao.insertAll(
            listOf(
                Location("Earhart", "ERHT", "Earhart Dining Court", displayOrder = 8, isHidden = true),
                Location("Retired", "OLD", "Retired Dining Court", displayOrder = 1),
            )
        )

        dao.reconcileCatalog(
            listOf(
                Location("Earhart", "ERHT", "Earhart Dining Court", displayOrder = 0),
                Location("Ford", "FORD", "Ford Dining Court", displayOrder = 3),
            )
        )

        val stored = dao.getAllList().associateBy { it.LocationId }
        assertThat(stored.keys).containsExactly("ERHT", "FORD")
        // IGNORE on the existing key, so the user's order and hidden flag survive a refresh.
        assertThat(stored.getValue("ERHT").displayOrder).isEqualTo(8)
        assertThat(stored.getValue("ERHT").isHidden).isTrue()
        assertThat(stored.getValue("FORD").displayOrder).isEqualTo(3)
    }

    @Test
    fun reconcileWithAnEmptyCatalogClearsTheTable() = runBlocking {
        dao.insertAll(listOf(Location("Earhart", "ERHT", "Earhart Dining Court")))
        dao.reconcileCatalog(emptyList())
        assertThat(dao.getAllList()).isEmpty()
    }

    /**
     * The insert and the delete are one unit of work: a failure partway must leave the table as it
     * was, not holding half of one catalog and half of another.
     */
    @Test
    fun aFailureMidwayThroughReconcileRollsBackTheWholeTransaction() = runBlocking {
        val existing = Location("Retired", "OLD", "Retired Dining Court", displayOrder = 4, isHidden = true)
        dao.insertAll(listOf(existing))

        val faultyDao = spyk(dao)
        coEvery { faultyDao.delete(any()) } throws IOException("Database went away")

        val incoming = listOf(Location("Ford", "FORD", "Ford Dining Court", displayOrder = 3))
        runCatching { faultyDao.reconcileCatalog(incoming) }
            .also { assertThat(it.exceptionOrNull()).isInstanceOf(IOException::class.java) }

        // The insert of Ford happened before the delete threw; rollback must undo it.
        val stored = dao.getAllList()
        assertThat(stored.map { it.LocationId }).containsExactly("OLD")
        assertThat(stored.single().displayOrder).isEqualTo(4)
        assertThat(stored.single().isHidden).isTrue()
    }

    @Test
    fun updateDisplayOrderAppliesTheWholeOrdering() = runBlocking {
        val courts = listOf(
            Location("Earhart", "ERHT", "Earhart Dining Court", displayOrder = 0),
            Location("Ford", "FORD", "Ford Dining Court", displayOrder = 1),
            Location("Wiley", "WILY", "Wiley Dining Court", displayOrder = 2),
        )
        dao.insertAll(courts)

        dao.updateDisplayOrder(
            listOf(
                courts[2].copy(displayOrder = 0),
                courts[0].copy(displayOrder = 1),
                courts[1].copy(displayOrder = 2),
            )
        )

        // getAllList orders by displayOrder, so this is the tab order the user would see.
        assertThat(dao.getAllList().map { it.LocationId })
            .containsExactly("WILY", "ERHT", "FORD").inOrder()
    }
}
