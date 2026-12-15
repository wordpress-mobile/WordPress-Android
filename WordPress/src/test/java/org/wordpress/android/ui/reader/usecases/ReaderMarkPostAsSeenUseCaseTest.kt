package org.wordpress.android.ui.reader.usecases

import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.junit.MockitoJUnitRunner
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.wordpress.android.BaseUnitTest
import org.wordpress.android.datasets.ReaderBlogTableWrapper
import org.wordpress.android.datasets.wrappers.ReaderPostTableWrapper
import org.wordpress.android.fluxc.store.AccountStore
import org.wordpress.android.models.ReaderPost
import org.wordpress.android.ui.reader.utils.PostSeenStatusApiCallsProvider
import org.wordpress.android.util.NetworkUtilsWrapper

@ExperimentalCoroutinesApi
@RunWith(MockitoJUnitRunner::class)
class ReaderMarkPostAsSeenUseCaseTest : BaseUnitTest() {
    @Mock
    private lateinit var networkUtilsWrapper: NetworkUtilsWrapper

    @Mock
    private lateinit var apiCallsProvider: PostSeenStatusApiCallsProvider

    @Mock
    private lateinit var accountStore: AccountStore

    @Mock
    private lateinit var readerPostTableWrapper: ReaderPostTableWrapper

    @Mock
    private lateinit var readerBlogTableWrapper: ReaderBlogTableWrapper

    private lateinit var useCase: ReaderMarkPostAsSeenUseCase

    private val post = ReaderPost().apply {
        blogId = 1L
        postId = 2L
        isSeenSupported = true
    }

    @Before
    fun setup() {
        useCase = ReaderMarkPostAsSeenUseCase(
            networkUtilsWrapper,
            apiCallsProvider,
            accountStore,
            readerPostTableWrapper,
            readerBlogTableWrapper,
            testScope(),
            testDispatcher()
        )
    }

    @Test
    fun `does not call the API when offline`() = test {
        whenever(networkUtilsWrapper.isNetworkAvailable()).thenReturn(false)

        useCase.markPostAsSeenIfNecessary(post)

        verify(apiCallsProvider, never()).markPostAsSeen(any())
    }

    @Test
    fun `does not call the API when logged out`() = test {
        whenever(networkUtilsWrapper.isNetworkAvailable()).thenReturn(true)
        whenever(accountStore.hasAccessToken()).thenReturn(false)

        useCase.markPostAsSeenIfNecessary(post)

        verify(apiCallsProvider, never()).markPostAsSeen(any())
    }

    @Test
    fun `does not call the API when the post doesn't support seen status`() = test {
        whenever(networkUtilsWrapper.isNetworkAvailable()).thenReturn(true)
        whenever(accountStore.hasAccessToken()).thenReturn(true)
        post.isSeenSupported = false

        useCase.markPostAsSeenIfNecessary(post)

        verify(apiCallsProvider, never()).markPostAsSeen(any())
    }

    @Test
    fun `does not call the API when the post is already seen`() = test {
        givenCanMarkSeen(isSeen = true)

        useCase.markPostAsSeenIfNecessary(post)

        verify(apiCallsProvider, never()).markPostAsSeen(any())
    }

    @Test
    fun `marks the post seen locally and decrements the unseen count on success`() = test {
        givenCanMarkSeen(isSeen = false)
        whenever(apiCallsProvider.markPostAsSeen(post)).thenReturn(true)

        useCase.markPostAsSeenIfNecessary(post)

        verify(readerPostTableWrapper).setPostSeenStatusInDb(post, true)
        verify(readerBlogTableWrapper).decrementUnseenCount(post.blogId)
    }

    @Test
    fun `leaves local state alone when the API call fails`() = test {
        givenCanMarkSeen(isSeen = false)
        whenever(apiCallsProvider.markPostAsSeen(post)).thenReturn(false)

        useCase.markPostAsSeenIfNecessary(post)

        verify(readerPostTableWrapper, never()).setPostSeenStatusInDb(anyOrNull(), any())
        verify(readerBlogTableWrapper, never()).decrementUnseenCount(any())
    }

    private fun givenCanMarkSeen(isSeen: Boolean) {
        whenever(networkUtilsWrapper.isNetworkAvailable()).thenReturn(true)
        whenever(accountStore.hasAccessToken()).thenReturn(true)
        whenever(readerPostTableWrapper.isPostSeen(post)).thenReturn(isSeen)
    }
}
