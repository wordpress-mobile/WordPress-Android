package org.wordpress.android.ui.rs

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.ui.rs.data.RsSiteRestClient
import org.wordpress.android.util.AppLog
import org.wordpress.android.util.NetworkUtilsWrapper
import uniffi.wp_api.TermEndpointType
import java.util.concurrent.ConcurrentHashMap

/**
 * Looks up the tag names of the posts a list loads, which [RsSiteRestClient] stores, so any post the list
 * shows can be opened offline later. Each id is asked for once per screen; a failed lookup is retried on
 * the next load.
 */
internal class RsTagNamePrefetch(
    private val scope: CoroutineScope,
    private val restClient: RsSiteRestClient,
    private val networkUtilsWrapper: NetworkUtilsWrapper,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val requested = ConcurrentHashMap.newKeySet<Long>()

    @Suppress("TooGenericExceptionCaught")
    fun prefetch(site: SiteModel, tagIds: Collection<Long>) {
        if (!networkUtilsWrapper.isNetworkAvailable()) return
        val ids = tagIds.filter { requested.add(it) }
        if (ids.isEmpty()) return
        scope.launch {
            val names = try {
                withContext(ioDispatcher) { restClient.fetchTermNames(site, ids, TermEndpointType.Tags) }
            } catch (e: CancellationException) {
                requested.removeAll(ids.toSet())
                throw e
            } catch (e: Exception) {
                AppLog.e(AppLog.T.POSTS, "Tag name prefetch failed", e)
                null
            }
            if (names == null) requested.removeAll(ids.toSet())
        }
    }

    fun clear() = requested.clear()
}
