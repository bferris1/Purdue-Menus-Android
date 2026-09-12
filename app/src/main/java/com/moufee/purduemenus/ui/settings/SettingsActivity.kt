package com.moufee.purduemenus.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.moufee.purduemenus.AppPreferences
import com.moufee.purduemenus.BuildConfig
import com.moufee.purduemenus.preferences.AppPreferenceManager
import com.moufee.purduemenus.preferences.AppPreferencesSerializer
import com.moufee.purduemenus.repository.MenuRepository
import com.moufee.purduemenus.ui.theme.MenusTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Settings Activity
 */
@AndroidEntryPoint
class SettingsActivity : AppCompatActivity() {
    @Inject
    lateinit var appPreferenceManager: AppPreferenceManager

    @Inject
    lateinit var mMenuRepository: MenuRepository

    override fun recreate() {
        finish()
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        startActivity(intent)
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                appPreferenceManager.preferencesFlow.collect {
                    when (it.nightMode) {
                        AppPreferences.NightMode.OFF -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)
                        AppPreferences.NightMode.ON -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
                        AppPreferences.NightMode.FOLLOW_SYSTEM -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
                        else -> { }
                    }
                }
            }
        }
        setContent {
            MenusTheme {
                val preferences by appPreferenceManager.preferencesFlow
                    .collectAsState(initial = AppPreferencesSerializer.defaultValue)
                val locationsFlow = remember { mMenuRepository.observeLocations() }
                val locations by locationsFlow.collectAsState(initial = emptyList())
                SettingsScreen(
                    preferences = preferences,
                    shownLocationCount = locations.count { !it.isHidden },
                    hiddenLocationCount = locations.count { it.isHidden },
                    versionName = BuildConfig.VERSION_NAME,
                    onShowServingTimesChanged = { value ->
                        lifecycleScope.launch { appPreferenceManager.setShowServingTimes(value) }
                    },
                    onShowFavoriteCountsChanged = { value ->
                        lifecycleScope.launch { appPreferenceManager.setShowFavoriteCounts(value) }
                    },
                    onHideClosedLocationsChanged = { value ->
                        lifecycleScope.launch { appPreferenceManager.setHideClosedDiningCourts(value) }
                    },
                    onNightModeSelected = { mode ->
                        lifecycleScope.launch { appPreferenceManager.setNightMode(mode) }
                    },
                    onDiningCourtOrderClicked = { startActivity(Intent(this, CustomOrderActivity::class.java)) },
                    onPrivacyPolicyClicked = {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://android.menus.benferris.dev/privacy")))
                    },
                    onNavigateUp = ::finish,
                )
            }
        }
    }

    companion object {
        fun getIntent(packageContext: Context?): Intent {
            return Intent(packageContext, SettingsActivity::class.java)
        }
    }
}
