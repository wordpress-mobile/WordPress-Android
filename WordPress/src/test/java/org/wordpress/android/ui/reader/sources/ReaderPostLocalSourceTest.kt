package org.wordpress.android.ui.reader.sources

import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Test
import org.mockito.Mock
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.only
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.wordpress.android.BaseUnitTest
import org.wordpress.android.datasets.wrappers.ReaderPostTableWrapper
import org.wordpress.android.datasets.wrappers.ReaderTagTableWrapper
import org.wordpress.android.models.ReaderPostList
import org.wordpress.android.models.ReaderTag
import org.wordpress.android.models.ReaderTagType
import org.wordpress.android.ui.prefs.AppPrefsWrapper
import org.wordpress.android.ui.reader.actions.ReaderActions.UpdateResult
import org.wordpress.android.ui.reader.repository.UpdateAction

@OptIn(ExperimentalCoroutinesApi::class)
class ReaderPostLocalSourceTest : BaseUnitTest() {
    @Mock
    lateinit var readerPostTableWrapper: ReaderPostTableWrapper

    @Mock
    lateinit var appPrefsWrapper: AppPrefsWrapper

    @Mock
    lateinit var readerTagTableWrapper: ReaderTagTableWrapper

    private val replaceGate = ReaderPostReplaceGate()

    private lateinit var localSource: ReaderPostLocalSource

    @Before
    fun setUp() {
        localSource = ReaderPostLocalSource(readerPostTableWrapper, readerTagTableWrapper, appPrefsWrapper, replaceGate)
    }

    @Test
    fun `given no changes and no tag provided, when saveUpdatedPosts, then do nothing`() {
        // Given
        val serverPosts = ReaderPostList()
        val requestedTag = null
        whenever(readerPostTableWrapper.comparePosts(eq(serverPosts), anyOrNull())).thenReturn(UpdateResult.UNCHANGED)

        // it doesn't matter which update action was used, so let's test all of them
        UpdateAction.values().forEach { updateAction ->
            clearInvocations(readerPostTableWrapper)

            // When
            val result = localSource.saveUpdatedPosts(serverPosts, updateAction, requestedTag)

            // Then
            // only comparePosts should be
            verify(readerPostTableWrapper, only()).comparePosts(eq(serverPosts), anyOrNull())

            assertThat(result).isEqualTo(UpdateResult.UNCHANGED)
        }
    }

    @Test
    fun `given no changes and tag provided, when saveUpdatedPosts, then do nothing`() {
        // Given
        val serverPosts = ReaderPostList()
        val requestedTag = ReaderTag("tag", "tag", "tag", "endpoint", ReaderTagType.FOLLOWED)

        whenever(readerPostTableWrapper.comparePosts(eq(serverPosts), anyOrNull())).thenReturn(UpdateResult.UNCHANGED)

        // only Latest's refresh replaces its posts when nothing changed, so no action should do anything here
        UpdateAction.values().forEach { updateAction ->
            clearInvocations(readerPostTableWrapper)

            // When
            val result = localSource.saveUpdatedPosts(serverPosts, updateAction, requestedTag)

            // Then
            // only comparePosts should be
            verify(readerPostTableWrapper, only()).comparePosts(eq(serverPosts), anyOrNull())

            assertThat(result).isEqualTo(UpdateResult.UNCHANGED)
        }
    }

    @Test
    fun `given no changes, Latest and REFRESH, when saveUpdatedPosts, then replace Latest's posts`() {
        // Given
        val serverPosts = ReaderPostList()
        val requestedTag = ReaderTag(
            ReaderTag.TAG_SLUG_LATEST, "Latest", "Latest", "endpoint", ReaderTagType.DEFAULT
        )
        whenever(readerPostTableWrapper.comparePosts(eq(serverPosts), anyOrNull())).thenReturn(UpdateResult.UNCHANGED)

        // When
        val result = localSource.saveUpdatedPosts(serverPosts, UpdateAction.REQUEST_REFRESH, requestedTag)

        // Then
        verify(readerPostTableWrapper).replacePostsWithTag(requestedTag, serverPosts)

        assertThat(result).isEqualTo(UpdateResult.REPLACED)
    }

    @Test
    fun `given new posts and no tag provided, when saveUpdatedPosts, then save posts`() {
        // Given
        val serverPosts = ReaderPostList()
        val requestedTag = null
        whenever(readerPostTableWrapper.comparePosts(eq(serverPosts), anyOrNull())).thenReturn(UpdateResult.HAS_NEW)

        // it doesn't matter which update action was used, so let's test all of them
        UpdateAction.values().forEach { updateAction ->
            clearInvocations(readerPostTableWrapper)

            // When
            val result = localSource.saveUpdatedPosts(serverPosts, updateAction, requestedTag)

            // Then
            verify(readerPostTableWrapper).addOrUpdatePosts(requestedTag, serverPosts)

            assertThat(result).isEqualTo(UpdateResult.HAS_NEW)
        }
    }

    @Test
    fun `given posts changed, tag provided and REFRESH, when saveUpdatedPosts, then delete posts and save`() {
        // Given
        val serverPosts = ReaderPostList()
        val requestedTag = ReaderTag("tag", "tag", "tag", "endpoint", ReaderTagType.FOLLOWED)

        listOf(UpdateResult.CHANGED, UpdateResult.HAS_NEW).forEach { updateResult ->
            whenever(readerPostTableWrapper.comparePosts(eq(serverPosts), anyOrNull())).thenReturn(updateResult)
            clearInvocations(readerPostTableWrapper)

            // When
            val result = localSource.saveUpdatedPosts(
                serverPosts,
                UpdateAction.REQUEST_REFRESH,
                requestedTag,
            )

            // Then
            verify(readerPostTableWrapper).replacePostsWithTag(requestedTag, serverPosts)

            assertThat(result).isEqualTo(UpdateResult.REPLACED)
        }
    }

    @Test
    fun `given posts changed, tag provided and OLDER, when saveUpdatedPosts, then save`() {
        // Given
        val serverPosts = ReaderPostList()
        val requestedTag = ReaderTag("tag", "tag", "tag", "endpoint", ReaderTagType.FOLLOWED)

        listOf(UpdateResult.CHANGED, UpdateResult.HAS_NEW).forEach { updateResult ->
            whenever(readerPostTableWrapper.comparePosts(eq(serverPosts), anyOrNull())).thenReturn(updateResult)
            clearInvocations(readerPostTableWrapper)


            // When
            val result = localSource.saveUpdatedPosts(
                serverPosts,
                UpdateAction.REQUEST_OLDER,
                requestedTag,
            )

            // Then
            verify(readerPostTableWrapper).addOrUpdatePosts(requestedTag, serverPosts)

            assertThat(result).isEqualTo(updateResult)
        }
    }

    @Test
    fun `given posts changed, tag provided and NEWER with overlap, when saveUpdatedPosts, then save`() {
        // Given
        val serverPosts = ReaderPostList().apply {
            repeat(4) { add(mock()) }
        }
        val requestedTag = ReaderTag("tag", "tag", "tag", "endpoint", ReaderTagType.FOLLOWED)

        whenever(readerPostTableWrapper.getNumPostsWithTag(requestedTag)).thenReturn(4)
        whenever(readerPostTableWrapper.hasOverlap(serverPosts, requestedTag)).thenReturn(true)

        listOf(UpdateResult.CHANGED, UpdateResult.HAS_NEW).forEach { updateResult ->
            whenever(readerPostTableWrapper.comparePosts(eq(serverPosts), anyOrNull())).thenReturn(updateResult)
            clearInvocations(readerPostTableWrapper)

            // When
            val result = localSource.saveUpdatedPosts(
                serverPosts,
                UpdateAction.REQUEST_NEWER,
                requestedTag,
            )

            // Then
            verify(readerPostTableWrapper, never()).replacePostsWithTag(any(), any())
            verify(readerPostTableWrapper).addOrUpdatePosts(requestedTag, serverPosts)

            assertThat(result).isEqualTo(updateResult)
        }
    }

    @Test
    fun `given posts changed, tag provided and NEWER with no overlap, when saveUpdatedPosts, then replace posts`() {
        // Given
        val serverPosts = ReaderPostList().apply {
            repeat(4) { add(mock()) }
        }
        val requestedTag = ReaderTag("tag", "tag", "tag", "endpoint", ReaderTagType.FOLLOWED)

        whenever(readerPostTableWrapper.getNumPostsWithTag(requestedTag)).thenReturn(4)
        whenever(readerPostTableWrapper.hasOverlap(serverPosts, requestedTag)).thenReturn(false)

        listOf(UpdateResult.CHANGED, UpdateResult.HAS_NEW).forEach { updateResult ->
            whenever(readerPostTableWrapper.comparePosts(eq(serverPosts), anyOrNull())).thenReturn(updateResult)
            clearInvocations(readerPostTableWrapper)

            // When
            val result = localSource.saveUpdatedPosts(
                serverPosts,
                UpdateAction.REQUEST_NEWER,
                requestedTag,
            )

            // Then
            verify(readerPostTableWrapper).replacePostsWithTag(requestedTag, serverPosts)

            assertThat(result).isEqualTo(UpdateResult.REPLACED)
        }
    }

    @Test
    fun `given NEWER with no overlap and the tag's posts held, when saveUpdatedPosts, then defer`() {
        // Given
        val serverPosts = ReaderPostList().apply {
            repeat(4) { add(mock()) }
        }
        val requestedTag = ReaderTag("tag", "tag", "tag", "endpoint", ReaderTagType.FOLLOWED)
        whenever(readerPostTableWrapper.getNumPostsWithTag(requestedTag)).thenReturn(4)
        whenever(readerPostTableWrapper.hasOverlap(serverPosts, requestedTag)).thenReturn(false)
        whenever(readerPostTableWrapper.comparePosts(eq(serverPosts), anyOrNull())).thenReturn(UpdateResult.HAS_NEW)
        replaceGate.hold(this, requestedTag)

        // When
        val result = localSource.saveUpdatedPosts(serverPosts, UpdateAction.REQUEST_NEWER, requestedTag)

        // Then
        verify(readerPostTableWrapper, never()).replacePostsWithTag(any(), any())
        verify(readerPostTableWrapper, never()).addOrUpdatePosts(any(), any())
        verify(readerTagTableWrapper, never()).setTagLastUpdated(any())
        assertThat(result).isEqualTo(UpdateResult.DEFERRED)
    }

    @Test
    fun `given posts changed, tag provided and update bookmark, when saveUpdatedPosts, then update bookmark`() {
        // Given
        val serverPosts = ReaderPostList()
        val requestedTag = ReaderTag("tag", "tag", "tag", "endpoint", ReaderTagType.FOLLOWED)

        listOf(UpdateResult.CHANGED, UpdateResult.HAS_NEW).forEach { updateResult ->
            whenever(readerPostTableWrapper.comparePosts(eq(serverPosts), anyOrNull())).thenReturn(updateResult)
            whenever(appPrefsWrapper.shouldUpdateBookmarkPostsPseudoIds(requestedTag)).thenReturn(true)

            // it doesn't matter which update action was used, so let's test all of them
            UpdateAction.values().forEach { updateAction ->
                clearInvocations(readerPostTableWrapper, appPrefsWrapper)

                // When
                val result = localSource.saveUpdatedPosts(
                    serverPosts,
                    updateAction,
                    requestedTag,
                )

                // Then
                verify(readerPostTableWrapper).updateBookmarkedPostPseudoId(serverPosts)
                verify(appPrefsWrapper).setBookmarkPostsPseudoIdsUpdated()

                // a refresh replaces the tag's posts
                val expected = if (updateAction == UpdateAction.REQUEST_REFRESH) UpdateResult.REPLACED else updateResult
                assertThat(result).isEqualTo(expected)
            }
        }
    }
}
