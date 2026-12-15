package org.wordpress.android.ui.reader.usecases

import androidx.annotation.VisibleForTesting
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import org.wordpress.android.datasets.ReaderBlogTableWrapper
import org.wordpress.android.datasets.wrappers.ReaderPostTableWrapper
import org.wordpress.android.fluxc.store.AccountStore
import org.wordpress.android.models.ReaderPost
import org.wordpress.android.modules.APPLICATION_SCOPE
import org.wordpress.android.modules.BG_THREAD
import org.wordpress.android.ui.reader.utils.PostSeenStatusApiCallsProvider
import org.wordpress.android.util.NetworkUtilsWrapper
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

/** Marks an opened post as seen, so read state matches iOS and web */
@Singleton
class ReaderMarkPostAsSeenUseCase @Inject constructor(
    private val networkUtilsWrapper: NetworkUtilsWrapper,
    private val apiCallsProvider: PostSeenStatusApiCallsProvider,
    private val accountStore: AccountStore,
    private val readerPostTableWrapper: ReaderPostTableWrapper,
    private val readerBlogTableWrapper: ReaderBlogTableWrapper,
    @Named(APPLICATION_SCOPE) private val appScope: CoroutineScope,
    @Named(BG_THREAD) private val bgDispatcher: CoroutineDispatcher
) {
    private val _postMarkedSeen = MutableSharedFlow<Pair<Long, Long>>(extraBufferCapacity = MARKED_SEEN_BUFFER)

    /** Emits the blogId and postId of each post marked seen locally, so post lists can re-render it dimmed */
    val postMarkedSeen: SharedFlow<Pair<Long, Long>> = _postMarkedSeen

    /** Posts with a request in flight, so a post opened again before its request returns isn't marked twice */
    private val postsInFlight = ConcurrentHashMap.newKeySet<Pair<Long, Long>>()

    /**
     * Runs on the app scope so leaving the post right away doesn't cancel the request. Returns whether a request
     * is underway, which it isn't when the post is already seen or can't be marked right now (e.g. offline).
     */
    fun markPostAsSeenInBackground(post: ReaderPost): Boolean {
        if (!canMarkSeen(post)) return false
        val key = post.blogId to post.postId
        if (postsInFlight.add(key)) {
            appScope.launch(bgDispatcher) {
                try {
                    markPostAsSeen(post)
                } finally {
                    postsInFlight.remove(key)
                }
            }
        }
        return true
    }

    @VisibleForTesting
    internal suspend fun markPostAsSeenIfNecessary(post: ReaderPost) {
        if (canMarkSeen(post)) markPostAsSeen(post)
    }

    private fun canMarkSeen(post: ReaderPost) = networkUtilsWrapper.isNetworkAvailable() &&
        accountStore.hasAccessToken() && post.isSeenSupported && !post.isSeen

    private suspend fun markPostAsSeen(post: ReaderPost) {
        // the caller's copy can be stale, e.g. a post the pager loaded before it was opened and marked elsewhere
        if (readerPostTableWrapper.isPostSeen(post)) return
        if (apiCallsProvider.markPostAsSeen(post)) {
            readerPostTableWrapper.setPostSeenStatusInDb(post, true)
            readerBlogTableWrapper.decrementUnseenCount(post.blogId)
            _postMarkedSeen.tryEmit(post.blogId to post.postId)
        }
    }

    companion object {
        private const val MARKED_SEEN_BUFFER = 8
    }
}
