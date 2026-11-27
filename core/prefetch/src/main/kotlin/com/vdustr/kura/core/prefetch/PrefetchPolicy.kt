package com.vdustr.kura.core.prefetch

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

enum class NetworkPrefetchMode {
    WIFI_ONLY,
    ALWAYS,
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

class AndroidNetworkPolicyChecker(
    private val context: Context,
) : NetworkPolicyChecker {

    override fun shouldPrefetch(mode: NetworkPrefetchMode): Boolean {
        return when (mode) {
            NetworkPrefetchMode.DISABLED -> false
            NetworkPrefetchMode.ALWAYS -> isConnected()
            NetworkPrefetchMode.WIFI_ONLY -> isUnmeteredOrWifi()
        }
    }

    private fun isConnected(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun isUnmeteredOrWifi(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }
}
