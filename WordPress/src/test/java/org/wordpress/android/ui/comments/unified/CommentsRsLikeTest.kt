package org.wordpress.android.ui.comments.unified

import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Test
import org.mockito.invocation.InvocationOnMock
import org.mockito.kotlin.any
import org.mockito.kotlin.doSuspendableAnswer
import org.mockito.kotlin.mock
import org.mockito.kotlin.stub
import org.mockito.kotlin.whenever
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.ui.comments.unified.CommentsRsDataSource.RsLikeResult
import rs.wordpress.api.kotlin.WpComApiClient
import rs.wordpress.api.kotlin.WpRequestResult
import uniffi.wp_api.ReaderCommentLikeResponse
import uniffi.wp_api.ReaderCommentLikeState
import uniffi.wp_api.ReaderLikesRequestExecutor
import uniffi.wp_api.ReaderLikesRequestGetCommentLikeStateResponse
import uniffi.wp_api.ReaderLikesRequestLikeCommentResponse
import uniffi.wp_api.ReaderLikesRequestUnlikeCommentResponse
import uniffi.wp_api.RequestMethod
import uniffi.wp_api.UniffiWpComApiClient
import uniffi.wp_api.WpErrorCode

/**
 * Tests for [CommentsRsDataSource.setCommentLiked] and [CommentsRsDataSource.fetchLikeState] —
 * the WordPress.com `reader_likes` routes that replaced the FluxC like call (CMM-2939).
 *
 * The [wpComApiClient] stub runs each request's builder lambda against a mocked
 * [UniffiWpComApiClient], recording which action was asked for and with what ids, so the tests pin
 * the request actually made rather than only the value it returned.
 */
class CommentsRsLikeTest {
    private data class RecordedRequest(val action: String, val siteId: ULong, val commentId: Long)

    /**
     * `WpComSiteId` is an inline `ULong`, so it reaches the JVM signature — and Mockito — as a
     * boxed `Long`; asking for a `ULong` argument throws a [ClassCastException].
     */
    private fun InvocationOnMock.recordedRequest(action: String) =
        RecordedRequest(action, getArgument<Long>(0).toULong(), getArgument(1))

    private val wpComApiClient: WpComApiClient = mock()
    private val uniffiClient: UniffiWpComApiClient = mock()
    private val likesExecutor: ReaderLikesRequestExecutor = mock()
    private lateinit var dataSource: CommentsRsDataSource

    private val recordedRequests = mutableListOf<RecordedRequest>()
    private val cannedResults = ArrayDeque<WpRequestResult<Any>>()

    private val site = SiteModel().apply {
        id = 1
        siteId = 1234L
    }

    @Before
    fun setUp() {
        dataSource = CommentsRsDataSource(mock(), wpComApiClient)
        whenever(uniffiClient.readerLikes()).thenReturn(likesExecutor)
        likesExecutor.stub {
            on { likeComment(any(), any()) } doSuspendableAnswer { invocation ->
                recordedRequests += invocation.recordedRequest("like")
                // The payload each test sees comes from the request-level stub below.
                ReaderLikesRequestLikeCommentResponse(likeResponse(success = true, iLike = true), mock())
            }
            on { unlikeComment(any(), any()) } doSuspendableAnswer { invocation ->
                recordedRequests += invocation.recordedRequest("unlike")
                ReaderLikesRequestUnlikeCommentResponse(likeResponse(success = true, iLike = false), mock())
            }
            on { getCommentLikeState(any(), any()) } doSuspendableAnswer { invocation ->
                recordedRequests += invocation.recordedRequest("state")
                ReaderLikesRequestGetCommentLikeStateResponse(likeState(iLike = false), mock())
            }
        }
        wpComApiClient.stub {
            on { request<Any>(any()) } doSuspendableAnswer { invocation ->
                // Run the builder lambda so the executor stub above records what was requested.
                val executor = invocation.getArgument<suspend (UniffiWpComApiClient) -> Any>(0)
                @Suppress("UnusedPrivateProperty")
                val ignored = executor(uniffiClient)
                cannedResults.removeFirst()
            }
        }
    }

    @Test
    fun `liking calls likeComment with the WP com site id`() = runTest {
        stubRequests(success(likeResponse(success = true, iLike = true)))

        val result = dataSource.setCommentLiked(site, commentId = 42L, liked = true)

        assertThat(result).isEqualTo(RsLikeResult.Success(isLiked = true))
        assertThat(recordedRequests).containsExactly(RecordedRequest("like", 1234uL, 42L))
    }

    @Test
    fun `unliking calls unlikeComment`() = runTest {
        stubRequests(success(likeResponse(success = true, iLike = false)))

        val result = dataSource.setCommentLiked(site, commentId = 42L, liked = false)

        assertThat(result).isEqualTo(RsLikeResult.Success(isLiked = false))
        assertThat(recordedRequests).containsExactly(RecordedRequest("unlike", 1234uL, 42L))
    }

    @Test
    fun `unliking a comment that was not liked succeeds despite the server reporting failure`() = runTest {
        // WordPress.com answers 200 with success=false here, but the comment still ends up in the
        // state the tap asked for, so reverting the control would be wrong.
        stubRequests(success(likeResponse(success = false, iLike = false)))

        val result = dataSource.setCommentLiked(site, commentId = 42L, liked = false)

        assertThat(result).isEqualTo(RsLikeResult.Success(isLiked = false))
    }

    @Test
    fun `a like the server refuses is an error`() = runTest {
        stubRequests(success(likeResponse(success = false, iLike = false)))

        val result = dataSource.setCommentLiked(site, commentId = 42L, liked = true)

        assertThat(result).isEqualTo(RsLikeResult.Error(null))
    }

    @Test
    fun `a WP error carries the server message`() = runTest {
        stubRequests(wpError())

        val result = dataSource.setCommentLiked(site, commentId = 42L, liked = true)

        assertThat(result).isEqualTo(RsLikeResult.Error("server said no"))
    }

    @Test
    fun `fetchLikeState returns the state the server reports`() = runTest {
        stubRequests(success(likeState(iLike = true)))

        assertThat(dataSource.fetchLikeState(site, commentId = 42L)).isTrue
        assertThat(recordedRequests).containsExactly(RecordedRequest("state", 1234uL, 42L))
    }

    @Test
    fun `fetchLikeState returns null when the request fails`() = runTest {
        stubRequests(wpError())

        assertThat(dataSource.fetchLikeState(site, commentId = 42L)).isNull()
    }

    private fun likeResponse(success: Boolean, iLike: Boolean) =
        ReaderCommentLikeResponse(success = success, iLike = iLike, likeCount = 1u)

    private fun likeState(iLike: Boolean) = ReaderCommentLikeState(iLike = iLike, likeCount = 1uL)

    private fun success(response: Any) = WpRequestResult.Success(response = response)

    private fun wpError() = WpRequestResult.WpError<Any>(
        errorCode = WpErrorCode.Forbidden(),
        errorMessage = "server said no",
        statusCode = 403u,
        response = "",
        requestUrl = "https://example.com",
        requestMethod = RequestMethod.POST
    )

    @Suppress("UNCHECKED_CAST")
    private fun stubRequests(vararg responses: WpRequestResult<*>) {
        recordedRequests.clear()
        cannedResults.clear()
        responses.forEach { cannedResults.add(it as WpRequestResult<Any>) }
    }
}
