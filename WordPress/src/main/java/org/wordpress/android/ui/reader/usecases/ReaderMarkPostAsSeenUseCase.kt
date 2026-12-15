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
    private val _postMarkedSeen = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Emits once a post is marked seen locally, so post lists can re-render it dimmed */
    val postMarkedSeen: SharedFlow<Unit> = _postMarkedSeen

    /**
     * Runs on the app scope so leaving the post right away doesn't cancel the request. Returns whether a request
     * was started, which it isn't when the post is already seen or can't be marked right now (e.g. offline).
     */
    fun markPostAsSeenInBackground(post: ReaderPost): Boolean {
        if (!canMarkSeen(post)) return false
        appScope.launch(bgDispatcher) { markPostAsSeen(post) }
        return true
    }

    @VisibleForTesting
    internal suspend fun markPostAsSeenIfNecessary(post: ReaderPost) {
        if (canMarkSeen(post)) markPostAsSeen(post)
    }

    private fun canMarkSeen(post: ReaderPost) = networkUtilsWrapper.isNetworkAvailable() &&
        accountStore.hasAccessToken() && post.isSeenSupported && !post.isSeen

    private suspend fun markPostAsSeen(post: ReaderPost) {
        if (apiCallsProvider.markPostAsSeen(post)) {
            readerPostTableWrapper.setPostSeenStatusInDb(post, true)
            readerBlogTableWrapper.decrementUnseenCount(post.blogId)
            _postMarkedSeen.tryEmit(Unit)
        }
    }
}
