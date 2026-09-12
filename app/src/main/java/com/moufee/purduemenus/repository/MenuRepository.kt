package com.moufee.purduemenus.repository

import androidx.annotation.VisibleForTesting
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
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okio.ByteString.Companion.decodeBase64
import org.joda.time.LocalDate
import timber.log.Timber
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The outcome of one day's refresh. An empty catalog is called out separately because it is not a
 * menu failure — there is simply nothing to ask for yet — and the two want different handling:
 * the worker retries an empty catalog, while the UI has nothing to show either way.
 */
sealed interface RefreshResult {
    data class Success(val menu: DayMenu) : RefreshResult
    data object EmptyCatalog : RefreshResult
    data class Failed(val cause: Throwable) : RefreshResult
}

/**
 * Created by Ben on 22/07/2017.
 * Where all the menus live
 * Abstracts the data sources from the rest of the app
 *
 * Observing never causes a fetch: every network call is an explicit [refreshDay] or
 * [refreshLocations]. Menus are fetched for the whole catalog, so hiding a dining court is a
 * display concern for the consumer and never re-downloads the day.
 */
@Singleton
class MenuRepository @Inject
constructor(private val apolloClient: ApolloClient,
            @ApplicationScope private val appScope: CoroutineScope,
            private val mLocationDao: LocationDao,
            private val menuDownloader: MenuDownloader,
            private val menuCache: MenuCache) {

    /**
     * What one observed day needs: the shared menu flow, and the channel each refresh of that day
     * announces its outcome on — so a refresh triggered from anywhere (a reconnect, the prefetch
     * worker) reaches whoever is watching that day.
     */
    private class DayStream(
        val results: MutableSharedFlow<RefreshResult>,
        val menus: Flow<Resource<DayMenu>>,
    )

    // Held in recency order and capped: paging far into the future must not accumulate a menu per
    // date for the life of the process.
    private val dayStreams = LinkedHashMap<LocalDate, DayStream>()
    private val dayStreamsLock = Mutex()

    /** Guards the cap above against regressing into unbounded growth. */
    @get:VisibleForTesting
    internal val observedDayCount: Int get() = dayStreams.size

    private val inFlight = mutableMapOf<LocalDate, Deferred<RefreshResult>>()
    private val inFlightLock = Mutex()

    private val writeLock = Mutex()
    private val orderRevision = AtomicLong()
    private var committedOrderRevision = 0L

    fun observeLocations(): Flow<List<Location>> = mLocationDao.getAll()

    fun observeVisibleLocations(): Flow<List<Location>> = mLocationDao.getVisible()

    /**
     * Emits the cached menu for [date] if there is one, then the refreshed menu. Collectors of the
     * same date share one upstream, so two screens watching today do not fetch it twice.
     */
    fun observeMenus(date: LocalDate): Flow<Resource<DayMenu>> = flow {
        // The map is reached from a suspend context so it can be guarded by a Mutex; the function
        // itself cannot suspend because callers need a Flow back without awaiting anything.
        emitAll(dayStreamFor(date).menus)
    }

    private suspend fun dayStreamFor(date: LocalDate): DayStream = dayStreamsLock.withLock {
        // Re-inserting moves the entry to the most-recent end of the LinkedHashMap.
        dayStreams.remove(date)?.also { dayStreams[date] = it } ?: newDayStream(date).also {
            dayStreams[date] = it
            while (dayStreams.size > MAX_OBSERVED_DAYS) {
                // Evicting only stops future observers from sharing it; anyone still collecting an
                // evicted stream keeps their own copy until they stop.
                dayStreams.remove(dayStreams.keys.first())
            }
        }
    }

    private fun newDayStream(date: LocalDate): DayStream {
        // DROP_OLDEST because a refresh result is a notification: a refresh must never block —
        // and so hold up a caller awaiting it — waiting for a screen to keep up.
        val results = MutableSharedFlow<RefreshResult>(
            extraBufferCapacity = 4,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )
        return DayStream(results, createMenuFlow(date, results))
    }

    private fun createMenuFlow(
        date: LocalDate,
        results: MutableSharedFlow<RefreshResult>,
    ): Flow<Resource<DayMenu>> = flow {
        var latest: DayMenu? = null
        try {
            latest = menuCache.get(date)
            if (latest != null) {
                emit(Resource.Success(latest))
                Timber.d("getFullMenu: Read from file!")
            } else {
                Timber.d("Could not read from file")
                emit(Resource.Loading)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Exception) {
            emit(Resource.Loading)
            Timber.e(t)
        }
        // Subscribe before triggering the first refresh, so its result cannot be missed. Staying
        // subscribed afterwards is what makes a later refresh — the reconnect one especially —
        // actually reach the screen instead of only updating the cache.
        results
            .onSubscription { appScope.launch { refreshDay(date) } }
            .collect { result ->
                // An error surfaces only when we have never had a menu to show: a stale menu on
                // screen is better than an error replacing it.
                when (result) {
                    is RefreshResult.Success -> {
                        latest = result.menu
                        emit(Resource.Success(result.menu))
                    }
                    is RefreshResult.Failed ->
                        if (latest == null) emit(Resource.Error(result.cause))
                    RefreshResult.EmptyCatalog ->
                        if (latest == null) emit(Resource.Error(IOException("No dining courts available")))
                }
            }
    }.shareIn(appScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    /**
     * Refreshes one day, joining a refresh already running for that date instead of starting a
     * second download. The work runs on the application scope, so a caller that goes away mid-flight
     * abandons only its own wait.
     */
    suspend fun refreshDay(date: LocalDate): RefreshResult {
        val job = inFlightLock.withLock {
            inFlight[date]?.takeIf { it.isActive } ?: appScope.async { runRefresh(date) }.also { started ->
                inFlight[date] = started
                started.invokeOnCompletion {
                    appScope.launch {
                        inFlightLock.withLock { if (inFlight[date] === started) inFlight.remove(date) }
                    }
                }
            }
        }
        return job.await()
    }

    private suspend fun runRefresh(date: LocalDate): RefreshResult {
        val result = try {
            // Nothing else populates the catalog any more, so an empty one is initialized here
            // rather than left to a side effect somewhere else.
            var locations = mLocationDao.getAllList()
            if (locations.isEmpty()) {
                refreshLocations()
                locations = mLocationDao.getAllList()
            }
            // With no locations MenuDownloader would return a successful, empty DayMenu. Caching
            // that would report an empty day as a good one, so stop before writing anything.
            if (locations.isEmpty()) {
                RefreshResult.EmptyCatalog
            } else {
                val menu = menuDownloader.getMenus(date, locations)
                try {
                    menuCache.put(menu)
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Exception) {
                    // A menu we could not write to disk is still a menu we can show.
                    Timber.e(t, "Could not cache menu for %s", date)
                }
                RefreshResult.Success(menu)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Exception) {
            Timber.e(t)
            RefreshResult.Failed(t)
        }
        // Non-creating: a date nobody is watching (the worker's week, say) allocates nothing.
        dayStreamsLock.withLock { dayStreams[date] }?.results?.tryEmit(result)
        return result
    }

    /** Hides or shows a dining court. Accepted on the application scope; see [saveLocationOrder]. */
    suspend fun setLocationVisibility(location: Location, hidden: Boolean) {
        val updated = location.copy(isHidden = hidden)
        appScope.launch {
            writeLock.withLock { mLocationDao.updateLocations(updated) }
        }
    }

    /**
     * Saves the tab order, taking each location's position in [order] as its display order.
     *
     * The write is *accepted*, not awaited: it runs on the application scope so leaving the screen
     * cannot abandon a half-applied order.
     *
     * Two saves can therefore be outstanding at once, and on a multi-threaded dispatcher their two
     * launched bodies can reach [writeLock] in either order regardless of which was submitted
     * first. The revision is what settles that: a write older than the last committed one is
     * dropped rather than applied over it, so the order the user submitted last is the order that
     * survives.
     */
    suspend fun saveLocationOrder(order: List<Location>) {
        val revision = orderRevision.incrementAndGet()
        // Snapshot now: the caller's list is UI state that can change while this write is pending.
        val snapshot = order.mapIndexed { index, location -> location.copy(displayOrder = index) }
        appScope.launch {
            writeLock.withLock {
                if (revision < committedOrderRevision) {
                    Timber.d("Dropping stale location order revision %d", revision)
                    return@withLock
                }
                committedOrderRevision = revision
                mLocationDao.updateDisplayOrder(snapshot)
            }
        }
    }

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
            // Insert-IGNORE and delete-missing together, so a failure cannot leave a partial catalog.
            withContext(NonCancellable) {
                writeLock.withLock { mLocationDao.reconcileCatalog(locations) }
            }
        } catch (e: IOException) {
            Timber.e(e, "Could not refresh locations from GraphQL")
        }
    }
}

/** Roughly two weeks of paging; beyond that the oldest observed day is dropped. */
private const val MAX_OBSERVED_DAYS = 14

// Purdue currently encodes global IDs as Base64("DiningCourt:<v2 LocationId>").
// Keep the legacy Room key; reject an unexpected format instead of replacing saved rows.
private fun String.toLegacyLocationId(): String {
    val decoded = decodeBase64()?.utf8() ?: throw IOException("Invalid dining court ID")
    val prefix = "DiningCourt:"
    if (!decoded.startsWith(prefix)) throw IOException("Unexpected dining court ID type")
    return decoded.removePrefix(prefix).also { key ->
        if (key.isBlank() || key.any { it.isWhitespace() || it == ':' || it == '�' }) {
            throw IOException("Invalid legacy location key")
        }
    }
}
