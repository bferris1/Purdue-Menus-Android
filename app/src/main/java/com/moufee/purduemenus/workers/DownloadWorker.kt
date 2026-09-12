package com.moufee.purduemenus.workers

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import com.moufee.purduemenus.db.LocationDao
import com.moufee.purduemenus.di.ChildWorkerFactory
import com.moufee.purduemenus.repository.MenuRepository
import com.moufee.purduemenus.repository.RefreshResult
import org.joda.time.LocalDate
import timber.log.Timber
import java.io.IOException
import javax.inject.Inject


/**
 * Prefetches the next 7 days of menus into the disk cache. Routes every day through
 * [MenuRepository.refreshDay], so a prefetch joins (rather than duplicates) a foreground refresh
 * for the same date, and so an empty day is never persisted. The catalog is initialized before
 * prefetching because on a fresh install this worker can run before any UI has populated the
 * location table.
 */
class DownloadWorker(
        private val locationDao: LocationDao,
        private val repository: MenuRepository,
        private val appContext: Context,
        workerParams: WorkerParameters) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        // Nothing else initializes the catalog now, and prefetching against an empty catalog would
        // report success for seven empty days. Initialize it up front and give up (retry) if it
        // stays empty.
        repository.refreshLocations()
        if (locationDao.getAllList().isEmpty()) {
            Timber.w("Location catalog is empty; scheduling retry")
            return Result.retry()
        }

        val today = LocalDate.now()
        val oneWeek = today.plusDays(7)
        var current = today
        var sawTransientFailure = false

        while (current.isBefore(oneWeek)) {
            when (val result = repository.refreshDay(current)) {
                RefreshResult.Success -> Timber.d("Cached menu %s", current.toString())
                RefreshResult.EmptyCatalog -> {
                    // The catalog was non-empty above but emptied mid-run; treat as transient.
                    Timber.w("Catalog emptied while prefetching %s", current)
                    sawTransientFailure = true
                }
                is RefreshResult.Failed -> {
                    Timber.e(result.cause, "Failed to prefetch %s", current)
                    if (!result.cause.isTransient()) return Result.failure()
                    sawTransientFailure = true
                }
            }
            current = current.plusDays(1)
        }
        return if (sawTransientFailure) Result.retry() else Result.success()
    }

    /** IO-level failures (network, malformed responses) are worth retrying; anything else is not. */
    private fun Throwable.isTransient(): Boolean = causeChain().any { it is IOException }

    private fun Throwable.causeChain(): Sequence<Throwable> = generateSequence(this) { it.cause }


    class Factory @Inject constructor(
        private val locationDao: LocationDao,
        private val repository: MenuRepository,
    ) : ChildWorkerFactory {
        override fun create(appContext: Context, params: WorkerParameters): ListenableWorker {
            return DownloadWorker(locationDao = locationDao, repository = repository, appContext = appContext, workerParams = params)
        }
    }
}
