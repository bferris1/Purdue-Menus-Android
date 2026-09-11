package com.moufee.purduemenus.repository

import androidx.lifecycle.LiveData
import com.apollographql.apollo.ApolloClient
import com.moufee.purduemenus.api.MenuCache
import com.moufee.purduemenus.api.MenuDownloader
import com.moufee.purduemenus.api.graphql.GetDiningCourtsQuery
import com.moufee.purduemenus.db.LocationDao
import com.moufee.purduemenus.repository.data.menus.DayMenu
import com.moufee.purduemenus.repository.data.menus.Location
import com.moufee.purduemenus.util.AppExecutors
import com.moufee.purduemenus.util.Resource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import okio.ByteString.Companion.decodeBase64
import org.joda.time.LocalDate
import timber.log.Timber
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.EmptyCoroutineContext

/**
 * Created by Ben on 22/07/2017.
 * Where all the menus live
 * Abstracts the data sources from the rest of the app
 * Creates threads to retrieve and process menu data
 */
@Singleton
class MenuRepository @Inject
constructor(private val apolloClient: ApolloClient,
            private val mAppExecutors: AppExecutors,
            private val mLocationDao: LocationDao,
            private val menuDownloader: MenuDownloader,
            private val menuCache: MenuCache) {

    val locations: LiveData<List<Location>>
        get() {
            updateLocationsFromNetwork()
            return mLocationDao.getAll()
        }

    // the first time this is called when the app is first installed (has no data) it will emit an empty list
    val visibleLocations: Flow<List<Location>>
        get() {
            updateLocationsFromNetwork()
            return mLocationDao.getVisible()
        }

    fun observeVisibleMenus(dateTime: LocalDate) = mLocationDao.getVisible().flatMapLatest {
        observeMenus(dateTime, it)
    }


    private fun observeMenus(dateTime: LocalDate, locations: List<Location>?): Flow<Resource<DayMenu>> = flow {
        if (locations == null) return@flow
        var fullMenu: DayMenu? = null
        try {
            fullMenu = menuCache.get(dateTime)
            if (fullMenu != null) {
                emit(Resource.Success(fullMenu))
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
        try {
            fullMenu = menuDownloader.getMenus(dateTime, locations)
            emit(Resource.Success(fullMenu))
            menuCache.put(fullMenu)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Exception) {
            Timber.e(t)
            if (fullMenu == null)
                emit(Resource.Error(t))
        }
    }.flowOn(Dispatchers.IO)

    fun updateLocations(vararg locations: Location) {
        mAppExecutors.diskIO().execute { mLocationDao.updateLocations(*locations) }
    }

    fun updateLocations(locations: List<Location>) {
        mAppExecutors.diskIO().execute { mLocationDao.updateLocations(locations) }
    }

    private fun updateLocationsFromNetwork() {
        CoroutineScope(EmptyCoroutineContext + Dispatchers.IO).launch {
            refreshLocations()
        }
    }

    internal suspend fun refreshLocations() {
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
            // IGNORE on existing keys preserves the user's display order and hidden setting.
            mLocationDao.insertAll(locations)
            val currentLocations = mLocationDao.getAllList()
            currentLocations.forEach { current ->
                if (locations.none { it.LocationId == current.LocationId }) mLocationDao.delete(current)
            }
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
