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
) : ScopedViewModel(bgDispatcher) {
    // null until the followed tags are known
    private val _tags = MutableStateFlow<List<ReaderTag>?>(null)
    val tags: StateFlow<List<ReaderTag>?> = _tags.asStateFlow()

    private var isStarted = false

    /** Returns true the first time it's called, when the caller should fetch the followed tags */
    fun start(): Boolean {
        if (isStarted) return false
        isStarted = true
        launch {
            val cached = readerTagTableWrapper.getFollowedTags().toList()
            // an empty DB may only mean the tags were never fetched, so that waits for the fetch
            if (cached.isNotEmpty()) _tags.update { it ?: cached }
        }
        return true
    }

    fun onTagsChanged(tags: List<ReaderTag>) {
        _tags.value = tags
    }
}
