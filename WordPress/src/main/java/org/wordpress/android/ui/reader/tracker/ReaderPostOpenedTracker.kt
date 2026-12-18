package org.wordpress.android.ui.reader.tracker

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.wordpress.android.analytics.AnalyticsTracker
import org.wordpress.android.datasets.wrappers.ReaderPostTableWrapper
import org.wordpress.android.ui.reader.repository.ReaderPostRepository
import org.wordpress.android.ui.reader.usecases.ReaderGetReadingPreferencesSyncUseCase
import javax.inject.Inject

/**
 * Tracks a post being opened in the Reader and bumps its page view, whether it's opened in the post pager or in the
 * Reader's post pane
 */
class ReaderPostOpenedTracker @Inject constructor(
    private val readerPostRepository: ReaderPostRepository,
    private val readerPostTableWrapper: ReaderPostTableWrapper,
    private val readerTracker: ReaderTracker,
    private val getReadingPreferencesSyncUseCase: ReaderGetReadingPreferencesSyncUseCase,
) {
    // the post lookup runs a rawQuery, so it's kept off the main thread
    suspend fun trackPostOpened(blogId: Long, postId: Long) = withContext(Dispatchers.IO) {
        val post = readerPostTableWrapper.getBlogPost(blogId, postId, true)
        post?.let { readerPostRepository.bumpPageView(it) }
        readerTracker.trackPost(
            AnalyticsTracker.Stat.READER_ARTICLE_OPENED,
            post,
            getReadingPreferencesSyncUseCase.invoke()
        )
    }
}
