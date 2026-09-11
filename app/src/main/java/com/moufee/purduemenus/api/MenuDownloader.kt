package com.moufee.purduemenus.api

import com.apollographql.apollo.ApolloClient
import com.moufee.purduemenus.api.graphql.GetDiningCourtMenuQuery
import com.moufee.purduemenus.api.graphql.type.MealStatus
import com.moufee.purduemenus.repository.data.menus.DayMenu
import com.moufee.purduemenus.repository.data.menus.DiningCourtMeal
import com.moufee.purduemenus.repository.data.menus.Location
import com.moufee.purduemenus.repository.data.menus.Meal
import com.moufee.purduemenus.repository.data.menus.MenuItem
import com.moufee.purduemenus.repository.data.menus.Station
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.supervisorScope
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.joda.time.LocalDate
import org.joda.time.LocalTime
import timber.log.Timber
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MenuDownloader @Inject constructor(private val apolloClient: ApolloClient) {
    suspend fun getMenus(date: LocalDate, locations: List<Location>): DayMenu = supervisorScope {
        val requests = locations.map { location ->
            async { getLocationMenu(date, location) }
        }
        var lastException: IOException? = null
        val menus = requests.mapNotNull { request ->
            try {
                request.await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                Timber.e(e, "Menu request failed")
                lastException = e
                null
            }
        }
        if (menus.isEmpty()) lastException?.let { throw it }

        val meals = linkedMapOf<String, MutableMap<String, DiningCourtMeal>>()
        menus.forEach { locationMeals ->
            locationMeals.forEach { (mealName, meal) ->
                meals.getOrPut(mealName) { linkedMapOf() }[meal.diningCourtName] = meal
            }
        }
        DayMenu(date, meals.mapValues { (name, courts) -> Meal(name, courts) })
    }

    private suspend fun getLocationMenu(date: LocalDate, location: Location): Map<String, DiningCourtMeal> {
        val response = apolloClient.query(GetDiningCourtMenuQuery(location.LocationId, date.toString())).execute()
        response.exception?.let { throw IOException("Menu request failed for ${location.Name}", it) }
        // A partially resolved menu is not a complete menu for this location.
        if (!response.errors.isNullOrEmpty()) {
            throw IOException("Menu query returned errors for ${location.Name}: ${response.errors}")
        }
        val court = response.data?.diningCourtByLocationId
            ?: throw IOException("Missing dining court ${location.LocationId}")
        val menu = court.dailyMenu ?: throw IOException("Missing menu for ${location.Name} on $date")
        return menu.meals.associate { meal ->
            meal.name to DiningCourtMeal(
                diningCourtName = court.name,
                status = when (meal.status) {
                    MealStatus.OPEN -> "Open"
                    MealStatus.CLOSED -> "Closed"
                    else -> "Unavailable"
                },
                startTime = meal.startTime?.toPurdueTime(),
                endTime = meal.endTime?.toPurdueTime(),
                stations = meal.stations.map { station ->
                    Station(station.name.orEmpty(), station.items.map { appearance ->
                        MenuItem(
                            name = appearance.displayName,
                            id = appearance.item.itemId,
                            isVegetarian = appearance.item.traits.orEmpty().any {
                                it.name == "Vegetarian" && it.type == "Preference"
                            },
                        )
                    })
                },
            )
        }
    }
}

private val purdueTimeZone = DateTimeZone.forID("America/Indiana/Indianapolis")

private fun String.toPurdueTime(): LocalTime = try {
    DateTime.parse(this).withZone(purdueTimeZone).toLocalTime()
} catch (e: IllegalArgumentException) {
    throw IOException("Invalid menu timestamp", e)
}
