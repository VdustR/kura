package com.vdustr.kura.core.prefetch

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

enum class NetworkPrefetchMode {
    ALWAYS,
    UNMETERED,
    DISABLED,
}

data class PrefetchConfig(
    val mode: NetworkPrefetchMode = NetworkPrefetchMode.ALWAYS,
    val readerAheadCount: Int = 4,
    val feedAheadCount: Int = 3,
    val maxConcurrentJobs: Int = 2,
)

interface NetworkPolicyChecker {
    fun shouldPrefetch(mode: NetworkPrefetchMode): Boolean
}

class AndroidNetworkPolicyChecker(context: Context) : NetworkPolicyChecker {
    private val manager = context.getSystemService(ConnectivityManager::class.java)

    override fun shouldPrefetch(mode: NetworkPrefetchMode): Boolean {
        val caps = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
        return mode != NetworkPrefetchMode.DISABLED &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            (mode == NetworkPrefetchMode.ALWAYS || caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))
    }

    fun eligibility(mode: NetworkPrefetchMode) = callbackFlow {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                trySend(shouldPrefetch(mode))
            }

            override fun onLost(network: Network) {
                trySend(shouldPrefetch(mode))
            }
        }
        manager.registerDefaultNetworkCallback(callback)
        trySend(shouldPrefetch(mode))
        awaitClose { manager.unregisterNetworkCallback(callback) }
    }.distinctUntilChanged()
}
