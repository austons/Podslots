package com.austonstewart.podslots.data.scheduling

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

/**
 * Network policy checks (PRD §5.9 DC-6): episode audio only over WiFi unless the user
 * allows cellular; feed metadata refreshes are permitted on any connection.
 */
class ConnectivityChecker(private val context: Context) {

    /** True when metadata (feeds, search) may be fetched on the current connection. */
    fun canRefreshMetadata(): Boolean = hasInternet()

    /**
     * True when episode audio may be transferred now: any connection if
     * [cellularAllowed], otherwise WiFi/unmetered only (DC-6).
     */
    fun canDownloadNow(cellularAllowed: Boolean): Boolean =
        hasInternet() &&
            (cellularAllowed || isUnmetered())

    fun isUnmetered(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    private fun hasInternet(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
}
