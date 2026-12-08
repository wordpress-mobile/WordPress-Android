package org.wordpress.android.ui.rs.contentlist

import kotlinx.coroutines.CancellationException
import org.wordpress.android.ui.rs.RsCachedCopy
import org.wordpress.android.util.AppLog
import rs.wordpress.cache.kotlin.ObservableMetadataCollection
import uniffi.wp_api.AnyPostWithEditContext
import uniffi.wp_mobile.PostItemState

fun PostItemState.cachedPost(): AnyPostWithEditContext? = when (this) {
    is PostItemState.Fresh -> data.data
    is PostItemState.Stale -> data.data
    is PostItemState.FetchingWithData -> data.data
    is PostItemState.FailedWithData -> data.data
    is PostItemState.Missing,
    is PostItemState.Fetching,
    is PostItemState.Failed -> null
}

fun cachedCopyOf(remoteId: Long, collections: List<ObservableMetadataCollection>): RsCachedCopy = {
    @Suppress("TooGenericExceptionCaught")
    try {
        collections.firstNotNullOfOrNull { collection ->
            collection.loadItems().firstOrNull { it.id == remoteId }?.state?.cachedPost()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppLog.w(AppLog.T.POSTS, "Reading the cached copy of $remoteId failed: ${e.message}")
        null
    }
}
