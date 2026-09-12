package com.moufee.purduemenus.repository

import com.apollographql.apollo.ApolloClient
import com.google.common.truth.Truth.assertThat
import com.moufee.purduemenus.api.MenuCache
import com.moufee.purduemenus.api.MenuDownloader
import com.moufee.purduemenus.api.graphql.GetDiningCourtsQuery
import com.moufee.purduemenus.db.LocationDao
import com.moufee.purduemenus.repository.data.menus.DayMenu
import com.moufee.purduemenus.repository.data.menus.Location
import com.moufee.purduemenus.repository.data.menus.Meal
import com.moufee.purduemenus.util.Resource
import io.mockk.Called
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.joda.time.LocalDate
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class MenuRepositoryTest {
    private val date = LocalDate(2026, 9, 10)
    private val locations = listOf(Location("Windsor", "WIND", "Windsor"))
    private lateinit var cache: MenuCache
    private lateinit var downloader: MenuDownloader
    private lateinit var apolloClient: ApolloClient
    private lateinit var dao: LocationDao

    @Before fun setup() {
        cache = mockk(relaxUnitFun = true)
        downloader = mockk()
        apolloClient = mockk(relaxed = true)
        dao = mockk(relaxUnitFun = true)
        coEvery { dao.getAllList() } returns locations
        every { dao.getVisible() } returns flowOf(locations)
        every { dao.getAll() } returns flowOf(locations)
    }

    /**
     * The application scope is the test's own background scope: it shares the virtual clock, is
     * torn down with the test, and — like the real one — is not something runTest waits on.
     */
    private fun TestScope.newRepository() =
        MenuRepository(apolloClient, backgroundScope, dao, downloader, cache)

    /** Collects [MenuRepository.observeMenus] until everything scheduled has run. */
    private fun TestScope.collectMenus(repository: MenuRepository): List<Resource<DayMenu>> {
        val values = mutableListOf<Resource<DayMenu>>()
        backgroundScope.launch { repository.observeMenus(date).collect { values.add(it) } }
        runCurrent()
        return values
    }

    @Test fun `all network failures preserve previously cached menu`() = runTest {
        val cached = DayMenu(date, emptyMap())
        coEvery { cache.get(date) } returns cached
        coEvery { downloader.getMenus(date, locations) } throws IOException("Offline")
        assertThat(collectMenus(newRepository())).containsExactly(Resource.Success(cached))
        coVerify(exactly = 0) { cache.put(any()) }
    }

    @Test fun `network failure without cache emits loading then error`() = runTest {
        coEvery { cache.get(date) } returns null
        val failure = IOException("No menu available")
        coEvery { downloader.getMenus(date, locations) } throws failure
        assertThat(collectMenus(newRepository()))
            .containsExactly(Resource.Loading, Resource.Error(failure)).inOrder()
        coVerify(exactly = 0) { cache.put(any()) }
    }

    @Test fun `successful GraphQL domain menu is emitted and cached`() = runTest {
        coEvery { cache.get(date) } returns null
        val fresh = DayMenu(date, emptyMap())
        coEvery { downloader.getMenus(date, locations) } returns fresh
        assertThat(collectMenus(newRepository()))
            .containsExactly(Resource.Loading, Resource.Success(fresh)).inOrder()
        coVerify(exactly = 1) { cache.put(fresh) }
    }

    @Test fun `cancelled refresh does not emit an error or update cache`() = runTest {
        coEvery { cache.get(date) } returns null
        coEvery { downloader.getMenus(date, locations) } throws CancellationException("Cancelled")
        assertThat(collectMenus(newRepository())).containsExactly(Resource.Loading)
        coVerify(exactly = 0) { cache.put(any()) }
    }

    @Test fun `observing locations performs no network work`() = runTest {
        val repository = newRepository()
        backgroundScope.launch { repository.observeLocations().collect { } }
        backgroundScope.launch { repository.observeVisibleLocations().collect { } }
        runCurrent()
        verify { apolloClient wasNot Called }
        coVerify(exactly = 0) { downloader.getMenus(any(), any()) }
    }

    @Test fun `concurrent refreshes of the same day share one download`() = runTest {
        val fresh = DayMenu(date, emptyMap())
        val gate = CompletableDeferred<Unit>()
        var downloads = 0
        coEvery { downloader.getMenus(date, locations) } coAnswers {
            downloads++
            gate.await()
            fresh
        }
        val repository = newRepository()

        val first = async { repository.refreshDay(date) }
        val second = async { repository.refreshDay(date) }
        runCurrent()
        gate.complete(Unit)
        runCurrent()

        assertThat(downloads).isEqualTo(1)
        assertThat(first.await()).isEqualTo(RefreshResult.Success(fresh))
        assertThat(second.await()).isEqualTo(RefreshResult.Success(fresh))
        coVerify(exactly = 1) { cache.put(fresh) }
    }

    @Test fun `a worker refresh joins a refresh already running for the same day`() = runTest {
        coEvery { cache.get(date) } returns null
        val fresh = DayMenu(date, emptyMap())
        val gate = CompletableDeferred<Unit>()
        var downloads = 0
        coEvery { downloader.getMenus(date, locations) } coAnswers {
            downloads++
            gate.await()
            fresh
        }
        val repository = newRepository()

        // The screen starts observing, then the worker asks for the same day while it is in flight.
        val emissions = mutableListOf<Resource<DayMenu>>()
        backgroundScope.launch { repository.observeMenus(date).collect { emissions.add(it) } }
        runCurrent()
        val worker = async { repository.refreshDay(date) }
        runCurrent()
        gate.complete(Unit)
        runCurrent()

        assertThat(downloads).isEqualTo(1)
        assertThat(worker.await()).isEqualTo(RefreshResult.Success(fresh))
        assertThat(emissions).containsExactly(Resource.Loading, Resource.Success(fresh)).inOrder()
    }

    @Test fun `cancelling one caller does not abort the shared download`() = runTest {
        val fresh = DayMenu(date, emptyMap())
        val gate = CompletableDeferred<Unit>()
        var downloads = 0
        coEvery { downloader.getMenus(date, locations) } coAnswers {
            downloads++
            gate.await()
            fresh
        }
        val repository = newRepository()

        val leaving = async { repository.refreshDay(date) }
        val staying = async { repository.refreshDay(date) }
        runCurrent()
        leaving.cancel()
        runCurrent()
        gate.complete(Unit)
        runCurrent()

        assertThat(downloads).isEqualTo(1)
        assertThat(staying.await()).isEqualTo(RefreshResult.Success(fresh))
        coVerify(exactly = 1) { cache.put(fresh) }
    }

    @Test fun `an empty catalog refreshes locations first and caches nothing`() = runTest {
        coEvery { dao.getAllList() } returns emptyList()
        val repository = newRepository()

        assertThat(repository.refreshDay(date)).isEqualTo(RefreshResult.EmptyCatalog)

        verify { apolloClient.query(any<GetDiningCourtsQuery>()) }
        coVerify(exactly = 0) { downloader.getMenus(any(), any()) }
        coVerify(exactly = 0) { cache.put(any()) }
    }

    @Test fun `an empty catalog surfaces an error rather than an empty menu`() = runTest {
        coEvery { dao.getAllList() } returns emptyList()
        coEvery { cache.get(date) } returns null
        val emissions = collectMenus(newRepository())
        assertThat(emissions).hasSize(2)
        assertThat(emissions[0]).isEqualTo(Resource.Loading)
        assertThat(emissions[1]).isInstanceOf(Resource.Error::class.java)
        coVerify(exactly = 0) { cache.put(any()) }
    }

    @Test fun `saving an order snapshots it and writes positions as display order`() = runTest {
        val order = listOf(
            Location("Wiley", "WILY", "Wiley", displayOrder = 7),
            Location("Ford", "FORD", "Ford", displayOrder = 2),
        )
        val written = mutableListOf<List<Location>>()
        coEvery { dao.updateDisplayOrder(any()) } answers { written.add(firstArg()) }
        val repository = newRepository()
        val submitted = order.toMutableList()

        repository.saveLocationOrder(submitted)
        // The caller's list is UI state and can change before the accepted write runs.
        submitted.clear()
        runCurrent()

        assertThat(written).hasSize(1)
        assertThat(written.single().map { it.LocationId }).containsExactly("WILY", "FORD").inOrder()
        assertThat(written.single().map { it.displayOrder }).containsExactly(0, 1).inOrder()
    }

    @Test fun `the most recently submitted order is the one that lands`() = runTest {
        val first = listOf(Location("Wiley", "WILY", "Wiley"), Location("Ford", "FORD", "Ford"))
        val second = first.reversed()
        val written = mutableListOf<List<Location>>()
        coEvery { dao.updateDisplayOrder(any()) } answers { written.add(firstArg()) }
        val repository = newRepository()

        repository.saveLocationOrder(first)
        repository.saveLocationOrder(second)
        runCurrent()

        assertThat(written.last().map { it.LocationId }).containsExactly("FORD", "WILY").inOrder()
    }

    /** The reconnect refresh: it downloaded, but its result never used to reach the screen. */
    @Test fun `a later refresh reaches an observer already on screen`() = runTest {
        coEvery { cache.get(date) } returns null
        val first = DayMenu(date, emptyMap())
        val second = DayMenu(date, mapOf("Dinner" to Meal("Dinner", emptyMap())))
        coEvery { downloader.getMenus(date, locations) } returnsMany listOf(first, second)
        val repository = newRepository()

        val emissions = mutableListOf<Resource<DayMenu>>()
        backgroundScope.launch { repository.observeMenus(date).collect { emissions.add(it) } }
        runCurrent()
        repository.refreshDay(date)
        runCurrent()

        assertThat(emissions).containsExactly(
            Resource.Loading, Resource.Success(first), Resource.Success(second),
        ).inOrder()
    }

    @Test fun `paging through many days does not accumulate state without bound`() = runTest {
        coEvery { cache.get(any()) } returns null
        coEvery { downloader.getMenus(any(), any()) } answers { DayMenu(firstArg(), emptyMap()) }
        val repository = newRepository()

        repeat(40) { offset ->
            backgroundScope.launch { repository.observeMenus(date.plusDays(offset)).collect { } }
            runCurrent()
        }

        assertThat(repository.observedDayCount).isEqualTo(14)
    }

    @Test fun `hiding a court does not re-download the day`() = runTest {
        coEvery { cache.get(date) } returns null
        val fresh = DayMenu(date, emptyMap())
        var downloads = 0
        coEvery { downloader.getMenus(date, locations) } coAnswers { downloads++; fresh }
        val repository = newRepository()

        backgroundScope.launch { repository.observeMenus(date).collect { } }
        runCurrent()
        repository.setLocationVisibility(locations.single(), hidden = true)
        runCurrent()

        assertThat(downloads).isEqualTo(1)
    }
}
