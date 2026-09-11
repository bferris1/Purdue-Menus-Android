package com.moufee.purduemenus

import com.apollographql.apollo.ApolloClient
import com.google.common.truth.Truth.assertThat
import com.moufee.purduemenus.api.MenuDownloader
import com.moufee.purduemenus.repository.data.menus.Location
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.joda.time.DateTimeZone
import org.joda.time.LocalDate
import org.joda.time.LocalTime
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.util.concurrent.TimeUnit

class MenuDownloaderTest {
    private lateinit var server: MockWebServer
    private lateinit var client: ApolloClient
    private lateinit var downloader: MenuDownloader
    private val date = LocalDate(2026, 9, 10)
    private val location = Location("Windsor", "WIND", "Windsor Dining Court")

    @Before fun setup() {
        server = MockWebServer()
        server.start()
        client = ApolloClient.Builder().serverUrl(server.url("/menus/v3/GraphQL").toString()).build()
        downloader = MenuDownloader(client)
    }

    @After fun teardown() {
        client.close()
        server.shutdown()
    }

    private fun response(status: String = "OPEN", start: String = "2026-09-10T18:00:00Z", end: String = "2026-09-10T21:00:00Z") = """
        {"data":{"diningCourtByLocationId":{"name":"Windsor","dailyMenu":{"meals":[
          {"name":"Late Lunch","status":"$status","startTime":"$start","endTime":"$end","stations":[
            {"name":"Salad Bar","items":[
              {"displayName":"Garden Salad","item":{"itemId":"e4527524-e34f-4c7b-ae2c-991f7c516115","traits":[{"name":"Vegetarian","type":"Preference"}]}},
              {"displayName":"Chicken","item":{"itemId":"chicken-id","traits":[{"name":"Milk","type":"Allergen"}]}}
            ]}
          ]},
          {"name":"Dinner","status":"CLOSED","startTime":null,"endTime":null,"stations":[]}
        ]}}}}
    """.trimIndent()

    @Test fun `maps menu names favorite IDs traits and Purdue times`() = runTest {
        val originalZone = DateTimeZone.getDefault()
        DateTimeZone.setDefault(DateTimeZone.forID("Pacific/Honolulu"))
        try {
            server.enqueue(MockResponse().setBody(response()))
            val day = downloader.getMenus(date, listOf(location))
            assertThat(day.date).isEqualTo(date)
            assertThat(day.hasLateLunch).isTrue()
            val meal = day.meals.getValue("Late Lunch").locations.getValue("Windsor")
            assertThat(meal.status).isEqualTo("Open")
            assertThat(meal.startTime).isEqualTo(LocalTime(14, 0))
            assertThat(meal.endTime).isEqualTo(LocalTime(17, 0))
            assertThat(meal.stations.single().name).isEqualTo("Salad Bar")
            val items = meal.stations.single().items
            assertThat(items[0].name).isEqualTo("Garden Salad")
            assertThat(items[0].id).isEqualTo("e4527524-e34f-4c7b-ae2c-991f7c516115")
            assertThat(items[0].isVegetarian).isTrue()
            assertThat(items[1].isVegetarian).isFalse()
            val closed = day.meals.getValue("Dinner")
            assertThat(closed.openLocations).isEmpty()
            assertThat(closed.locations.getValue("Windsor").startTime).isNull()
            assertThat(closed.locations.getValue("Windsor").endTime).isNull()
            val request = server.takeRequest(1, TimeUnit.SECONDS)!!
            assertThat(request.method).isEqualTo("POST")
            assertThat(request.path).isEqualTo("/menus/v3/GraphQL")
            val body = request.body.readUtf8()
            assertThat(body).contains("\"locationId\":\"WIND\"")
            assertThat(body).contains("\"date\":\"2026-09-10\"")
            assertThat(body).contains("GetDiningCourtMenu")
        } finally {
            DateTimeZone.setDefault(originalZone)
        }
    }

    @Test fun `winter times respect Purdue daylight saving rules`() = runTest {
        server.enqueue(MockResponse().setBody(response(start = "2026-01-10T19:00:00Z", end = "2026-01-10T22:00:00Z")))
        val menu = downloader.getMenus(LocalDate(2026, 1, 10), listOf(location))
        assertThat(menu.meals.getValue("Late Lunch").locations.getValue("Windsor").startTime).isEqualTo(LocalTime(14, 0))
    }

    @Test fun `unavailable and future statuses are never treated as open`() = runTest {
        for (status in listOf("UNAVAILABLE", "FUTURE_STATUS")) {
            server.enqueue(MockResponse().setBody(response(status)))
            val meal = downloader.getMenus(date, listOf(location)).meals.getValue("Late Lunch")
            assertThat(meal.openLocations).isEmpty()
            assertThat(meal.locations.getValue("Windsor").status).isEqualTo("Unavailable")
        }
    }

    @Test fun `null optional station name and traits are handled conservatively`() = runTest {
        server.enqueue(MockResponse().setBody(response().replace("\"name\":\"Salad Bar\"", "\"name\":null")
            .replace("[{\"name\":\"Vegetarian\",\"type\":\"Preference\"}]", "null")))
        val station = downloader.getMenus(date, listOf(location)).meals.getValue("Late Lunch").locations.getValue("Windsor").stations.single()
        assertThat(station.name).isEmpty()
        assertThat(station.items[0].isVegetarian).isFalse()
    }

    @Test fun `successful locations survive another location failure`() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.body.readUtf8().contains("\"locationId\":\"WIND\"")) MockResponse().setBody(response())
                else MockResponse().setResponseCode(503)
        }
        val day = downloader.getMenus(date, listOf(location, Location("Ford", "FORD", "Ford")))
        assertThat(day.meals.getValue("Late Lunch").locations.keys).containsExactly("Windsor")
        assertThat(server.requestCount).isEqualTo(2)
    }

    @Test fun `combines successful courts under the same meal name`() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val body = if (request.body.readUtf8().contains("\"locationId\":\"FORD\"")) {
                    response().replace("Windsor", "Ford")
                } else response()
                return MockResponse().setBody(body)
            }
        }
        val day = downloader.getMenus(date, listOf(location, Location("Ford", "FORD", "Ford")))
        assertThat(day.meals.keys).containsExactly("Late Lunch", "Dinner")
        assertThat(day.meals.getValue("Late Lunch").openLocations.keys).containsExactly("Windsor", "Ford")
    }

    @Test fun `missing malformed and partial menus fail rather than returning an empty day`() = runTest {
        val invalidBodies = listOf(
            """{"data":null}""",
            """{"data":{"diningCourtByLocationId":null}}""",
            """{"data":{"diningCourtByLocationId":{"name":"Windsor","dailyMenu":null}}}""",
            response().replace("\"data\":", "\"errors\":[{\"message\":\"Partial failure\"}],\"data\":"),
            response(start = "not-a-timestamp"),
            "not JSON",
        )
        for (body in invalidBodies) {
            server.enqueue(MockResponse().setBody(body))
            try {
                downloader.getMenus(date, listOf(location))
                throw AssertionError("Expected request failure")
            } catch (_: IOException) { }
        }
        server.enqueue(MockResponse().setResponseCode(503))
        try {
            downloader.getMenus(date, listOf(location))
            throw AssertionError("Expected HTTP failure")
        } catch (_: IOException) { }
    }

    @Test fun `empty successful menu and no requested locations return empty days`() = runTest {
        server.enqueue(MockResponse().setBody("""{"data":{"diningCourtByLocationId":{"name":"Windsor","dailyMenu":{"meals":[]}}}}"""))
        assertThat(downloader.getMenus(date, listOf(location)).meals).isEmpty()
        assertThat(downloader.getMenus(date, emptyList()).meals).isEmpty()
        assertThat(server.requestCount).isEqualTo(1)
    }

    @Test fun `cancelling requests does not produce an empty successful menu`() = runTest {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        var returned = false
        val job = launch {
            downloader.getMenus(date, listOf(location))
            returned = true
        }
        val request = withContext(Dispatchers.IO) { server.takeRequest(5, TimeUnit.SECONDS) }
        assertThat(request).isNotNull()
        job.cancelAndJoin()
        assertThat(returned).isFalse()
    }
}
