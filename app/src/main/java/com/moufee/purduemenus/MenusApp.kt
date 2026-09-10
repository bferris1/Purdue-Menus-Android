package com.moufee.purduemenus

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.appcompat.app.AppCompatDelegate
import androidx.work.Configuration
import com.moufee.purduemenus.di.MenusWorkerFactory
import com.moufee.purduemenus.preferences.AppPreferenceManager
import com.moufee.purduemenus.preferences.KEY_PREF_LOGGED_IN
import com.moufee.purduemenus.preferences.KEY_PREF_PASSWORD
import com.moufee.purduemenus.preferences.KEY_PREF_USERNAME
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import timber.log.Timber
import timber.log.Timber.DebugTree
import javax.inject.Inject

/**
 * The Application for this App
 * Allows Dagger Android injection
 * Sets night mode according to preferences when the app starts
 */
@HiltAndroidApp
class MenusApp : Application(), Configuration.Provider {

    @Inject
    lateinit var mSharedPreferences: SharedPreferences

    @Inject
    lateinit var mWorkerFactory: MenusWorkerFactory

    @Inject
    lateinit var preferenceManager: AppPreferenceManager

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(mWorkerFactory).build()


    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) {
            Timber.plant(DebugTree())
        }

        clearLegacyLoginState()

        runBlocking {
            when (preferenceManager.preferencesFlow.first().nightMode) {
                AppPreferences.NightMode.OFF -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)
                AppPreferences.NightMode.ON -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
                AppPreferences.NightMode.FOLLOW_SYSTEM -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
                else -> {}
            }
        }
    }

    /**
     * Sign-in was removed when Purdue retired BoilerKey, so anything the old login left behind is
     * dead weight. Clear it once rather than leaving a username and session cookies on disk for an
     * account the app can no longer use. "CookiePersistence" is the store the PersistentCookieJar
     * library wrote to before it was removed.
     */
    private fun clearLegacyLoginState() {
        if (mSharedPreferences.contains(KEY_PREF_LOGGED_IN) ||
            mSharedPreferences.contains(KEY_PREF_USERNAME) ||
            mSharedPreferences.contains(KEY_PREF_PASSWORD)
        ) {
            mSharedPreferences.edit {
                remove(KEY_PREF_LOGGED_IN)
                remove(KEY_PREF_USERNAME)
                remove(KEY_PREF_PASSWORD)
            }
        }
        getSharedPreferences("CookiePersistence", Context.MODE_PRIVATE).let { cookies ->
            if (cookies.all.isNotEmpty()) cookies.edit { clear() }
        }
    }
}