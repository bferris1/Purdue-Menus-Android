package com.moufee.purduemenus.repository

import com.apollographql.apollo.ApolloClient
import com.google.common.truth.Truth.assertThat
import com.moufee.purduemenus.db.LocationDao
import com.moufee.purduemenus.repository.data.menus.Location
import io.mockk.Called
import io.mockk.coEvery
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.ByteString.Companion.encodeUtf8
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
class GraphqlLocationsTest {
    private lateinit var server: MockWebServer
    private lateinit var client: ApolloClient
    private lateinit var repository: MenuRepository
    private lateinit var dao: LocationDao
    private val stored = mutableListOf<Location>()

    @Before
    fun setup() {
        server = MockWebServer()
        server.start()
        client = ApolloClient.Builder().serverUrl(server.url("/menus/v3/GraphQL").toString()).build()
        dao = mockk()
        // Model the reconcileCatalog transaction: INSERT OR IGNORE for existing keys (preserving
        // user preferences), then delete rows absent from the response.
        coEvery { dao.reconcileCatalog(any()) } answers {
            val incoming = firstArg<List<Location>>()
            incoming.forEach { court ->
                if (stored.none { it.LocationId == court.LocationId }) stored.add(court)
            }
            stored.removeAll { current -> incoming.none { it.LocationId == current.LocationId } }
        }
        repository = MenuRepository(client, TestScope(UnconfinedTestDispatcher()), dao, mockk(), mockk())
    }

    @After
    fun teardown() {
        client.close()
        server.shutdown()
    }

    private fun court(key: String, name: String = "Earhart", formalName: String = "null"): String =
        """{"__typename":"DiningCourt","id":"${"DiningCourt:$key".encodeUtf8().base64()}","name":"$name","formalName":$formalName}"""

    private fun enqueue(courts: String) {
        server.enqueue(MockResponse().setBody("""{"data":{"diningCourts":$courts}}"""))
    }

    @Test
    fun `fetches GraphQL and preserves legacy keys and user preferences`() = runTest {
        val saved = Location("Earhart", "ERHT", "Earhart Dining Court", 8, true)
        stored.add(saved)
        stored.add(Location("Retired", "OLD", "Retired"))
        enqueue("[${court("ERHT")},${court("FORD", "Ford", "\"Ford Dining Court\"")},${court("@TGP", "Sushi Boss at South Hall") }]")

        repository.refreshLocations()

        assertThat(stored.map { it.LocationId }).containsExactly("ERHT", "FORD", "@TGP")
        assertThat(stored.first()).isSameInstanceAs(saved)
        assertThat(saved.displayOrder).isEqualTo(8)
        assertThat(saved.isHidden).isTrue()
        assertThat(stored[1].FormalName).isEqualTo("Ford Dining Court")
        assertThat(stored[1].displayOrder).isEqualTo(3)
        assertThat(stored[2].FormalName).isEqualTo("Sushi Boss at South Hall")
        assertThat(stored[2].displayOrder).isEqualTo(100)
        val request = server.takeRequest(1, TimeUnit.SECONDS)!!
        assertThat(request.path).isEqualTo("/menus/v3/GraphQL")
        assertThat(request.method).isEqualTo("POST")
        assertThat(request.body.readUtf8()).contains("GetDiningCourts")
        assertThat(server.requestCount).isEqualTo(1)
    }

    @Test
    fun `partial GraphQL errors do not touch saved locations`() = runTest {
        server.enqueue(MockResponse().setBody("""{"data":{"diningCourts":[${court("ERHT")}]},"errors":[{"message":"Partial failure"}]}"""))
        repository.refreshLocations()
        verify { dao wasNot Called }
    }

    @Test
    fun `null data list or list entry do not touch saved locations`() = runTest {
        for (body in listOf("""{"data":null}""", """{"data":{"diningCourts":null}}""", """{"data":{"diningCourts":[${court("ERHT")},null]}}""")) {
            server.enqueue(MockResponse().setBody(body))
            repository.refreshLocations()
        }
        verify { dao wasNot Called }
    }

    @Test
    fun `malformed or unexpected global IDs reject the entire response`() = runTest {
        for (id in listOf("!!!", "RetailLocation:ERHT".encodeUtf8().base64(), "DiningCourt:".encodeUtf8().base64())) {
            enqueue("[${court("FORD", "Ford")},{\"__typename\":\"DiningCourt\",\"id\":\"$id\",\"name\":\"Earhart\",\"formalName\":null}]")
            repository.refreshLocations()
        }
        verify { dao wasNot Called }
    }

    @Test
    fun `duplicate IDs reject the entire response`() = runTest {
        enqueue("[${court("ERHT")},${court("ERHT")}]")
        repository.refreshLocations()
        verify { dao wasNot Called }
    }

    @Test
    fun `HTTP and malformed JSON failures do not touch saved locations`() = runTest {
        server.enqueue(MockResponse().setResponseCode(503))
        repository.refreshLocations()
        server.enqueue(MockResponse().setBody("not json"))
        repository.refreshLocations()
        verify { dao wasNot Called }
    }

    @Test
    fun `successful empty list removes retired locations`() = runTest {
        stored.add(Location("Retired", "OLD", "Retired"))
        enqueue("[]")
        repository.refreshLocations()
        assertThat(stored).isEmpty()
    }
}
