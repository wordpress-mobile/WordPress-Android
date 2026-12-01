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
     * Returns the transport of the active network for analytics: wifi, cellular, ethernet, other or none.
     */
    fun getNetworkType(): String {
        val capabilities = connectivityManager()?.let { it.getNetworkCapabilities(it.activeNetwork) }
        return when {
            capabilities == null -> "none"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
            else -> "other"
        }
    }

    /**
     * Returns true if the active network is metered (e.g. cellular or a metered hotspot).
     */
    fun isActiveNetworkMetered() = connectivityManager()?.isActiveNetworkMetered ?: false

    private fun connectivityManager() =
        WordPress.getContext().getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
}
