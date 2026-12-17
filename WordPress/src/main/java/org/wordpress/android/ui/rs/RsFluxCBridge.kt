package org.wordpress.android.ui.rs

import kotlinx.coroutines.CancellationException
import org.wordpress.android.fluxc.model.PostModel
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.fluxc.network.rest.wpapi.rs.WpApiClientProvider
import org.wordpress.android.fluxc.persistence.PostSqlUtils
import org.wordpress.android.fluxc.store.PostStore
import org.wordpress.android.ui.rs.data.WpServiceProvider
import org.wordpress.android.util.AppLog
import org.wordpress.android.util.DateTimeUtils
import org.wordpress.android.util.NetworkUtilsWrapper
import rs.wordpress.api.kotlin.WpRequestResult
import uniffi.wp_api.AnyPostWithEditContext
import uniffi.wp_api.PostEndpointType
import uniffi.wp_api.PostRetrieveParams
import uniffi.wp_api.RequestExecutionErrorReason
import uniffi.wp_api.WpErrorCode
import javax.inject.Inject

/**
 * Bridges a wordpress-rs post or page into FluxC's database so the editor, which reads from FluxC,
 * can open it. Returns the cached row when it is fresh, otherwise fetches and inserts it. Offline,
 * it builds the row from the copy the list cached instead.
 */
class RsFluxCBridge @Inject constructor(
    private val wpApiClientProvider: WpApiClientProvider,
    private val postStore: PostStore,
    private val postSqlUtils: PostSqlUtils,
    private val mapper: RsToFluxCMapper,
    private val networkUtilsWrapper: NetworkUtilsWrapper,
    private val serviceProvider: WpServiceProvider,
) {
    /** @throws IllegalStateException if the post cannot be fetched or inserted. */
    suspend fun fetchAndBridgePost(
        remoteId: Long,
        site: SiteModel,
        lastModified: String? = null
    ): PostModel = bridge(remoteId, site, lastModified, isPage = false)

    /** @throws IllegalStateException if the page cannot be fetched or inserted. */
    suspend fun fetchAndBridgePage(
        remoteId: Long,
        site: SiteModel,
        lastModified: String? = null
    ): PostModel = bridge(remoteId, site, lastModified, isPage = true)

    /**
     * A row whose [lastModified] differs is re-fetched, unless it holds unsynced local edits:
     * FluxC won't overwrite those, and the editor must not lose them.
     */
    private suspend fun bridge(
        remoteId: Long,
        site: SiteModel,
        lastModified: String?,
        isPage: Boolean
    ): PostModel {
        // A row cached as the other type would open in the wrong editor.
        val cached = postStore.getPostByRemotePostId(remoteId, site)?.takeIf { it.isPage == isPage }
        val isFresh = lastModified == null || lastModified == cached?.remoteLastModified
        if (cached != null && (isFresh || cached.isLocallyChanged)) return cached

        return fetchUnlessDisconnected(remoteId, site, isPage)
            ?: insertFromListCache(remoteId, site, isPage, cached)
            ?: cached
            ?: throw RsBridgeException(
                "No cached copy of the ${kindOf(isPage)} to open offline",
                reason = RequestExecutionErrorReason.DeviceIsOfflineError("Device is offline")
            )
    }

    /**
     * Null when there's no connection or it dropped, so the offline fallback runs; anything else the
     * site said stands.
     */
    private suspend fun fetchUnlessDisconnected(remoteId: Long, site: SiteModel, isPage: Boolean): PostModel? {
        if (!networkUtilsWrapper.isNetworkAvailable()) return null
        return try {
            fetchAndInsert(remoteId, site, isPage)
        } catch (e: RsBridgeException) {
            if (!RsErrorUtils.isConnectionFailure(e.reason)) throw e
            null
        }
    }

    private suspend fun fetchAndInsert(remoteId: Long, site: SiteModel, isPage: Boolean): PostModel {
        val kind = kindOf(isPage)
        val client = wpApiClientProvider.getWpApiClient(site)
        val response = client.request {
            it.posts().retrieveWithEditContext(
                if (isPage) PostEndpointType.Pages else PostEndpointType.Posts,
                remoteId,
                PostRetrieveParams()
            )
        }
        if (response !is WpRequestResult.Success) {
            throw when (response) {
                is WpRequestResult.WpError ->
                    RsBridgeException(response.errorMessage, errorCode = response.errorCode)
                is WpRequestResult.RequestExecutionFailed ->
                    RsBridgeException("Failed to fetch $kind", reason = response.reason)
                else -> RsBridgeException("Failed to fetch $kind")
            }
        }

        val model = mapper.map(response.response.data, site, isPage)
        return insertAndReread(model, remoteId, site, isPage)
    }

    /**
     * Builds the row from the copy the list cached, keeping its modified date for the save's conflict
     * check. Null when the list holds no copy newer than [cached], since the list can lag behind a row
     * saved or fetched since it last loaded, or when one of its tag names isn't stored on the device.
     */
    private suspend fun insertFromListCache(
        remoteId: Long,
        site: SiteModel,
        isPage: Boolean,
        cached: PostModel?
    ): PostModel? {
        val listCopy = readListCopy(remoteId, site, isPage)?.takeIf { cached == null || it.isNewerThan(cached) }
        val model = listCopy?.let { listCopy ->
            try {
                mapper.map(listCopy, site, isPage, isOffline = true)
            } catch (e: RsBridgeException) {
                AppLog.w(AppLog.T.POSTS, "Can't open the cached ${kindOf(isPage)} offline: ${e.message}")
                null
            }
        }
        return model?.let { insertAndReread(it, remoteId, site, isPage) }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun readListCopy(remoteId: Long, site: SiteModel, isPage: Boolean): AnyPostWithEditContext? =
        try {
            serviceProvider.getService(site).posts().readPostsByIdsFromDb(listOf(remoteId)).firstOrNull()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.e(AppLog.T.POSTS, "Failed to read the list's cached ${kindOf(isPage)}", e)
            null
        }

    /** An unreadable date keeps the stored row: replacing it could lose a newer version. */
    private fun AnyPostWithEditContext.isNewerThan(cached: PostModel): Boolean {
        val cachedDate = cached.remoteLastModified
            .takeIf { it.isNotBlank() }
            // The parser takes "+0000" offsets but not "-05:00", which some FluxC rows store.
            ?.replace(COLON_OFFSET, "$1$2")
            ?.let(DateTimeUtils::dateUTCFromIso8601)
        return cachedDate != null && modifiedGmt.after(cachedDate)
    }

    private fun insertAndReread(model: PostModel, remoteId: Long, site: SiteModel, isPage: Boolean): PostModel {
        postSqlUtils.insertOrUpdatePost(model, false)
        // Re-read to get the auto-assigned local ID
        return postStore.getPostByRemotePostId(remoteId, site)
            ?: error("${kindOf(isPage).replaceFirstChar { it.uppercase() }} inserted but not found in FluxC")
    }

    private fun kindOf(isPage: Boolean) = if (isPage) "page" else "post"

    companion object {
        private val COLON_OFFSET = Regex("([+-]\\d{2}):(\\d{2})$")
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
