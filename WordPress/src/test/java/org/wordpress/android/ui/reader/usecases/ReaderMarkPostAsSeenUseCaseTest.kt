package org.wordpress.android.ui.reader.usecases

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.junit.MockitoJUnitRunner
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.doSuspendableAnswer
import org.mockito.kotlin.never
import org.mockito.kotlin.times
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
        givenState(isOnline = false)

        useCase.markPostAsSeenIfNecessary(post)

        verify(apiCallsProvider, never()).markPostAsSeen(any())
    }

    @Test
    fun `does not call the API when logged out`() = test {
        givenState(isLoggedIn = false)

        useCase.markPostAsSeenIfNecessary(post)

        verify(apiCallsProvider, never()).markPostAsSeen(any())
    }

    @Test
    fun `does not call the API when the post doesn't support seen status`() = test {
        post.isSeenSupported = false
        givenState()

        useCase.markPostAsSeenIfNecessary(post)

        verify(apiCallsProvider, never()).markPostAsSeen(any())
    }

    @Test
    fun `does not call the API when the post is already seen`() = test {
        givenState(isSeen = true)

        useCase.markPostAsSeenIfNecessary(post)

        verify(apiCallsProvider, never()).markPostAsSeen(any())
    }

    @Test
    fun `does not call the API when the post's copy is stale but the database has it seen`() = test {
        givenState()
        whenever(readerPostTableWrapper.isPostSeen(post)).thenReturn(true)

        useCase.markPostAsSeenIfNecessary(post)

        verify(apiCallsProvider, never()).markPostAsSeen(any())
        verify(readerBlogTableWrapper, never()).decrementUnseenCount(any())
    }

    @Test
    fun `emits the post as seen when the database already has it seen`() = test {
        givenState()
        whenever(readerPostTableWrapper.isPostSeen(post)).thenReturn(true)
        val emitted = mutableListOf<Pair<Long, Long>>()
        val job = launch { useCase.postMarkedSeen.collect { emitted.add(it) } }
        advanceUntilIdle()

        useCase.markPostAsSeenIfNecessary(post)
        advanceUntilIdle()

        assertThat(emitted).containsExactly(post.blogId to post.postId)
        job.cancel()
    }

    @Test
    fun `marks the post seen locally and decrements the unseen count on success`() = test {
        givenState()
        whenever(apiCallsProvider.markPostAsSeen(post)).thenReturn(true)

        useCase.markPostAsSeenIfNecessary(post)

        verify(readerPostTableWrapper).setPostSeenStatusInDb(post, true)
        verify(readerBlogTableWrapper).decrementUnseenCount(post.blogId)
    }

    @Test
    fun `doesn't send a second request for a post whose request is still in flight`() = test {
        givenState()
        val response = CompletableDeferred<Boolean>()
        whenever(apiCallsProvider.markPostAsSeen(post)).doSuspendableAnswer { response.await() }

        assertThat(useCase.markPostAsSeenInBackground(post)).isTrue()
        assertThat(useCase.markPostAsSeenInBackground(post)).isTrue()
        response.complete(true)

        verify(apiCallsProvider, times(1)).markPostAsSeen(post)
        verify(readerBlogTableWrapper, times(1)).decrementUnseenCount(post.blogId)
    }

    @Test
    fun `doesn't start a request in the background when the post is already seen`() {
        givenState(isSeen = true)

        assertThat(useCase.markPostAsSeenInBackground(post)).isFalse()
    }

    @Test
    fun `leaves local state alone when the API call fails`() = test {
        givenState()
        whenever(apiCallsProvider.markPostAsSeen(post)).thenReturn(false)

        useCase.markPostAsSeenIfNecessary(post)

        verify(readerPostTableWrapper, never()).setPostSeenStatusInDb(anyOrNull(), any())
        verify(readerBlogTableWrapper, never()).decrementUnseenCount(any())
    }

    // Stubs only what the use case reads before it bails out, since unused stubs fail strict Mockito
    private fun givenState(isOnline: Boolean = true, isLoggedIn: Boolean = true, isSeen: Boolean = false) {
        post.isSeen = isSeen
        whenever(networkUtilsWrapper.isNetworkAvailable()).thenReturn(isOnline)
        if (isOnline) whenever(accountStore.hasAccessToken()).thenReturn(isLoggedIn)
    }
}
