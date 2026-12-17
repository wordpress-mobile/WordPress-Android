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
 * shows can be opened offline later. The client's cache answers ids it already has without a request, and
 * clearing that cache on refresh is what picks up renamed tags.
 */
internal class RsTagNamePrefetch(
    private val scope: CoroutineScope,
    private val restClient: RsSiteRestClient,
    private val networkUtilsWrapper: NetworkUtilsWrapper,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    /** Ids being looked up, so a list that updates mid-request doesn't ask for them again. */
    private val inFlight = ConcurrentHashMap.newKeySet<Long>()

    @Suppress("TooGenericExceptionCaught")
    fun prefetch(site: SiteModel, tagIds: Collection<Long>) {
        if (!networkUtilsWrapper.isNetworkAvailable()) return
        val ids = tagIds.filter { inFlight.add(it) }
        if (ids.isEmpty()) return
        scope.launch {
            try {
                withContext(ioDispatcher) { restClient.fetchTermNames(site, ids, TermEndpointType.Tags) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.e(AppLog.T.POSTS, "Tag name prefetch failed", e)
            } finally {
                inFlight.removeAll(ids)
            }
        }
    }
}
