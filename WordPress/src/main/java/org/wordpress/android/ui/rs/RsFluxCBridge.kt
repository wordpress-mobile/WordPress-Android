package org.wordpress.android.ui.rs

import org.wordpress.android.fluxc.model.PostModel
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.fluxc.network.rest.wpapi.rs.WpApiClientProvider
import org.wordpress.android.fluxc.persistence.PostSqlUtils
import org.wordpress.android.fluxc.store.PostStore
import org.wordpress.android.util.AppLog
import org.wordpress.android.util.NetworkUtilsWrapper
import rs.wordpress.api.kotlin.WpRequestResult
import uniffi.wp_api.AnyPostWithEditContext
import uniffi.wp_api.PostEndpointType
import uniffi.wp_api.PostRetrieveParams
import uniffi.wp_api.RequestExecutionErrorReason
import uniffi.wp_api.WpErrorCode
import javax.inject.Inject

typealias RsCachedCopy = suspend () -> AnyPostWithEditContext?

/**
 * Bridges a wordpress-rs post or page into FluxC's database so the editor, which reads from FluxC,
 * can open it. Returns the cached row when it is fresh, otherwise fetches and inserts it.
 */
class RsFluxCBridge @Inject constructor(
    private val wpApiClientProvider: WpApiClientProvider,
    private val postStore: PostStore,
    private val postSqlUtils: PostSqlUtils,
    private val mapper: RsToFluxCMapper,
    private val networkUtilsWrapper: NetworkUtilsWrapper,
) {
    /** @throws IllegalStateException if the post cannot be fetched or inserted. */
    suspend fun fetchAndBridgePost(
        remoteId: Long,
        site: SiteModel,
        lastModified: String? = null,
        cachedCopy: RsCachedCopy? = null
    ): PostModel = bridge(remoteId, site, lastModified, cachedCopy, isPage = false)

    /** @throws IllegalStateException if the page cannot be fetched or inserted. */
    suspend fun fetchAndBridgePage(
        remoteId: Long,
        site: SiteModel,
        lastModified: String? = null,
        cachedCopy: RsCachedCopy? = null
    ): PostModel = bridge(remoteId, site, lastModified, cachedCopy, isPage = true)

    /**
     * A row whose [lastModified] differs is re-fetched, unless it holds unsynced local edits:
     * FluxC won't overwrite those, and the editor must not lose them.
     */
    private suspend fun bridge(
        remoteId: Long,
        site: SiteModel,
        lastModified: String?,
        cachedCopy: RsCachedCopy?,
        isPage: Boolean
    ): PostModel {
        val kind = if (isPage) "page" else "post"
        val isOnline = networkUtilsWrapper.isNetworkAvailable()

        // A row cached as the other type would open in the wrong editor.
        val stored = postStore.getPostByRemotePostId(remoteId, site)?.takeIf { it.isPage == isPage }
        if (stored != null) {
            val fresh = lastModified == null || lastModified == stored.remoteLastModified
            val needsTags = stored.hasUnresolvedTags() && !stored.isLocallyChanged
            if (stored.isLocallyChanged || (fresh && !(isOnline && needsTags))) {
                return if (isOnline) resolveStoredTags(stored, site) else stored
            }
        }

        if (!isOnline) {
            return bridgeFromCache(remoteId, site, cachedCopy, isPage)
                ?: stored
                ?: throw RsBridgeException("No connection and no cached copy of $kind $remoteId")
        }

        val client = wpApiClientProvider.getWpApiClient(site)
        val response = client.request {
            it.posts().retrieveWithEditContext(
                if (isPage) PostEndpointType.Pages else PostEndpointType.Posts,
                remoteId,
                PostRetrieveParams()
            )
        }
        if (response !is WpRequestResult.Success) {
            if (response is WpRequestResult.RequestExecutionFailed &&
                RsErrorUtils.isConnectionFailure(response.reason)
            ) {
                (bridgeFromCache(remoteId, site, cachedCopy, isPage) ?: stored)?.let { return it }
            }
            throw when (response) {
                is WpRequestResult.WpError ->
                    RsBridgeException(response.errorMessage, errorCode = response.errorCode)
                is WpRequestResult.RequestExecutionFailed ->
                    RsBridgeException("Failed to fetch $kind", reason = response.reason)
                else -> RsBridgeException("Failed to fetch $kind")
            }
        }

        val model = mapper.map(response.response.data, site, isPage)
        return insertAndReRead(model, remoteId, site, kind)
    }

    private suspend fun bridgeFromCache(
        remoteId: Long,
        site: SiteModel,
        cachedCopy: RsCachedCopy?,
        isPage: Boolean
    ): PostModel? {
        val cached = cachedCopy?.invoke()?.takeIf { it.id == remoteId } ?: return null
        val kind = if (isPage) "page" else "post"
        AppLog.i(AppLog.T.POSTS, "Bridging $kind $remoteId from the list's cached copy")
        return insertAndReRead(mapper.mapFromCache(cached, site, isPage), remoteId, site, kind)
    }

    private suspend fun resolveStoredTags(stored: PostModel, site: SiteModel): PostModel {
        if (!stored.hasUnresolvedTags()) return stored
        val names = mapper.resolveTagNamesOrNull(stored.unresolvedTagIdList, site) ?: return stored
        stored.setResolvedTagNameList(names)
        postSqlUtils.insertOrUpdatePostOverwritingLocalChanges(stored)
        return stored
    }

    private fun insertAndReRead(model: PostModel, remoteId: Long, site: SiteModel, kind: String): PostModel {
        postSqlUtils.insertOrUpdatePost(model, false)

        // Re-read to get the auto-assigned local ID
        return postStore.getPostByRemotePostId(remoteId, site)
            ?: error("${kind.replaceFirstChar { it.uppercase() }} inserted but not found in FluxC")
    }
}

/**
 * A post or page the bridge couldn't fetch. Keeps what rs reported, so
 * [RsErrorUtils.friendlyErrorMessage] can tell a dropped connection from a rejected credential.
 */
class RsBridgeException(
    message: String,
    val reason: RequestExecutionErrorReason? = null,
    val errorCode: WpErrorCode? = null,
) : IllegalStateException(message)
