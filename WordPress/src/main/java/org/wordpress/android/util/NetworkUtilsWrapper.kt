package org.wordpress.android.util

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import dagger.Reusable
import org.wordpress.android.WordPress
import javax.inject.Inject

@Reusable
class NetworkUtilsWrapper @Inject constructor() {
    /**
     * Returns true if a network connection is available.
     */
    fun isNetworkAvailable() = NetworkUtils.isNetworkAvailable(WordPress.getContext())

    /**
     * Describes the active network for analytics, from a single capabilities lookup.
     */
    fun getActiveNetworkDetails(): ActiveNetworkDetails {
        val connectivityManager =
            WordPress.getContext().getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val capabilities = connectivityManager?.let { it.getNetworkCapabilities(it.activeNetwork) }
            ?: return ActiveNetworkDetails(type = "none", isMetered = false)
        val type = when {
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
            else -> "other"
        }
        val isMetered = !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        return ActiveNetworkDetails(type, isMetered)
    }

    /** [type] is wifi, cellular, ethernet, other or none */
    data class ActiveNetworkDetails(val type: String, val isMetered: Boolean)
}
