package org.wordpress.android.ui.rs

import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argThat
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.doSuspendableAnswer
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.wordpress.android.fluxc.model.PostModel
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.fluxc.network.rest.wpapi.rs.WpApiClientProvider
import org.wordpress.android.fluxc.persistence.PostSqlUtils
import org.wordpress.android.fluxc.store.PostStore
import org.wordpress.android.ui.rs.data.WpServiceProvider
import org.wordpress.android.util.DateTimeUtils
import org.wordpress.android.util.NetworkUtilsWrapper
import rs.wordpress.api.kotlin.WpApiClient
import rs.wordpress.api.kotlin.WpRequestResult
import uniffi.wp_api.AnyPostWithEditContext
import uniffi.wp_api.PostsRequestRetrieveWithEditContextResponse
import uniffi.wp_api.RequestExecutionErrorReason
import uniffi.wp_api.RequestMethod
import uniffi.wp_api.WpErrorCode
import uniffi.wp_api.WpNetworkHeaderMap
import uniffi.wp_mobile.PostService
import uniffi.wp_mobile.WpService

class RsFluxCBridgeTest {
    private val wpApiClientProvider: WpApiClientProvider = mock()
    private val postStore: PostStore = mock()
    private val postSqlUtils: PostSqlUtils = mock()
    private val mapper: RsToFluxCMapper = mock()
    private val networkUtilsWrapper: NetworkUtilsWrapper = mock {
        on { isNetworkAvailable() } doReturn true
    }
    private val postService: PostService = mock()
    private val wpService: WpService = mock { on { posts() } doReturn postService }
    private val serviceProvider: WpServiceProvider = mock { on { getService(any()) } doReturn wpService }
    private val bridge = RsFluxCBridge(
        wpApiClientProvider, postStore, postSqlUtils, mapper, networkUtilsWrapper, serviceProvider
    )

    private val site = SiteModel().apply { id = 1 }

    // region fast path

    @Test
    fun `fast path returns the cached post when lastModified is null`() = runTest {
        val cached = cachedItem(isPage = false)
        whenever(postStore.getPostByRemotePostId(REMOTE_ID, site)).thenReturn(cached)

        val result = bridge.fetchAndBridgePost(REMOTE_ID, site)

        assertThat(result).isSameAs(cached)
        verify(wpApiClientProvider, never()).getWpApiClient(eq(site), anyOrNull())
    }

    @Test
    fun `fast path returns the cached item when lastModified matches`() = runTest {
        val cached = cachedItem(isPage = true)
        whenever(postStore.getPostByRemotePostId(REMOTE_ID, site)).thenReturn(cached)

        val result = bridge.fetchAndBridgePage(REMOTE_ID, site, lastModified = STAMP)

        assertThat(result).isSameAs(cached)
        verify(wpApiClientProvider, never()).getWpApiClient(eq(site), anyOrNull())
    }

    @Test
    fun `fast path is skipped when the cached row is a post and a page was asked for`() = runTest {
        val cached = cachedItem(isPage = false)
        whenever(postStore.getPostByRemotePostId(REMOTE_ID, site)).thenReturn(cached)
        whenever(wpApiClientProvider.getWpApiClient(any(), anyOrNull()))
            .thenThrow(IllegalStateException("network not stubbed"))

        val _ = runCatching { bridge.fetchAndBridgePage(REMOTE_ID, site) }

        verify(wpApiClientProvider).getWpApiClient(eq(site), anyOrNull())
    }

    /**
     * The mirror of the case above, and the one behaviour this merge changes: the posts bridge
     * used to accept a cached row whatever its kind, so a row stored as a page would have opened
     * in the post editor. Remote ids do not collide across types, so it should never fire.
     */
    @Test
    fun `fast path is skipped when the cached row is a page and a post was asked for`() = runTest {
        val cached = cachedItem(isPage = true)
        whenever(postStore.getPostByRemotePostId(REMOTE_ID, site)).thenReturn(cached)
        whenever(wpApiClientProvider.getWpApiClient(any(), anyOrNull()))
            .thenThrow(IllegalStateException("network not stubbed"))

        val _ = runCatching { bridge.fetchAndBridgePost(REMOTE_ID, site) }

        verify(wpApiClientProvider).getWpApiClient(eq(site), anyOrNull())
    }

    /**
     * Without this the re-fetch would overwrite the row and lose the user's unsynced edits - the
     * likely case on WP.com sites, where FluxC actively syncs posts and holds local drafts.
     */
    @Test
    fun `a stale cached item with local changes is returned instead of being overwritten`() = runTest {
        val cached = cachedItem(isPage = false).apply { setIsLocallyChanged(true) }
        whenever(postStore.getPostByRemotePostId(REMOTE_ID, site)).thenReturn(cached)

        val result = bridge.fetchAndBridgePost(REMOTE_ID, site, lastModified = NEWER_STAMP)

        assertThat(result).isSameAs(cached)
        verify(wpApiClientProvider, never()).getWpApiClient(eq(site), anyOrNull())
        verify(postSqlUtils, never()).insertOrUpdatePost(any(), any())
    }

    // endregion

    // region slow path

    @Test
    fun `slow path fetches, inserts as a page, and returns the re-read model`() = runTest {
        val stored = cachedItem(isPage = true)
        // No cache on the first lookup; the re-read after insert returns the stored row.
        whenever(postStore.getPostByRemotePostId(REMOTE_ID, site)).thenReturn(null, stored)
        stubFetch()

        val result = bridge.fetchAndBridgePage(REMOTE_ID, site)

        // The bridge returns the re-read row, not the mapper output.
        assertThat(result).isSameAs(stored)
        // The mapper is told it is a page, so what it returns is inserted as one.
        verify(postSqlUtils).insertOrUpdatePost(argThat { isPage }, eq(false))
    }

    @Test
    fun `slow path inserts a post with isPage unset`() = runTest {
        val stored = cachedItem(isPage = false)
        whenever(postStore.getPostByRemotePostId(REMOTE_ID, site)).thenReturn(null, stored)
        stubFetch()

        val result = bridge.fetchAndBridgePost(REMOTE_ID, site)

        assertThat(result).isSameAs(stored)
        verify(postSqlUtils).insertOrUpdatePost(argThat { !isPage }, eq(false))
    }

    @Test
    fun `a stale cached item without local changes is re-fetched from the network`() = runTest {
        val cached = cachedItem(isPage = true).apply { setIsLocallyChanged(false) }
        val stored = cachedItem(isPage = true)
        whenever(postStore.getPostByRemotePostId(REMOTE_ID, site)).thenReturn(cached, stored)
        stubFetch()

        val result = bridge.fetchAndBridgePage(REMOTE_ID, site, lastModified = NEWER_STAMP)

        assertThat(result).isSameAs(stored)
        verify(wpApiClientProvider).getWpApiClient(eq(site), anyOrNull())
        verify(postSqlUtils).insertOrUpdatePost(any(), eq(false))
    }

    /**
     * The mapper refuses a post whose tag names it could not read, because a row stored without
     * them reads as "the author removed every tag" and deletes them on the next save. The bridge
     * has to insert nothing at all then, rather than a row mapped without its tags (CMM-2502).
     */
    @Test
    fun `a post whose tag names cannot be read is not inserted`() = runTest {
        val client: WpApiClient = mock()
        val fetched = mockRsPost()
        whenever(postStore.getPostByRemotePostId(REMOTE_ID, site)).thenReturn(null)
        whenever(wpApiClientProvider.getWpApiClient(eq(site), anyOrNull())).thenReturn(client)
        whenever(client.request<PostsRequestRetrieveWithEditContextResponse>(any()))
            .thenReturn(fetchSuccess(fetched))
        whenever(mapper.map(eq(fetched), eq(site), any(), eq(false)))
            .doSuspendableAnswer { throw RsBridgeException("Failed to fetch the tag names") }

        val error = runCatching { bridge.fetchAndBridgePost(REMOTE_ID, site) }.exceptionOrNull()

        assertThat(error).isInstanceOf(RsBridgeException::class.java)
        verify(postSqlUtils, never()).insertOrUpdatePost(any(), any())
    }

    @Test
    fun `slow path throws with the server error message and does not insert`() = runTest {
        val client: WpApiClient = mock()
        whenever(postStore.getPostByRemotePostId(REMOTE_ID, site)).thenReturn(null)
        whenever(wpApiClientProvider.getWpApiClient(eq(site), anyOrNull())).thenReturn(client)
        whenever(client.request<PostsRequestRetrieveWithEditContextResponse>(any()))
            .thenReturn(fetchError("boom"))

        val error = runCatching { bridge.fetchAndBridgePost(REMOTE_ID, site) }.exceptionOrNull()

        assertThat(error)
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessage("boom")
        verify(postSqlUtils, never()).insertOrUpdatePost(any(), any())
    }

    @Test
    fun `slow path keeps the reason a request never reached the server`() = runTest {
        val client: WpApiClient = mock()
        whenever(postStore.getPostByRemotePostId(REMOTE_ID, site)).thenReturn(null)
        whenever(wpApiClientProvider.getWpApiClient(eq(site), anyOrNull())).thenReturn(client)
        whenever(client.request<PostsRequestRetrieveWithEditContextResponse>(any()))
            .thenReturn(fetchFailed(RequestExecutionErrorReason.HttpTimeoutError))

        val error = runCatching { bridge.fetchAndBridgePost(REMOTE_ID, site) }.exceptionOrNull()

        assertThat((error as RsBridgeException).reason)
            .isEqualTo(RequestExecutionErrorReason.HttpTimeoutError)
        verify(postSqlUtils, never()).insertOrUpdatePost(any(), any())
    }

    // endregion

    // region offline

    @Test
    fun `offline builds the row from the list's copy with stored tag names`() = runTest {
        offline()
        val listCopy = mockRsPost()
        val stored = cachedItem(isPage = false)
        whenever(postStore.getPostByRemotePostId(REMOTE_ID, site)).thenReturn(null, stored)
        listHolds(listCopy)
        whenever(mapper.map(listCopy, site, false, true)).thenReturn(PostModel())

        val result = bridge.fetchAndBridgePost(REMOTE_ID, site)

        assertThat(result).isSameAs(stored)
        verify(postSqlUtils).insertOrUpdatePost(any(), eq(false))
        verify(wpApiClientProvider, never()).getWpApiClient(any(), anyOrNull())
    }

    @Test
    fun `offline prefers the list's copy over a stale cached row`() = runTest {
        offline()
        val listCopy = mockRsPost(modifiedGmt = NEWER_STAMP)
        val stale = cachedItem(isPage = true)
        val refreshed = cachedItem(isPage = true)
        whenever(postStore.getPostByRemotePostId(REMOTE_ID, site)).thenReturn(stale, refreshed)
        listHolds(listCopy)
        whenever(mapper.map(listCopy, site, true, true)).thenReturn(PostModel())

        val result = bridge.fetchAndBridgePage(REMOTE_ID, site, lastModified = NEWER_STAMP)

        assertThat(result).isSameAs(refreshed)
    }

    @Test
    fun `offline keeps a stale cached row when the list's copy has a tag name missing`() = runTest {
        offline()
        val listCopy = mockRsPost(modifiedGmt = NEWER_STAMP)
        val stale = cachedItem(isPage = false)
        whenever(postStore.getPostByRemotePostId(REMOTE_ID, site)).thenReturn(stale)
        listHolds(listCopy)
        whenever(mapper.map(listCopy, site, false, true))
            .doSuspendableAnswer { throw RsBridgeException("The tag names aren't stored") }

        val result = bridge.fetchAndBridgePost(REMOTE_ID, site, lastModified = NEWER_STAMP)

        assertThat(result).isSameAs(stale)
        verify(postSqlUtils, never()).insertOrUpdatePost(any(), any())
    }

    /**
     * The list skips its refresh offline, so it can still hold the version from before a save or an
     * online open that moved the stored row on. Opening that copy would lose the newer version.
     */
    @Test
    fun `offline keeps a cached row newer than the list's copy`() = runTest {
        offline()
        val listCopy = mockRsPost(modifiedGmt = OLDER_STAMP)
        val cached = cachedItem(isPage = false)
        whenever(postStore.getPostByRemotePostId(REMOTE_ID, site)).thenReturn(cached)
        listHolds(listCopy)

        val result = bridge.fetchAndBridgePost(REMOTE_ID, site, lastModified = OLDER_STAMP)

        assertThat(result).isSameAs(cached)
        verify(mapper, never()).map(any(), any(), any(), any())
        verify(postSqlUtils, never()).insertOrUpdatePost(any(), any())
    }

    @Test
    fun `offline keeps a cached row of the same age as the list's copy`() = runTest {
        offline()
        val listCopy = mockRsPost(modifiedGmt = STAMP)
        val cached = cachedItem(isPage = false, lastModified = "2026-06-01T00:00:00+00:00")
        whenever(postStore.getPostByRemotePostId(REMOTE_ID, site)).thenReturn(cached)
        listHolds(listCopy)

        // A different spelling of the same instant misses the exact-match check above it.
        val result = bridge.fetchAndBridgePost(REMOTE_ID, site, lastModified = STAMP)

        assertThat(result).isSameAs(cached)
        verify(postSqlUtils, never()).insertOrUpdatePost(any(), any())
    }

    /** Some FluxC rows store a "-05:00" offset, which the date parser only reads once normalized. */
    @Test
    fun `offline compares a cached date stored with a colon offset`() = runTest {
        offline()
        // 2026-06-01T00:00:00-05:00 is 05:00 UTC, so a list copy from 06:00 UTC is newer.
        val listCopy = mockRsPost(modifiedGmt = "2026-06-01T06:00:00Z")
        val cached = cachedItem(isPage = false, lastModified = "2026-06-01T00:00:00-05:00")
        val refreshed = cachedItem(isPage = false)
        whenever(postStore.getPostByRemotePostId(REMOTE_ID, site)).thenReturn(cached, refreshed)
        listHolds(listCopy)
        whenever(mapper.map(listCopy, site, false, true)).thenReturn(PostModel())

        assertThat(bridge.fetchAndBridgePost(REMOTE_ID, site, lastModified = NEWER_STAMP)).isSameAs(refreshed)
    }

    @Test
    fun `offline keeps a cached row whose date can't be read`() = runTest {
        offline()
        val listCopy = mockRsPost(modifiedGmt = NEWER_STAMP)
        val cached = cachedItem(isPage = false, lastModified = "not a date")
        whenever(postStore.getPostByRemotePostId(REMOTE_ID, site)).thenReturn(cached)
        listHolds(listCopy)

        assertThat(bridge.fetchAndBridgePost(REMOTE_ID, site, lastModified = NEWER_STAMP)).isSameAs(cached)
        verify(postSqlUtils, never()).insertOrUpdatePost(any(), any())
    }

    @Test
    fun `offline with no copy anywhere throws an offline error`() = runTest {
        offline()
        whenever(postStore.getPostByRemotePostId(REMOTE_ID, site)).thenReturn(null)
        listHolds()

        val error = runCatching { bridge.fetchAndBridgePost(REMOTE_ID, site) }.exceptionOrNull()

        assertThat((error as RsBridgeException).reason)
            .isInstanceOf(RequestExecutionErrorReason.DeviceIsOfflineError::class.java)
    }

    @Test
    fun `offline does not return a cached row of the other type`() = runTest {
        offline()
        whenever(postStore.getPostByRemotePostId(REMOTE_ID, site)).thenReturn(cachedItem(isPage = true))
        listHolds()

        val error = runCatching { bridge.fetchAndBridgePost(REMOTE_ID, site) }.exceptionOrNull()

        assertThat(error).isInstanceOf(RsBridgeException::class.java)
    }

    @Test
    fun `a dropped connection while online falls back to the list's copy`() = runTest {
        val client: WpApiClient = mock()
        val listCopy = mockRsPost()
        val stored = cachedItem(isPage = false)
        whenever(postStore.getPostByRemotePostId(REMOTE_ID, site)).thenReturn(null, stored)
        whenever(wpApiClientProvider.getWpApiClient(eq(site), anyOrNull())).thenReturn(client)
        whenever(client.request<PostsRequestRetrieveWithEditContextResponse>(any()))
            .thenReturn(fetchFailed(RequestExecutionErrorReason.ConnectionError("reset")))
        listHolds(listCopy)
        whenever(mapper.map(listCopy, site, false, true)).thenReturn(PostModel())

        assertThat(bridge.fetchAndBridgePost(REMOTE_ID, site)).isSameAs(stored)
    }

    /** The post arrived, then the connection dropped on the tag lookup that follows it. */
    @Test
    fun `a connection dropped during the tag lookup falls back to a list copy as new`() = runTest {
        val listCopy = mockRsPost(modifiedGmt = STAMP)
        val stored = cachedItem(isPage = false)
        whenever(postStore.getPostByRemotePostId(REMOTE_ID, site)).thenReturn(null, stored)
        tagLookupDropsAfterFetching(mockRsPost(modifiedGmt = STAMP))
        listHolds(listCopy)
        whenever(mapper.map(listCopy, site, false, true)).thenReturn(PostModel())

        assertThat(bridge.fetchAndBridgePost(REMOTE_ID, site)).isSameAs(stored)
    }

    /** Opening the list's older copy would overwrite the version that just arrived on save. */
    @Test
    fun `a connection dropped during the tag lookup won't open an older list copy`() = runTest {
        whenever(postStore.getPostByRemotePostId(REMOTE_ID, site)).thenReturn(null)
        tagLookupDropsAfterFetching(mockRsPost(modifiedGmt = NEWER_STAMP))
        listHolds(mockRsPost(modifiedGmt = STAMP))

        val error = runCatching { bridge.fetchAndBridgePost(REMOTE_ID, site) }.exceptionOrNull()

        assertThat((error as RsBridgeException).reason)
            .isInstanceOf(RequestExecutionErrorReason.ConnectionError::class.java)
        verify(postSqlUtils, never()).insertOrUpdatePost(any(), any())
    }

    /** A server error isn't a connection problem, so the site's answer stands. */
    @Test
    fun `a server error while online does not fall back to the list's copy`() = runTest {
        val client: WpApiClient = mock()
        whenever(postStore.getPostByRemotePostId(REMOTE_ID, site)).thenReturn(null)
        whenever(wpApiClientProvider.getWpApiClient(eq(site), anyOrNull())).thenReturn(client)
        whenever(client.request<PostsRequestRetrieveWithEditContextResponse>(any()))
            .thenReturn(fetchError("rest_post_invalid_id"))

        val error = runCatching { bridge.fetchAndBridgePost(REMOTE_ID, site) }.exceptionOrNull()

        assertThat(error).hasMessage("rest_post_invalid_id")
        verify(postService, never()).readPostsByIdsFromDb(any())
    }

    // endregion

    private fun offline() {
        whenever(networkUtilsWrapper.isNetworkAvailable()).thenReturn(false)
    }

    private fun cachedItem(isPage: Boolean, lastModified: String = STAMP) = PostModel().apply {
        setRemotePostId(REMOTE_ID)
        setRemoteLastModified(lastModified)
        setIsPage(isPage)
    }

    private suspend fun tagLookupDropsAfterFetching(fetched: AnyPostWithEditContext) {
        val client: WpApiClient = mock()
        whenever(wpApiClientProvider.getWpApiClient(eq(site), anyOrNull())).thenReturn(client)
        whenever(client.request<PostsRequestRetrieveWithEditContextResponse>(any()))
            .thenReturn(fetchSuccess(fetched))
        whenever(mapper.map(eq(fetched), eq(site), any(), eq(false))).doSuspendableAnswer {
            throw RsBridgeException(
                "Failed to fetch the tag names",
                reason = RequestExecutionErrorReason.ConnectionError("reset")
            )
        }
    }

    private suspend fun listHolds(vararg posts: AnyPostWithEditContext) {
        whenever(postService.readPostsByIdsFromDb(listOf(REMOTE_ID))).thenReturn(posts.toList())
    }

    private suspend fun stubFetch() {
        val client: WpApiClient = mock()
        val fetched = mockRsPost()
        whenever(wpApiClientProvider.getWpApiClient(eq(site), anyOrNull())).thenReturn(client)
        whenever(client.request<PostsRequestRetrieveWithEditContextResponse>(any()))
            .thenReturn(fetchSuccess(fetched))
        // The mapper owns isPage: it only copies a page's parent across when told it has one, so
        // the stub has to reflect the flag it is given rather than returning a fixed model.
        whenever(mapper.map(eq(fetched), eq(site), any(), eq(false))).doSuspendableAnswer { invocation ->
            PostModel().apply {
                setRemotePostId(REMOTE_ID)
                setIsPage(invocation.getArgument(2))
            }
        }
    }

    // The fetched item is a pass-through to the mocked mapper, so its contents are never
    // read; mocking it avoids building the ~29-field data class by hand.
    @Suppress("DoNotMockDataClass")
    private fun mockRsPost(modifiedGmt: String? = null): AnyPostWithEditContext {
        val post: AnyPostWithEditContext = mock()
        if (modifiedGmt != null) {
            whenever(post.modifiedGmt).thenReturn(DateTimeUtils.dateUTCFromIso8601(modifiedGmt))
        }
        return post
    }

    private fun fetchSuccess(post: AnyPostWithEditContext) =
        WpRequestResult.Success(
            PostsRequestRetrieveWithEditContextResponse(post, mock<WpNetworkHeaderMap>())
        )

    private fun fetchError(message: String) =
        WpRequestResult.WpError<PostsRequestRetrieveWithEditContextResponse>(
            errorCode = WpErrorCode.InvalidParam(),
            errorMessage = message,
            statusCode = 400.toUInt(),
            response = "",
            requestUrl = "https://example.com",
            requestMethod = RequestMethod.GET,
        )

    private fun fetchFailed(reason: RequestExecutionErrorReason) =
        WpRequestResult.RequestExecutionFailed<PostsRequestRetrieveWithEditContextResponse>(
            statusCode = null,
            redirects = null,
            reason = reason,
            requestUrl = "https://example.com",
            requestMethod = RequestMethod.GET,
        )

    companion object {
        private const val REMOTE_ID = 100L
        private const val STAMP = "2026-06-01T00:00:00Z"
        private const val NEWER_STAMP = "2026-06-05T00:00:00Z"
        private const val OLDER_STAMP = "2026-05-28T00:00:00Z"
    }
}
