package com.moufee.purduemenus

import android.content.Context
import android.content.ContextWrapper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import com.apollographql.apollo.ApolloClient
import com.google.common.truth.Truth.assertThat
import com.moufee.purduemenus.api.MenuCache
import com.moufee.purduemenus.api.MenuDownloader
import com.moufee.purduemenus.db.AppDatabase
import com.moufee.purduemenus.di.AppModule
import com.moufee.purduemenus.repository.MenuRepository
import com.moufee.purduemenus.repository.data.menus.DayMenu
import com.moufee.purduemenus.repository.data.menus.Location
import com.moufee.purduemenus.workers.DownloadWorker
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.joda.time.LocalDate
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException

/**
 * Covers the worker's control flow and, in particular, the outcome it reports: a prefetch that
 * fetched nothing used to be indistinguishable from a good one.
 */
@RunWith(AndroidJUnit4::class)
class DownloadWorkerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: AppDatabase
    private lateinit var cache: MenuCache
    private lateinit var downloader: MenuDownloader
    private lateinit var appScope: CoroutineScope
    private lateinit var repository: MenuRepository

    // Nothing is listening on this port, so refreshLocations fails the way it does offline.
    private val offlineApollo: ApolloClient =
        ApolloClient.Builder().serverUrl("http://127.0.0.1:1/GraphQL").build()

    // A cache directory of its own, so running this on a real device cannot delete the menus the
    // installed app has cached.
    private val testCacheDir = File(context.cacheDir, "download-worker-test")
    private val cacheContext = object : ContextWrapper(context) {
        override fun getCacheDir(): File = testCacheDir.also { it.mkdirs() }
    }

    private fun cachedMenuFiles(): List<File> =
        testCacheDir.listFiles { file -> file.name.endsWith(".day-menu.json") }?.toList() ?: emptyList()

    @Before
    fun setup() {
        testCacheDir.deleteRecursively()
        testCacheDir.mkdirs()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        cache = MenuCache(cacheContext, AppModule().provideMoshi(), Dispatchers.IO)
        downloader = mockk()
        appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        repository = MenuRepository(offlineApollo, appScope, db.locationDao(), downloader, cache)
    }

    @After
    fun teardown() {
        appScope.cancel()
        db.close()
        offlineApollo.close()
        testCacheDir.deleteRecursively()
    }

    private fun buildWorker(): DownloadWorker =
        TestListenableWorkerBuilder<DownloadWorker>(context)
            .setWorkerFactory(object : WorkerFactory() {
                override fun createWorker(
                    appContext: Context,
                    workerClassName: String,
                    workerParameters: WorkerParameters,
                ): ListenableWorker = DownloadWorker(repository, appContext, workerParameters)
            })
            .build()

    private suspend fun populateCatalog() {
        db.locationDao().insertAll(listOf(Location("Windsor", "WIND", "Windsor Dining Court", 0)))
    }

    @Test
    fun emptyCatalogRetriesAndCachesNothing(): Unit = runBlocking {
        val result = buildWorker().doWork()

        assertThat(result).isEqualTo(ListenableWorker.Result.retry())
        assertThat(cachedMenuFiles()).isEmpty()
    }

    @Test
    fun populatedCatalogCachesSevenDaysAndSucceeds(): Unit = runBlocking {
        populateCatalog()
        coEvery { downloader.getMenus(any(), any()) } answers { DayMenu(firstArg(), emptyMap()) }

        val result = buildWorker().doWork()

        assertThat(result).isEqualTo(ListenableWorker.Result.success())
        val today = LocalDate.now()
        val expected = (0..6).map { "${today.plusDays(it)}.day-menu.json" }
        assertThat(cachedMenuFiles().map { it.name }).containsExactlyElementsIn(expected)
    }

    @Test
    fun aFailedDayRetriesButKeepsTheDaysThatWorked(): Unit = runBlocking {
        populateCatalog()
        val today = LocalDate.now()
        val failingDay = today.plusDays(3)
        coEvery { downloader.getMenus(any(), any()) } answers {
            val date = firstArg<LocalDate>()
            if (date == failingDay) throw IOException("Offline") else DayMenu(date, emptyMap())
        }

        val result = buildWorker().doWork()

        assertThat(result).isEqualTo(ListenableWorker.Result.retry())
        assertThat(cachedMenuFiles().map { it.name })
            .doesNotContain("$failingDay.day-menu.json")
        assertThat(cachedMenuFiles()).hasSize(6)
    }

    @Test
    fun aNonTransientFailureIsNotRetried(): Unit = runBlocking {
        populateCatalog()
        coEvery { downloader.getMenus(any(), any()) } throws IllegalStateException("Malformed")

        val result = buildWorker().doWork()

        assertThat(result).isEqualTo(ListenableWorker.Result.failure())
        assertThat(cachedMenuFiles()).isEmpty()
    }
}
