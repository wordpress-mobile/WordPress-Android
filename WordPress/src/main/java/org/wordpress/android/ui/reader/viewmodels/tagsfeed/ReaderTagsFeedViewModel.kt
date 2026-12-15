package org.wordpress.android.ui.reader.viewmodels.tagsfeed

import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.wordpress.android.datasets.wrappers.ReaderTagTableWrapper
import org.wordpress.android.models.ReaderTag
import org.wordpress.android.modules.BG_THREAD
import org.wordpress.android.ui.reader.repository.ReaderTagsAndSitesUpdater
import org.wordpress.android.viewmodel.ScopedViewModel
import javax.inject.Inject
import javax.inject.Named

/**
 * The followed tags the Tags feed offers as chips. It starts with the ones in the DB, since the followed tags
 * otherwise arrive only after they're fetched, which never happens offline
 */
@HiltViewModel
class ReaderTagsFeedViewModel @Inject constructor(
    @Named(BG_THREAD) bgDispatcher: CoroutineDispatcher,
    private val readerTagTableWrapper: ReaderTagTableWrapper,
    private val tagsAndSitesUpdater: ReaderTagsAndSitesUpdater,
) : ScopedViewModel(bgDispatcher) {
    // null until the followed tags are known
    private val _tags = MutableStateFlow<List<ReaderTag>?>(null)
    val tags: StateFlow<List<ReaderTag>?> = _tags.asStateFlow()

    // the tags aren't known and fetching them failed, so the feed offers to try again
    private val _isLoadFailed = MutableStateFlow(false)
    val isLoadFailed: StateFlow<Boolean> = _isLoadFailed.asStateFlow()

    private var isStarted = false

    fun start() {
        if (isStarted) return
        isStarted = true
        launch {
            val cached = readerTagTableWrapper.getFollowedTags().toList()
            // an empty DB only means no followed tags once they've been fetched, so otherwise that waits for the fetch
            if (cached.isNotEmpty() || readerTagTableWrapper.hasFetchedTags()) {
                _tags.update { it ?: cached }
            } else {
                awaitFetch()
            }
        }
    }

    fun onRetryClicked() {
        _isLoadFailed.value = false
        launch { awaitFetch() }
    }

    /*
     * joins the fetch the Reader started, or starts one, since a failed fetch sends no event that the tags would
     * arrive with. A successful one sends them through [onTagsChanged].
     */
    private suspend fun awaitFetch() {
        if (!tagsAndSitesUpdater.updateTags() && _tags.value == null) _isLoadFailed.value = true
    }

    fun onTagsChanged(tags: List<ReaderTag>) {
        _tags.value = tags
    }
}
