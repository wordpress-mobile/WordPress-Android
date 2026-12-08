package org.wordpress.android.ui.rs

import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import org.junit.runner.RunWith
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
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.wordpress.android.fluxc.model.PostModel
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.fluxc.network.rest.wpapi.rs.WpApiClientProvider
import org.wordpress.android.fluxc.persistence.PostSqlUtils
import org.wordpress.android.fluxc.store.PostStore
import org.wordpress.android.util.NetworkUtilsWrapper
import rs.wordpress.api.kotlin.WpApiClient
import rs.wordpress.api.kotlin.WpRequestResult
import uniffi.wp_api.AnyPostWithEditContext
import uniffi.wp_api.PostsRequestRetrieveWithEditContextResponse
import uniffi.wp_api.RequestExecutionErrorReason
import uniffi.wp_api.RequestMethod
import uniffi.wp_api.WpErrorCode
import uniffi.wp_api.WpNetworkHeaderMap

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class RsFluxCBridgeTest {
    private val wpApiClientProvider: WpApiClientProvider = mock()
    private val postStore: PostStore = mock()
    private val postSqlUtils: PostSqlUtils = mock()
    private val mapper: RsToFluxCMapper = mock()
    private val networkUtilsWrapper: NetworkUtilsWrapper = mock {
        on { isNetworkAvailable() } doReturn true
    }
    private val bridge = RsFluxCBridge(wpApiClientProvider, postStore, postSqlUtils, mapper, networkUtilsWrapper)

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
        whenever(mapper.map(eq(fetched), eq(site), any()))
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

    @Test
    fun `offline, the row is built from the list's cached copy without the network`() = runTest {
        whenever(networkUtilsWrapper.isNetworkAvailable()).thenReturn(false)
        val copy = mockRsPost()
        val stored = cachedItem(isPage = false)
        whenever(postStore.getPostByRemotePostId(REMOTE_ID, site)).thenReturn(null, stored)
        whenever(mapper.mapFromCache(copy, site, false)).thenReturn(PostModel())

        val result = bridge.fetchAndBridgePost(REMOTE_ID, site, cachedCopy = { copy })

        assertThat(result).isSameAs(stored)
        verify(postSqlUtils).insertOrUpdatePost(any(), eq(false))
        verify(wpApiClientProvider, never()).getWpApiClient(any(), anyOrNull())
    }

    @Test
    fun `offline, a stale stored row is replaced by the newer cached copy`() = runTest {
        whenever(networkUtilsWrapper.isNetworkAvailable()).thenReturn(false)
        val copy = mockRsPost()
        val stale = cachedItem(isPage = true)
        val stored = cachedItem(isPage = true)
        whenever(postStore.getPostByRemotePostId(REMOTE_ID, site)).thenReturn(stale, stored)
        whenever(mapper.mapFromCache(copy, site, true)).thenReturn(PostModel())

        val result = bridge.fetchAndBridgePage(REMOTE_ID, site, NEWER_STAMP, cachedCopy = { copy })

        assertThat(result).isSameAs(stored)
        verify(mapper).mapFromCache(copy, site, true)
    }

    @Test
    fun `offline with no cached copy, a stale stored row is still opened`() = runTest {
        whenever(networkUtilsWrapper.isNetworkAvailable()).thenReturn(false)
        val stale = cachedItem(isPage = false)
        whenever(postStore.getPostByRemotePostId(REMOTE_ID, site)).thenReturn(stale)

        val result = bridge.fetchAndBridgePost(REMOTE_ID, site, NEWER_STAMP, cachedCopy = { null })

        assertThat(result).isSameAs(stale)
        verify(postSqlUtils, never()).insertOrUpdatePost(any(), any())
    }

    @Test
    fun `offline with nothing on the device, the bridge fails`() = runTest {
        whenever(networkUtilsWrapper.isNetworkAvailable()).thenReturn(false)
        whenever(postStore.getPostByRemotePostId(REMOTE_ID, site)).thenReturn(null)

        val error = runCatching { bridge.fetchAndBridgePost(REMOTE_ID, site) }.exceptionOrNull()

        assertThat(error).isInstanceOf(RsBridgeException::class.java)
        verify(wpApiClientProvider, never()).getWpApiClient(any(), anyOrNull())
    }

    @Test
    fun `a copy of a different post is not used`() = runTest {
        whenever(networkUtilsWrapper.isNetworkAvailable()).thenReturn(false)
        whenever(postStore.getPostByRemotePostId(REMOTE_ID, site)).thenReturn(null)
        val other = mockRsPost(id = REMOTE_ID + 1)

        val error = runCatching {
            bridge.fetchAndBridgePost(REMOTE_ID, site, cachedCopy = { other })
        }.exceptionOrNull()

        assertThat(error).isInstanceOf(RsBridgeException::class.java)
        verify(postSqlUtils, never()).insertOrUpdatePost(any(), any())
    }

    @Test
    fun `a fetch that cannot reach the site falls back to the cached copy`() = runTest {
        val client: WpApiClient = mock()
        val copy = mockRsPost()
        val stored = cachedItem(isPage = false)
        whenever(postStore.getPostByRemotePostId(REMOTE_ID, site)).thenReturn(null, stored)
        whenever(wpApiClientProvider.getWpApiClient(eq(site), anyOrNull())).thenReturn(client)
        whenever(client.request<PostsRequestRetrieveWithEditContextResponse>(any()))
            .thenReturn(fetchFailed(RequestExecutionErrorReason.DeviceIsOfflineError("off")))
        whenever(mapper.mapFromCache(copy, site, false)).thenReturn(PostModel())

        val result = bridge.fetchAndBridgePost(REMOTE_ID, site, cachedCopy = { copy })

        assertThat(result).isSameAs(stored)
    }

    @Test
    fun `a fetch that timed out does not fall back to the cached copy`() = runTest {
        val client: WpApiClient = mock()
        whenever(postStore.getPostByRemotePostId(REMOTE_ID, site)).thenReturn(null)
        whenever(wpApiClientProvider.getWpApiClient(eq(site), anyOrNull())).thenReturn(client)
        whenever(client.request<PostsRequestRetrieveWithEditContextResponse>(any()))
            .thenReturn(fetchFailed(RequestExecutionErrorReason.HttpTimeoutError))

        val error = runCatching {
            bridge.fetchAndBridgePost(REMOTE_ID, site, cachedCopy = { mockRsPost() })
        }.exceptionOrNull()

        assertThat(error).isInstanceOf(RsBridgeException::class.java)
        verify(mapper, never()).mapFromCache(any(), any(), any())
    }

    @Test
    fun `online, a stored row with local edits gets its unresolved tag names read`() = runTest {
        val cached = cachedItem(isPage = false).apply {
            setIsLocallyChanged(true)
            setUnresolvedTagIdList(listOf(7L, 8L))
        }
        whenever(postStore.getPostByRemotePostId(REMOTE_ID, site)).thenReturn(cached)
        whenever(mapper.resolveTagNamesOrNull(listOf(7L, 8L), site)).thenReturn(listOf("a", "b"))

        val result = bridge.fetchAndBridgePost(REMOTE_ID, site)

        assertThat(result.tagNameList).containsExactly("a", "b")
        assertThat(result.hasUnresolvedTags()).isFalse
        assertThat(result.isLocallyChanged).isTrue
        verify(postSqlUtils).insertOrUpdatePostOverwritingLocalChanges(cached)
    }

    @Test
    fun `a stored row keeps its unresolved tags when their names still cannot be read`() = runTest {
        val cached = cachedItem(isPage = false).apply {
            setIsLocallyChanged(true)
            setUnresolvedTagIdList(listOf(7L))
        }
        whenever(postStore.getPostByRemotePostId(REMOTE_ID, site)).thenReturn(cached)
        whenever(mapper.resolveTagNamesOrNull(listOf(7L), site)).thenReturn(null)

        val result = bridge.fetchAndBridgePost(REMOTE_ID, site)

        assertThat(result.unresolvedTagIdList).containsExactly(7L)
        verify(postSqlUtils, never()).insertOrUpdatePostOverwritingLocalChanges(any())
    }

    @Test
    fun `online, a clean stored row with unresolved tags is re-fetched`() = runTest {
        val cached = cachedItem(isPage = false).apply { setUnresolvedTagIdList(listOf(7L)) }
        val stored = cachedItem(isPage = false)
        whenever(postStore.getPostByRemotePostId(REMOTE_ID, site)).thenReturn(cached, stored)
        stubFetch()

        val result = bridge.fetchAndBridgePost(REMOTE_ID, site)

        assertThat(result).isSameAs(stored)
        verify(postSqlUtils).insertOrUpdatePost(any(), eq(false))
    }

    private fun cachedItem(isPage: Boolean) = PostModel().apply {
        setRemotePostId(REMOTE_ID)
        setRemoteLastModified(STAMP)
        setIsPage(isPage)
    }

    private suspend fun stubFetch() {
        val client: WpApiClient = mock()
        val fetched = mockRsPost()
        whenever(wpApiClientProvider.getWpApiClient(eq(site), anyOrNull())).thenReturn(client)
        whenever(client.request<PostsRequestRetrieveWithEditContextResponse>(any()))
            .thenReturn(fetchSuccess(fetched))
        // The mapper owns isPage: it only copies a page's parent across when told it has one, so
        // the stub has to reflect the flag it is given rather than returning a fixed model.
        whenever(mapper.map(eq(fetched), eq(site), any())).doSuspendableAnswer { invocation ->
            PostModel().apply {
                setRemotePostId(REMOTE_ID)
                setIsPage(invocation.getArgument(2))
            }
        }
    }

    // The fetched item is a pass-through to the mocked mapper, so its contents are never
    // read; mocking it avoids building the ~29-field data class by hand.
    @Suppress("DoNotMockDataClass")
    private fun mockRsPost(id: Long = REMOTE_ID): AnyPostWithEditContext = mock {
        on { this.id } doReturn id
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
    }
}
