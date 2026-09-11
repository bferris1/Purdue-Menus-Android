package com.moufee.purduemenus.repository

import com.google.common.truth.Truth.assertThat
import com.moufee.purduemenus.api.MenuCache
import com.moufee.purduemenus.api.MenuDownloader
import com.moufee.purduemenus.db.LocationDao
import com.moufee.purduemenus.repository.data.menus.DayMenu
import com.moufee.purduemenus.repository.data.menus.Location
import com.moufee.purduemenus.util.Resource
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.joda.time.LocalDate
import org.junit.Before
import org.junit.Test
import java.io.IOException

class MenuRepositoryTest {
    private val date = LocalDate(2026, 9, 10)
    private val locations = listOf(Location("Windsor", "WIND", "Windsor"))
    private lateinit var cache: MenuCache
    private lateinit var downloader: MenuDownloader
    private lateinit var repository: MenuRepository

    @Before fun setup() {
        cache = mockk(relaxUnitFun = true)
        downloader = mockk()
        val dao = mockk<LocationDao>()
        every { dao.getVisible() } returns flowOf(locations)
        repository = MenuRepository(mockk(), mockk(), dao, downloader, cache)
    }

    @Test fun `all network failures preserve previously cached menu`() = runTest {
        val cached = DayMenu(date, emptyMap())
        every { cache.get(date) } returns cached
        coEvery { downloader.getMenus(date, locations) } throws IOException("Offline")
        val values = repository.observeVisibleMenus(date).toList()
        assertThat(values).containsExactly(Resource.Success(cached))
        verify(exactly = 0) { cache.put(any()) }
    }

    @Test fun `network failure without cache emits loading then error`() = runTest {
        every { cache.get(date) } returns null
        val failure = IOException("No menu available")
        coEvery { downloader.getMenus(date, locations) } throws failure
        val values = repository.observeVisibleMenus(date).toList()
        assertThat(values).containsExactly(Resource.Loading, Resource.Error(failure)).inOrder()
        verify(exactly = 0) { cache.put(any()) }
    }

    @Test fun `successful GraphQL domain menu is emitted and cached`() = runTest {
        every { cache.get(date) } returns null
        val fresh = DayMenu(date, emptyMap())
        coEvery { downloader.getMenus(date, locations) } returns fresh
        assertThat(repository.observeVisibleMenus(date).toList())
            .containsExactly(Resource.Loading, Resource.Success(fresh)).inOrder()
        verify(exactly = 1) { cache.put(fresh) }
    }

    @Test fun `cancelled refresh does not emit an error or update cache`() = runTest {
        every { cache.get(date) } returns null
        coEvery { downloader.getMenus(date, locations) } throws CancellationException("Cancelled")
        assertThat(repository.observeVisibleMenus(date).toList()).containsExactly(Resource.Loading)
        verify(exactly = 0) { cache.put(any()) }
    }
}
