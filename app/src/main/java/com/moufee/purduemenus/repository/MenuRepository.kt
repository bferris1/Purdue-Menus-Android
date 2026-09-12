package com.moufee.purduemenus.repository

import com.apollographql.apollo.ApolloClient
import com.moufee.purduemenus.api.MenuCache
import com.moufee.purduemenus.api.MenuDownloader
import com.moufee.purduemenus.api.graphql.GetDiningCourtsQuery
import com.moufee.purduemenus.db.LocationDao
import com.moufee.purduemenus.di.ApplicationScope
import com.moufee.purduemenus.repository.data.menus.DayMenu
import com.moufee.purduemenus.repository.data.menus.Location
import com.moufee.purduemenus.util.Resource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okio.ByteString.Companion.decodeBase64
import org.joda.time.LocalDate
import timber.log.Timber
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/** Outcome of an imperative day refresh, e.g. from `DownloadWorker` or a user pull. */
sealed interface RefreshResult {
    data object Success : RefreshResult

    /** No locations are known, even after trying to populate the catalog. Not a menu failure. */
    data object EmptyCatalog : RefreshResult

    data class Failed(val cause: Throwable) : RefreshResult
}

/**
 * Created by Ben on 22/07/2017.
 * Where all the menus live
 * Abstracts the data sources from the rest of the app
 *
 * All APIs are side-effect-free observers or explicit suspend/accepted-write operations; no
 * network work starts until something calls [refreshLocations], [refreshDay], or collects
 * [observeMenus].
 */
@Singleton
class MenuRepository @Inject
constructor(private val apolloClient: ApolloClient,
            @ApplicationScope private val appScope: CoroutineScope,
            val locationDao: LocationDao,
            private val menuDownloader: MenuDownloader,
            private val menuCache: MenuCache) {

    /** All locations in display order. Observing performs no network work. */
    fun observeLocations(): Flow<List<Location>> = locationDao.getAll()

    /** Locations that are not hidden, in display order. Observing performs no network work. */
    fun observeVisibleLocations(): Flow<List<Location>> = locationDao.getVisible()

    /**
     * Menu for one day, cache-first then a (shared, single-flighted) network refresh. Fetches
     * against the full catalog — filtering on visibility and sorting are the consumer's job, so
     * hiding a court never re-downloads the day. A failed refresh emits [Resource.Error] only
     * when nothing was emitted from cache, and cancellation is rethrown, never swallowed.
     */
    fun observeMenus(date: LocalDate): Flow<Resource<DayMenu>> = flow {
        val cached = try {
            menuCache.get(date)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Exception) {
            Timber.e(t)
            null
        }
        if (cached != null) {
            emit(Resource.Success(cached))
        } else {
            emit(Resource.Loading)
        }
        when (val result = refreshDay(date)) {
            // The refresh wrote the cache; read it back so collectors share one emission.
            RefreshResult.Success -> menuCache.get(date)?.let { emit(Resource.Success(it)) }
            // A refresh that fails while cached content is on screen is silent — by contract,
            // Resource.Error is only emitted when the cache produced nothing.
            RefreshResult.EmptyCatalog ->
                if (cached == null) emit(Resource.Error(IOException("No dining court locations available")))
            is RefreshResult.Failed ->
                if (cached == null) emit(Resource.Error(result.cause))
        }
    }

    // region Refresh single-flighting
    //
    // Concurrent refreshDay(date) callers (and collectors of observeMenus, each of which joins this
    // same refresh) are single-flighted here: shareIn can only share *observers*, so imperative
    // refreshes need an explicit in-flight registry.

    private val inFlight = mutableMapOf<LocalDate, Deferred<RefreshResult>>()
    private val inFlightLock = Mutex()

    /**
     * Refreshes the menu for [date], returning a typed [RefreshResult]. Concurrent callers join
     * a single in-flight download; the download runs on [appScope], so cancelling a joiner does
     * not abort it. An empty day is never persisted, so an empty catalog can never poison the
     * cache with seven successful-but-empty days.
     */
    suspend fun refreshDay(date: LocalDate): RefreshResult {
        val job = inFlightLock.withLock {
            inFlight[date]?.takeIf { it.isActive }
                ?: appScope.async { runRefresh(date) }.also { inFlight[date] = it }
        }
        return job.await()
    }

    private suspend fun runRefresh(date: LocalDate): RefreshResult {
        try {
            var catalog = locationDao.getAllList()
            if (catalog.isEmpty()) {
                // The catalog used to be populated implicitly by a property getter; nothing else
                // initializes it now, so an empty catalog must be reconciled before fetching.
                refreshLocations()
                catalog = locationDao.getAllList()
            }
            if (catalog.isEmpty()) return RefreshResult.EmptyCatalog
            val menu = menuDownloader.getMenus(date, catalog)
            try {
                menuCache.put(menu)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Exception) {
                // A menu that downloaded but could not be written is still a successful refresh;
                // observers simply won't see it served from cache next time.
                Timber.e(t, "Could not cache menu for %s", date)
            }
            return RefreshResult.Success
        } catch (e: CancellationException) {
            throw e
        } catch (t: Exception) {
            Timber.e(t, "Failed to refresh menu for %s", date)
            return RefreshResult.Failed(t)
        } finally {
            inFlightLock.withLock { inFlight.remove(date) }
        }
    }

    // endregion

    // region Accepted writes: latest-wins by revision

    // Order and visibility writes are *accepted*: they launch on appScope and return once accepted,
    // so navigation never waits on durability and a cancelled caller cannot abandon a half-applied
    // write. A single Mutex across each transaction prevents interleaving, and each accepted write
    // carries a monotonically increasing revision — one older than the last committed revision is
    // dropped, making concurrent saves deterministic without relying on arrival order.
    private val writeMutex = Mutex()
    private var lastCommittedRevision = 0L
    private val nextRevision = AtomicLong(0)

    /** Accepts a new display order; [order] carries the new `displayOrder` values. */
    fun saveLocationOrder(order: List<Location>) = acceptWrite(nextRevision.incrementAndGet()) {
        locationDao.updateDisplayOrder(order)
    }

    /** Accepts a visibility change for one location. */
    fun setLocationVisibility(location: Location, hidden: Boolean) = acceptWrite(nextRevision.incrementAndGet()) {
        locationDao.updateLocations(location.copy(isHidden = hidden))
    }

    internal fun acceptWrite(revision: Long, write: suspend () -> Unit) {
        appScope.launch {
            writeMutex.withLock {
                if (revision > lastCommittedRevision) {
                    write()
                    lastCommittedRevision = revision
                }
            }
        }
    }

    // endregion

    /**
     * Reconciles the location catalog with the server. The entire response is validated before any
     * write, and the write is a single [LocationDao.reconcileCatalog] transaction: partial data
     * must never delete or half-update saved locations.
     */
    suspend fun refreshLocations() {
        val locationsDefaultOrder = mapOf("Earhart" to 0, "Windsor" to 1, "Wiley" to 2, "Ford" to 3, "Hillenbrand" to 4)
        try {
            val response = apolloClient.query(GetDiningCourtsQuery()).execute()
            response.exception?.let { throw IOException("Locations request failed", it) }
            if (!response.errors.isNullOrEmpty()) {
                throw IOException("Locations query returned errors: ${response.errors}")
            }
            val courts = response.data?.diningCourts
                ?: throw IOException("Missing dining court list")
            // Validate the entire response before writing: partial data must never delete saved locations.
            val locations = courts.map { court ->
                court ?: throw IOException("Incomplete dining court list")
                Location(
                    Name = court.name,
                    LocationId = court.id.toLegacyLocationId(),
                    FormalName = court.formalName ?: court.name,
                    displayOrder = locationsDefaultOrder[court.name] ?: 100,
                )
            }
            if (locations.map { it.LocationId }.toSet().size != locations.size) {
                throw IOException("Duplicate dining court IDs")
            }
            // INSERT OR IGNORE on existing keys preserves the user's display order and hidden setting.
            locationDao.reconcileCatalog(locations)
        } catch (e: IOException) {
            Timber.e(e, "Could not refresh locations from GraphQL")
        }
    }
}

// Purdue currently encodes global IDs as Base64("DiningCourt:<v2 LocationId>").
// Keep the legacy Room key; reject an unexpected format instead of replacing saved rows.
private fun String.toLegacyLocationId(): String {
    val decoded = decodeBase64()?.utf8() ?: throw IOException("Invalid dining court ID")
    val prefix = "DiningCourt:"
    if (!decoded.startsWith(prefix)) throw IOException("Unexpected dining court ID type")
    return decoded.removePrefix(prefix).also { key ->
        if (key.isBlank() || key.any { it.isWhitespace() || it == ':' || it == '\uFFFD' }) {
            throw IOException("Invalid legacy location key")
        }
    }
}
