package com.moufee.purduemenus.util

import android.app.Service
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.coroutineScope
import kotlinx.coroutines.launch
import timber.log.Timber

class NetworkAvailabilityListener(
    context: Context,
    private val lifecycle: Lifecycle,
    onActiveCallback: () -> Unit,
) : DefaultLifecycleObserver {
    private val connectivityManager: ConnectivityManager = context.getSystemService(Service.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val request = NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()
    private var registered = false
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            Timber.d("Running")
            // ConnectivityManager delivers this on a binder thread, but the callback reaches the
            // ViewModel, which Hilt only permits to be touched from the main thread. The lifecycle
            // scope dispatches on main and is cancelled once the owner is destroyed, so a callback
            // still in flight after unregistering cannot outlive the Activity either.
            lifecycle.coroutineScope.launch { onActiveCallback() }
        }
    }

    init {
        lifecycle.addObserver(this)
    }

    override fun onStart(owner: LifecycleOwner) {
        if (registered) return
        connectivityManager.registerNetworkCallback(request, networkCallback)
        registered = true
    }

    override fun onStop(owner: LifecycleOwner) {
        if (!registered) return
        connectivityManager.unregisterNetworkCallback(networkCallback)
        registered = false
    }
}
