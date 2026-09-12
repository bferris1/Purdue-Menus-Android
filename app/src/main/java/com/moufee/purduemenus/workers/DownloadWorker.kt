package com.moufee.purduemenus.workers

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import com.moufee.purduemenus.di.ChildWorkerFactory
import com.moufee.purduemenus.repository.MenuRepository
import com.moufee.purduemenus.repository.RefreshResult
import org.joda.time.LocalDate
import timber.log.Timber
import java.io.IOException
import javax.inject.Inject


/**
 * Prefetches the next week of menus into the disk cache.
 *
 * Refreshes run through [MenuRepository], so a prefetch and a foreground refresh for the same day
 * join one download instead of issuing two.
 */
class DownloadWorker(
        private val menuRepository: MenuRepository,
        private val appContext: Context,
        private val workerParams: WorkerParameters) : CoroutineWorker(appContext, workerParams) {
    override suspend fun doWork(): Result {
        // On a fresh install this can run before any screen has populated the catalog. Without
        // this the week would be fetched against an empty location list, which produces seven
        // empty days that look like successes.
        menuRepository.refreshLocations()

        val today = LocalDate.now()
        val oneWeek = today.plusDays(7)
        var current = today
        var failure: Throwable? = null

        while (current.isBefore(oneWeek)) {
            when (val result = menuRepository.refreshDay(current)) {
                is RefreshResult.Success -> Timber.d("Cached menu %s", current)
                // No locations known even after refreshing them: no day can succeed, so stop
                // rather than walk the week, and come back when there is something to fetch.
                RefreshResult.EmptyCatalog -> {
                    Timber.w("No dining courts available; retrying prefetch later")
                    return Result.retry()
                }
                is RefreshResult.Failed -> {
                    Timber.e(result.cause, "Could not prefetch %s", current)
                    failure = result.cause
                }
            }
            current = current.plusDays(1)
        }

        return when {
            failure == null -> Result.success()
            // Network and request failures are worth another attempt; anything else is a fault
            // retrying will not clear.
            failure is IOException -> Result.retry()
            else -> Result.failure()
        }
    }


    class Factory @Inject constructor(private val menuRepository: MenuRepository) : ChildWorkerFactory {
        override fun create(appContext: Context, params: WorkerParameters): ListenableWorker {
            return DownloadWorker(menuRepository = menuRepository, appContext = appContext, workerParams = params)
        }
    }
}
