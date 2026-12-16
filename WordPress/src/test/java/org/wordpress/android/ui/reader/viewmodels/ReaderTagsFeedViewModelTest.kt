package org.wordpress.android.ui.reader.viewmodels

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Test
import org.mockito.Mock
import org.mockito.kotlin.whenever
import org.wordpress.android.BaseUnitTest
import org.wordpress.android.datasets.wrappers.ReaderTagTableWrapper
import org.wordpress.android.models.ReaderTag
import org.wordpress.android.models.ReaderTagList
import org.wordpress.android.models.ReaderTagType
import org.wordpress.android.ui.reader.repository.ReaderTagsAndSitesUpdater
import org.wordpress.android.ui.reader.viewmodels.tagsfeed.ReaderTagsFeedViewModel

@ExperimentalCoroutinesApi
class ReaderTagsFeedViewModelTest : BaseUnitTest() {
    @Mock
    lateinit var readerTagTableWrapper: ReaderTagTableWrapper

    @Mock
    lateinit var tagsAndSitesUpdater: ReaderTagsAndSitesUpdater

    private lateinit var viewModel: ReaderTagsFeedViewModel

    @Before
    fun setUp() {
        viewModel = ReaderTagsFeedViewModel(testDispatcher(), readerTagTableWrapper, tagsAndSitesUpdater)
    }

    @Test
    fun `start shows the cached tags`() = test {
        whenever(readerTagTableWrapper.getFollowedTags()).thenReturn(tagList(TAG_A))

        viewModel.start()
        advanceUntilIdle()

        assertThat(viewModel.tags.value).containsExactly(TAG_A)
    }

    @Test
    fun `no cached tags after a fetch means no followed tags`() = test {
        whenever(readerTagTableWrapper.getFollowedTags()).thenReturn(ReaderTagList())
        whenever(readerTagTableWrapper.hasFetchedTags()).thenReturn(true)

        viewModel.start()
        advanceUntilIdle()

        assertThat(viewModel.tags.value).isEmpty()
    }

    @Test
    fun `no cached tags before a fetch leaves the tags unknown until they arrive`() = test {
        whenever(readerTagTableWrapper.getFollowedTags()).thenReturn(ReaderTagList())
        whenever(tagsAndSitesUpdater.updateTags()).thenReturn(true)

        viewModel.start()
        advanceUntilIdle()

        assertThat(viewModel.tags.value).isNull()
        assertThat(viewModel.isLoadFailed.value).isFalse
    }

    @Test
    fun `a failed fetch with no cached tags offers a retry`() = test {
        whenever(readerTagTableWrapper.getFollowedTags()).thenReturn(ReaderTagList())
        whenever(tagsAndSitesUpdater.updateTags()).thenReturn(false)

        viewModel.start()
        advanceUntilIdle()

        assertThat(viewModel.isLoadFailed.value).isTrue
    }

    @Test
    fun `a successful retry clears the failure`() = test {
        whenever(readerTagTableWrapper.getFollowedTags()).thenReturn(ReaderTagList())
        whenever(tagsAndSitesUpdater.updateTags()).thenReturn(false, true)
        viewModel.start()
        advanceUntilIdle()

        viewModel.onRetryClicked()
        advanceUntilIdle()

        assertThat(viewModel.isLoadFailed.value).isFalse
    }

    @Test
    fun `fetched tags replace the cached ones`() = test {
        whenever(readerTagTableWrapper.getFollowedTags()).thenReturn(tagList(TAG_A))
        viewModel.start()
        advanceUntilIdle()

        viewModel.onTagsChanged(listOf(TAG_B))

        assertThat(viewModel.tags.value).containsExactly(TAG_B)
    }

    @Test
    fun `cached tags don't overwrite tags that already arrived`() = test {
        whenever(readerTagTableWrapper.getFollowedTags()).thenReturn(tagList(TAG_A))

        viewModel.onTagsChanged(emptyList())
        viewModel.start()
        advanceUntilIdle()

        assertThat(viewModel.tags.value).isEmpty()
    }

    private fun tagList(vararg tags: ReaderTag) = ReaderTagList().apply { addAll(tags) }

    companion object {
        private val TAG_A = ReaderTag("a", "a", "a", "", ReaderTagType.FOLLOWED)
        private val TAG_B = ReaderTag("b", "b", "b", "", ReaderTagType.FOLLOWED)
    }
}
