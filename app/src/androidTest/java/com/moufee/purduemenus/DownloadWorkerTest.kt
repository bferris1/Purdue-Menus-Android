package com.moufee.purduemenus

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import com.moufee.purduemenus.db.LocationDao
import com.moufee.purduemenus.repository.MenuRepository
import com.moufee.purduemenus.repository.RefreshResult
import com.moufee.purduemenus.repository.data.menus.Location
import com.moufee.purduemenus.workers.DownloadWorker
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.hamcrest.CoreMatchers.equalTo
import org.hamcrest.CoreMatchers.instanceOf
import org.hamcrest.CoreMatchers.not
import org.hamcrest.MatcherAssert.assertThat
import org.joda.time.LocalDate
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException

/**
 * The worker's control flow and failure mapping are exercised here; the Room transaction
 * guarantees it relies on live in [LocationDaoTransactionTest].
 */
@RunWith(AndroidJUnit4::class)
class DownloadWorkerTest {
    private lateinit var context: Context
    private lateinit var locationDao: LocationDao
    private lateinit var repository: MenuRepository
    private lateinit var worker: DownloadWorker

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        locationDao = mockk()
        repository = mockk()
        worker = TestListenableWorkerBuilder<DownloadWorker>(context)
            .setWorkerFactory(object : androidx.work.WorkerFactory() {
                override fun createWorker(
                    appContext: Context,
                    workerClassName: String,
                    workerParameters: androidx.work.WorkerParameters,
                ) = DownloadWorker(
                    locationDao = locationDao,
                    repository = repository,
                    appContext = appContext,
                    workerParams = workerParameters,
                )
            })
            .build()
    }

    @Test
    fun emptyCatalog_retriesAndCachesNothing() = runBlocking {
        coEvery { repository.refreshLocations() } returns Unit
        coEvery { locationDao.getAllList() } returns emptyList()

        val result = worker.doWork()

        assertThat(result, instanceOf(ListenableWorker.Result.Retry::class.java))
        coVerify(exactly = 0) { repository.refreshDay(any()) }
        Unit
    }

    @Test
    fun populatedCatalog_prefetchesSevenDaysAndSucceeds() = runBlocking {
        coEvery { repository.refreshLocations() } returns Unit
        coEvery { locationDao.getAllList() } returns listOf(Location("Windsor", "WIND", "Windsor"))
        coEvery { repository.refreshDay(any()) } returns RefreshResult.Success

        val result = worker.doWork()

        assertThat(result, equalTo(ListenableWorker.Result.success()))
        // Today until today + 7, exclusive = 7 days.
        coVerify(exactly = 7) { repository.refreshDay(any()) }
        val first = LocalDate.now()
        coVerify { repository.refreshDay(first) }
        coVerify { repository.refreshDay(first.plusDays(6)) }
        Unit
    }

    @Test
    fun transientFailure_retries() = runBlocking {
        coEvery { repository.refreshLocations() } returns Unit
        coEvery { locationDao.getAllList() } returns listOf(Location("Windsor", "WIND", "Windsor"))
        coEvery { repository.refreshDay(any()) } returns RefreshResult.Failed(IOException("offline"))

        val result = worker.doWork()

        assertThat(result, instanceOf(ListenableWorker.Result.Retry::class.java))
        Unit
    }

    @Test
    fun nonTransientFailure_fails() = runBlocking {
        coEvery { repository.refreshLocations() } returns Unit
        coEvery { locationDao.getAllList() } returns listOf(Location("Windsor", "WIND", "Windsor"))
        // A malformed catalog / invalid ID is not recoverable by retrying.
        coEvery { repository.refreshDay(any()) } returns RefreshResult.Failed(IllegalStateException("malformed catalog"))

        val result = worker.doWork()

        // Failure is terminal, not a retry.
        assertThat(result, not(instanceOf(ListenableWorker.Result.Retry::class.java)))
        assertThat(result, instanceOf(ListenableWorker.Result.Failure::class.java))
        Unit
    }
}
