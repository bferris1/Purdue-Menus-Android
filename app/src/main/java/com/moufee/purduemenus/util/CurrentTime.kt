package com.moufee.purduemenus.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import org.joda.time.DateTime

/**
 * The current time, rounded down to the hour and kept up to date while the screen is showing.
 *
 * Everything on the menus screen that depends on the clock — which meal is being served, whether
 * the date bar spells out the day — changes on the hour, so the state only moves at each hour
 * boundary and nothing recomposes in between. A phone left on this screen would otherwise keep
 * showing whatever was true when it was first composed.
 *
 * The wait is restarted whenever the screen comes back to the foreground: a device that dozed
 * through the delay cannot be trusted to have woken up on the hour.
 */
@Composable
fun rememberCurrentHour(): State<DateTime> {
    val lifecycleOwner = LocalLifecycleOwner.current
    return produceState(initialValue = currentHour(), lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val hour = currentHour()
                value = hour
                delay(hour.plusHours(1).millis - DateTime.now().millis)
            }
        }
    }
}

private fun currentHour(): DateTime = DateTime.now().hourOfDay().roundFloorCopy()
