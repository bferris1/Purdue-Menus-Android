package com.moufee.purduemenus.util

import com.google.common.truth.Truth.assertThat
import org.joda.time.DateTime
import org.junit.Test

class DateTimeHelperTest {

    private fun mealAt(hour: Int, minute: Int = 0) =
        DateTimeHelper.getMealBeingServed(DateTime(2026, 9, 10, hour, minute))

    @Test
    fun `names the meal being served through the day`() {
        assertThat(mealAt(7)).isEqualTo("Breakfast")
        assertThat(mealAt(9, 59)).isEqualTo("Breakfast")
        assertThat(mealAt(10)).isEqualTo("Lunch")
        assertThat(mealAt(13, 59)).isEqualTo("Lunch")
        assertThat(mealAt(14)).isEqualTo("Late Lunch")
        assertThat(mealAt(16, 59)).isEqualTo("Late Lunch")
        assertThat(mealAt(17)).isEqualTo("Dinner")
        assertThat(mealAt(21, 59)).isEqualTo("Dinner")
    }

    @Test
    fun `names no meal once the kitchens close for the night`() {
        assertThat(mealAt(22)).isNull()
        assertThat(mealAt(23, 59)).isNull()
    }
}
