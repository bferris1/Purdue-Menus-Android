package com.moufee.purduemenus

import android.content.Context
import com.google.common.truth.Truth.assertThat
import com.moufee.purduemenus.api.MenuCache
import com.moufee.purduemenus.di.AppModule
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.joda.time.LocalDate
import org.joda.time.LocalTime
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class MenuCacheTest {
    @get:Rule val directory = TemporaryFolder()

    @Test fun `existing cache format and favorite IDs survive read and write`() = runTest {
        val context = mockk<Context>()
        every { context.cacheDir } returns directory.root
        val cache = MenuCache(context, AppModule().provideMoshi(), UnconfinedTestDispatcher(testScheduler))
        val date = LocalDate(2026, 9, 10)
        File(directory.root, "2026-09-10.day-menu.json").writeText("""
            {"date":"9/10/2026","meals":{"Late Lunch":{"name":"Late Lunch","locations":{
              "Windsor":{"diningCourtName":"Windsor","status":"Open","startTime":"14:00:00","endTime":"17:00:00",
                "stations":[{"name":"Salad Bar","items":[{"name":"Garden Salad","isVegetarian":true,"id":"legacy-favorite-id"}]}]}
            }}}}
        """.trimIndent())
        val menu = cache.get(date)!!
        assertThat(menu.hasLateLunch).isTrue()
        val meal = menu.meals.getValue("Late Lunch").locations.getValue("Windsor")
        assertThat(meal.startTime).isEqualTo(LocalTime(14, 0))
        assertThat(meal.stations.single().items.single().id).isEqualTo("legacy-favorite-id")
        cache.put(menu)
        assertThat(cache.get(date)).isEqualTo(menu)
    }
}
