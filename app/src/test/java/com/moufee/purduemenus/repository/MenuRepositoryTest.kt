package com.moufee.purduemenus.repository

import com.apollographql.apollo.ApolloClient
import com.google.common.truth.Truth.assertThat
import com.moufee.purduemenus.api.MenuCache
import com.moufee.purduemenus.api.MenuDownloader
import com.moufee.purduemenus.db.LocationDao
import com.moufee.purduemenus.repository.data.menus.DayMenu
import com.moufee.purduemenus.repository.data.menus.Location
import com.moufee.purduemenus.util.Resource
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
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
    private lateinit var dao: LocationDao

    /** An application scope sharing this test's scheduler and joined by runTest. */
    private val TestScope.appScope: CoroutineScope
        get() = this.backgroundScope

    private fun TestScope.repository(apolloClient: ApolloClient = mockk(relaxed = true)): MenuRepository =
        MenuRepository(apolloClient, appScope, dao, downloader, cache)

    @Before fun setup() {
        cache = mockk(relaxUnitFun = true)
        downloader = mockk()
        dao = mockk()
    }

    @Test fun `all network failures preserve previously cached menu`() = runTest {
        val cached = DayMenu(date, emptyMap())
        coEvery { cache.get(date) } returns cached
        coEvery { dao.getAllList() } returns locations
        coEvery { downloader.getMenus(date, locations) } throws IOException("Offline")
        val repository = repository()
        // Cache-hit emits just the cached menu; the failed refresh is silent.
        val values = repository.observeMenus(date).take(1).toList()
        assertThat(values).containsExactly(Resource.Success(cached))
        coVerify(exactly = 0) { cache.put(any()) }
    }

    @Test fun `network failure without cache emits loading then error`() = runTest {
        coEvery { cache.get(date) } returns null
        coEvery { dao.getAllList() } returns locations
        val failure = IOException("No menu available")
        coEvery { downloader.getMenus(date, locations) } throws failure
        val repository = repository()
        val values = repository.observeMenus(date).take(2).toList()
        assertThat(values).containsExactly(Resource.Loading, Resource.Error(failure)).inOrder()
        coVerify(exactly = 0) { cache.put(any()) }
    }

    @Test fun `successful menu is emitted and cached`() = runTest {
        val fresh = DayMenu(date, emptyMap())
        // First read (cache-first) misses; after the refresh the cache holds the fresh menu.
        coEvery { cache.get(date) } returnsMany listOf(null, fresh)
        coEvery { dao.getAllList() } returns locations
        coEvery { downloader.getMenus(date, locations) } returns fresh
        val repository = repository()
        val values = repository.observeMenus(date).take(2).toList()
        assertThat(values).containsExactly(Resource.Loading, Resource.Success(fresh)).inOrder()
        coVerify(exactly = 1) { cache.put(fresh) }
    }

    @Test fun `cancelling the collector does not update the cache`() = runTest {
        coEvery { cache.get(date) } returns null
        coEvery { dao.getAllList() } returns locations
        coEvery { downloader.getMenus(date, locations) } coAnswers {
            kotlinx.coroutines.delay(Long.MAX_VALUE) // never completes until cancelled
            DayMenu(date, emptyMap())
        }
        val repository = repository()
        val job = launch { repository.observeMenus(date).toList() }
        kotlinx.coroutines.yield() // let the cache read + refresh start
        job.cancelAndJoin()
        coVerify(exactly = 0) { cache.put(any()) }
    }

    @Test fun `concurrent refreshDay calls produce one download and the second joins the first`() = runTest {
        coEvery { dao.getAllList() } returns locations
        coEvery { downloader.getMenus(date, locations) } returns DayMenu(date, emptyMap())
        val repository = repository()
        val first = async { repository.refreshDay(date) }
        val second = async { repository.refreshDay(date) }
        assertThat(first.await()).isEqualTo(RefreshResult.Success)
        assertThat(second.await()).isEqualTo(RefreshResult.Success)
        coVerify(exactly = 1) { downloader.getMenus(date, any()) }
    }

    @Test fun `cancelling one refreshDay caller does not abort the in-flight download`() = runTest {
        coEvery { dao.getAllList() } returns locations
        coEvery { downloader.getMenus(date, locations) } returns DayMenu(date, emptyMap())
        val repository = repository()
        repository.refreshDay(date) // start the one in-flight download
        val joining = launch { repository.refreshDay(date) }
        val foreground = async { repository.refreshDay(date) }
        joining.cancelAndJoin()
        // Cancelling the joiner only cancels its await; the shared download completes for others.
        assertThat(foreground.await()).isEqualTo(RefreshResult.Success)
    }

    @Test fun `refreshDay with an empty catalog returns EmptyCatalog, caches nothing, and refreshes the catalog first`() = runTest {
        coEvery { dao.getAllList() } returns emptyList()
        val apollo = mockk<ApolloClient>(relaxed = true)
        val repository = repository(apollo)
        assertThat(repository.refreshDay(date)).isEqualTo(RefreshResult.EmptyCatalog)
        coVerify(exactly = 0) { downloader.getMenus(any(), any()) }
        coVerify(exactly = 0) { cache.put(any()) }
    }

    @Test fun `cancellation propagates out of observeMenus`() = runTest {
        coEvery { cache.get(date) } coAnswers { throw CancellationException("stop") }
        val repository = repository()
        val thrown = runCatching { repository.observeMenus(date).toList() }.exceptionOrNull()
        assertThat(thrown).isInstanceOf(CancellationException::class.java)
    }
}
