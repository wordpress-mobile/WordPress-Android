package org.wordpress.android.ui.reader.usecases

import androidx.annotation.VisibleForTesting
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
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

/** Marks an opened post as seen, so read state matches iOS and web */
class ReaderMarkPostAsSeenUseCase @Inject constructor(
    private val networkUtilsWrapper: NetworkUtilsWrapper,
    private val apiCallsProvider: PostSeenStatusApiCallsProvider,
    private val accountStore: AccountStore,
    private val readerPostTableWrapper: ReaderPostTableWrapper,
    private val readerBlogTableWrapper: ReaderBlogTableWrapper,
    @Named(APPLICATION_SCOPE) private val appScope: CoroutineScope,
    @Named(BG_THREAD) private val bgDispatcher: CoroutineDispatcher
) {
    /** Runs on the app scope so leaving the post right away doesn't cancel the request */
    fun markPostAsSeenInBackground(post: ReaderPost) {
        appScope.launch(bgDispatcher) { markPostAsSeenIfNecessary(post) }
    }

    @VisibleForTesting
    internal suspend fun markPostAsSeenIfNecessary(post: ReaderPost) {
        val canMarkSeen = networkUtilsWrapper.isNetworkAvailable() && accountStore.hasAccessToken() &&
            post.isSeenSupported && !post.isSeen
        if (!canMarkSeen) return
        if (apiCallsProvider.markPostAsSeen(post)) {
            readerPostTableWrapper.setPostSeenStatusInDb(post, true)
            readerBlogTableWrapper.decrementUnseenCount(post.blogId)
        }
    }
}
