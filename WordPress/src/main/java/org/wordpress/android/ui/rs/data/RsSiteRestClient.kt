package org.wordpress.android.ui.rs.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.fluxc.network.rest.wpapi.rs.WpApiClientProvider
import org.wordpress.android.fluxc.network.rest.wpapi.site.PostFormatSlugsResult
import org.wordpress.android.fluxc.network.rest.wpapi.site.SiteRsApiRestClient
import org.wordpress.android.util.AppLog
import org.wordpress.android.util.DisplayUtils
import org.wordpress.android.util.SiteUtils
import rs.wordpress.api.kotlin.WpApiClient
import rs.wordpress.api.kotlin.WpRequestResult
import uniffi.wp_api.AnyTermWithViewContext
import uniffi.wp_api.MediaDetailsPayload
import uniffi.wp_api.MediaListParams
import uniffi.wp_api.MediaWithEditContext
import uniffi.wp_api.PostEndpointType
import uniffi.wp_api.PostFormat
import uniffi.wp_api.PostListParams
import uniffi.wp_api.RequestExecutionErrorReason
import uniffi.wp_api.SparseAnyPostFieldWithViewContext
import uniffi.wp_api.TermCreateParams
import uniffi.wp_api.TermEndpointType
import uniffi.wp_api.TermListParams
import uniffi.wp_api.SparseUserFieldWithViewContext
import uniffi.wp_api.UserListParams
import uniffi.wp_api.WpApiParamUsersHasPublishedPosts
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** A site user who can be assigned as an author, as the author pickers show them. */
data class AuthorInfo(val id: Long, val name: String)

data class AuthorPage(
    val authors: List<AuthorInfo>,
    val nextPageParams: UserListParams?,
)

/** A term-name lookup: every name asked for, or why the lookup failed. */
sealed interface TermNamesResult {
    data class Found(val names: Map<Long, String>) : TermNamesResult

    /** [reason] is set when the request never got an answer, such as a dropped connection. */
    data class Failed(val reason: RequestExecutionErrorReason?) : TermNamesResult
}

@Singleton
class RsSiteRestClient @Inject constructor(
    @ApplicationContext private val context: Context,
    private val wpApiClientProvider: WpApiClientProvider,
    private val siteRsApiRestClient: SiteRsApiRestClient,
    private val tagNameStore: RsTagNameStore,
) {
    /**
     * Keyed by site and media ID, since media IDs only mean anything
     * within a site. Bounded and least-recently-used, so scrolling a
     * long list can't grow it without limit.
     */
    private val mediaImageCache = Collections.synchronizedMap(
        object : LinkedHashMap<String, MediaImage>(
            MEDIA_CACHE_CAPACITY, MEDIA_CACHE_LOAD_FACTOR, true
        ) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, MediaImage>,
            ): Boolean = size > MEDIA_CACHE_MAX_ENTRIES
        }
    )
    /** Keyed by site and user ID, since self-hosted user IDs are per site (user 1 is every admin). */
    private val userNameCache = ConcurrentHashMap<String, String>()
    /**
     * Keyed by site and term ID, since term IDs are per site:
     * on a self-hosted site they start at 1, so the same ID
     * names a different tag on every site. Sharing a key would
     * hand one site's tag name to another, and saving the post
     * would then resolve that name and drop the real tag.
     */
    private val categoryNameCache = ConcurrentHashMap<String, String>()
    private val tagNameCache = ConcurrentHashMap<String, String>()

    private val displayMetrics get() = context.resources.displayMetrics

    fun clearCaches() {
        mediaImageCache.clear()
        userNameCache.clear()
        categoryNameCache.clear()
        tagNameCache.clear()
    }

    /**
     * A URL for [mediaId] sized to fill the screen's width, or null if it could not be resolved.
     * A cached id is answered without a network round-trip.
     */
    suspend fun fetchMediaUrl(site: SiteModel, mediaId: Long): String? =
        fetchMediaImages(site, listOf(mediaId))[mediaId]?.toDisplayUrl(
            SiteUtils.getAccessibilityInfoFromSite(site),
            SiteUtils.isAccessedViaWPComRest(site),
            displayMetrics.widthPixels,
            heightPx = 0,
        )

    /**
     * URLs for both shapes a list row can draw a featured image at - a [thumbnailDp] square and a
     * hero banner [heroHeightDp] tall across the full width. Both come off the same media object,
     * so the row can pick its shape at draw time without the second one costing a request.
     */
    suspend fun fetchFeaturedImageUrls(
        site: SiteModel,
        mediaIds: List<Long>,
        thumbnailDp: Int,
        heroHeightDp: Int,
    ): Map<Long, FeaturedImageUrls> {
        val accessibilityInfo = SiteUtils.getAccessibilityInfoFromSite(site)
        val isWpComRest = SiteUtils.isAccessedViaWPComRest(site)
        val thumbnailPx = DisplayUtils.dpToPx(context, thumbnailDp)
        val heroHeightPx = DisplayUtils.dpToPx(context, heroHeightDp)
        val heroWidthPx = displayMetrics.widthPixels
        return fetchMediaImages(site, mediaIds).mapValues { (_, image) ->
            FeaturedImageUrls(
                thumbnail = image.toDisplayUrl(
                    accessibilityInfo, isWpComRest, thumbnailPx, thumbnailPx
                ),
                hero = image.toDisplayUrl(
                    accessibilityInfo, isWpComRest, heroWidthPx, heroHeightPx,
                    maxRenderWidthPx = MAX_HERO_RENDER_WIDTH_PX,
                ),
            )
        }
    }

    /**
     * Resolves [mediaIds] to their media objects, hitting the network only for uncached ones. Ids
     * left out of the result could not be resolved and the caller should stop waiting on them.
     */
    private suspend fun fetchMediaImages(
        site: SiteModel,
        mediaIds: List<Long>,
    ): Map<Long, MediaImage> {
        val resolved = mutableMapOf<Long, MediaImage>()
        val uncached = mutableListOf<Long>()
        for (id in mediaIds) {
            val cached = mediaImageCache[mediaCacheKey(site, id)]
            if (cached != null) resolved[id] = cached else uncached.add(id)
        }
        if (uncached.isEmpty()) return resolved

        val client = wpApiClientProvider.getWpApiClient(site)
        // `include` doesn't lift the page size (default 10), so a batch bigger than a page is
        // sent in page-sized chunks. Without this the ids beyond the first page would come back
        // unanswered and be recorded as unresolvable.
        for (chunk in uncached.chunked(PER_PAGE.toInt())) {
            resolved += fetchMediaChunk(site, client, chunk)
        }
        return resolved
    }

    /**
     * One chunk's media, or empty if the request could not be answered. Retried once if the failure
     * looks transient, since losing the chunk costs every image in it until the list reloads.
     */
    private suspend fun fetchMediaChunk(
        site: SiteModel,
        client: WpApiClient,
        chunk: List<Long>,
    ): Map<Long, MediaImage> {
        var attemptsLeft = MEDIA_ATTEMPTS
        while (attemptsLeft > 0) {
            val response = client.request {
                it.media().listWithEditContext(
                    MediaListParams(include = chunk, perPage = PER_PAGE)
                )
            }
            // Mapped here rather than returned raw: the mediaDetails handle belongs to the
            // response and has to be read while it is still alive.
            if (response is WpRequestResult.Success) {
                return response.response.data.associate { media ->
                    val image = media.toMediaImage()
                    mediaImageCache[mediaCacheKey(site, media.id)] = image
                    media.id to image
                }
            }
            // The wordpress-rs client already logged the status, method and URL through
            // wpRsErrorLogger; this only names which call it was.
            AppLog.w(AppLog.T.POSTS, "fetchMediaImages failed")
            attemptsLeft = if (response.isTransient()) attemptsLeft - 1 else 0
            if (attemptsLeft > 0) delay(MEDIA_RETRY_DELAY_MS)
        }
        return emptyMap()
    }

    /**
     * The featured image id of each post in [ids], for posts that have one. Ids missing from the
     * result either have no featured image, don't exist on [endpointType], or couldn't be fetched -
     * the caller can't tell those apart and shouldn't need to, since all three mean "no image".
     *
     * [PostListParams.perPage] is set explicitly, because the server's default of 10 would silently
     * truncate a larger batch, and ids are chunked to the server's per_page maximum of 100, above
     * which the request is rejected outright with `rest_invalid_param`.
     *
     * Posts and pages live on separate endpoints, so a caller holding a mix of both calls this once
     * per [endpointType].
     */
    suspend fun fetchFeaturedMediaIds(
        site: SiteModel,
        endpointType: PostEndpointType,
        ids: List<Long>,
    ): Map<Long, Long> {
        if (ids.isEmpty()) return emptyMap()
        val client = wpApiClientProvider.getWpApiClient(site)
        val result = mutableMapOf<Long, Long>()
        for (chunk in ids.distinct().chunked(PER_PAGE.toInt())) {
            val response = client.request {
                it.posts().filterListWithViewContext(
                    endpointType,
                    PostListParams(include = chunk, perPage = chunk.size.toUInt()),
                    listOf(
                        SparseAnyPostFieldWithViewContext.ID,
                        SparseAnyPostFieldWithViewContext.FEATURED_MEDIA,
                    ),
                )
            }
            if (response is WpRequestResult.Success) {
                result += response.response.data.mapNotNull { post ->
                    val mediaId = post.featuredMedia?.takeIf { it != NO_FEATURED_MEDIA }
                    post.id?.let { id -> mediaId?.let { id to it } }
                }
            } else {
                // The wordpress-rs client already logged the status, method and URL through
                // wpRsErrorLogger; this only names which call it was.
                AppLog.w(AppLog.T.POSTS, "fetchFeaturedMediaIds ($endpointType) failed")
            }
        }
        return result
    }

    /**
     * Whether a second attempt could plausibly succeed: a 5xx, a timeout or a network failure -
     * wordpress-rs reports a connection dropped mid-response as `GenericError` and an unreachable
     * route as `HttpError`. Auth, permission, not-found, parse and rate-limit failures don't clear.
     */
    private fun WpRequestResult<*>.isTransient(): Boolean = when (this) {
        is WpRequestResult.RequestExecutionFailed ->
            reason is RequestExecutionErrorReason.ConnectionError ||
                reason is RequestExecutionErrorReason.HttpTimeoutError ||
                reason is RequestExecutionErrorReason.GenericError ||
                reason is RequestExecutionErrorReason.HttpError ||
                statusCode.isServerError()
        is WpRequestResult.WpError -> statusCode.isServerError()
        is WpRequestResult.InvalidHttpStatusCode -> statusCode.isServerError()
        is WpRequestResult.UnknownError -> statusCode.isServerError()
        else -> false
    }

    private fun UInt?.isServerError(): Boolean = this != null && this in HTTP_SERVER_ERRORS

    /**
     * Fetches display names for the given [userIds] in one network call
     * per page-sized batch, returning a map of user ID to
     * display name. IDs already in the local cache are returned
     * immediately without a network round-trip.
     */
    suspend fun fetchUserDisplayNames(
        site: SiteModel,
        userIds: List<Long>
    ): Map<Long, String> {
        val result = mutableMapOf<Long, String>()
        val uncached = mutableListOf<Long>()
        for (id in userIds) {
            val cached = userNameCache[userCacheKey(site, id)]
            if (cached != null) result[id] = cached else uncached.add(id)
        }
        if (uncached.isEmpty()) return result

        val client = wpApiClientProvider.getWpApiClient(site)
        // Chunked for the same reason as fetchMediaImages: `include` doesn't lift the page size.
        for (chunk in uncached.chunked(PER_PAGE.toInt())) {
            val response = client.request {
                it.users().listWithViewContext(
                    UserListParams(include = chunk, perPage = PER_PAGE)
                )
            }
            when (response) {
                is WpRequestResult.Success -> {
                    for (user in response.response.data) {
                        userNameCache[userCacheKey(site, user.id)] = user.name
                        result[user.id] = user.name
                    }
                }
                else -> {
                    val msg =
                        (response as? WpRequestResult.WpError<*>)
                            ?.errorMessage
                    AppLog.w(
                        AppLog.T.POSTS,
                        "fetchUserDisplayNames failed: $msg"
                    )
                }
            }
        }
        return result
    }

    /**
     * Fetches term names for the given [termIds] using the `include`
     * parameter, returning a map of term ID to name. IDs already in the
     * local cache are returned immediately without a network round-trip.
     *
     * Returns `null` if a request failed, rather than the names it did
     * manage to read: a short map otherwise reads as "the site no
     * longer has those terms", and a caller that stores it would drop
     * tags the post really has.
     *
     * Tag names it fetches are also kept in [RsTagNameStore] (see
     * [cacheTermNames]), so a post can be opened offline later.
     */
    suspend fun fetchTermNames(
        site: SiteModel,
        termIds: List<Long>,
        endpointType: TermEndpointType,
    ): Map<Long, String>? =
        (lookupTermNames(site, termIds, endpointType) as? TermNamesResult.Found)?.names

    /** [fetchTermNames], but a failure keeps why, so a dropped connection can be told from a refusal. */
    suspend fun lookupTermNames(
        site: SiteModel,
        termIds: List<Long>,
        endpointType: TermEndpointType,
    ): TermNamesResult {
        val cache = termCache(endpointType)
        val result = mutableMapOf<Long, String>()
        val uncached = mutableListOf<Long>()
        for (id in termIds) {
            val cached = cache[termCacheKey(site, id)]
            if (cached != null) result[id] = cached else uncached.add(id)
        }
        if (uncached.isEmpty()) return TermNamesResult.Found(result)

        val client = wpApiClientProvider.getWpApiClient(site)
        // Chunked for the same reason as fetchMediaImages: `include` doesn't lift the page size, and
        // a list loaded many pages deep can carry enough ids to make one URL too long for the server.
        val failure = uncached.chunked(PER_PAGE.toInt()).firstNotNullOfOrNull { chunk ->
            fetchTermChunk(client, site, endpointType, chunk, result)
        }
        return failure ?: TermNamesResult.Found(result)
    }

    /**
     * Adds the chunk's names to [into], or returns why a request failed. A chunk fits one page, but a
     * server can still answer with a smaller page than asked, so the remaining pages are followed:
     * stopping at the first would quietly drop names, and the post's save would then drop those tags.
     */
    private suspend fun fetchTermChunk(
        client: WpApiClient,
        site: SiteModel,
        endpointType: TermEndpointType,
        chunk: List<Long>,
        into: MutableMap<Long, String>,
    ): TermNamesResult.Failed? {
        var params: TermListParams? = TermListParams(include = chunk, perPage = PER_PAGE)
        var failure: TermNamesResult.Failed? = null
        while (params != null) {
            val currentParams = params
            val response = client.request { it.terms().listWithViewContext(endpointType, currentParams) }
            params = null
            when (response) {
                is WpRequestResult.Success -> {
                    // Each page's names are correct on their own, so they're kept even if a later one fails.
                    val names = response.response.data.associate { it.id to it.name }
                    cacheTermNames(site, endpointType, names)
                    into.putAll(names)
                    params = response.response.nextPageParams
                }
                is WpRequestResult.RequestExecutionFailed -> {
                    AppLog.w(AppLog.T.POSTS, "fetchTermNames failed: ${response.reason}")
                    failure = TermNamesResult.Failed(response.reason)
                }
                else -> {
                    val msg = (response as? WpRequestResult.WpError<*>)?.errorMessage
                    AppLog.w(AppLog.T.POSTS, "fetchTermNames failed: $msg")
                    failure = TermNamesResult.Failed(reason = null)
                }
            }
        }
        return failure
    }

    /**
     * Every term name the client reads goes through here. Tag names are also stored on the device,
     * so a post can be opened offline with its tags.
     */
    private suspend fun cacheTermNames(
        site: SiteModel,
        endpointType: TermEndpointType,
        namesById: Map<Long, String>
    ) {
        val cache = termCache(endpointType)
        namesById.forEach { (id, name) -> cache[termCacheKey(site, id)] = name }
        if (endpointType is TermEndpointType.Tags) tagNameStore.save(site, namesById)
    }

    /**
     * Fetches a page of users for the given site, returning an
     * [AuthorPage] with the authors and optional next-page params.
     * Results are also cached in [userNameCache].
     */
    suspend fun fetchSiteAuthors(
        site: SiteModel,
        params: UserListParams = UserListParams(
            include = emptyList(),
            perPage = AUTHORS_PER_PAGE
        ),
    ): AuthorPage {
        val client = wpApiClientProvider.getWpApiClient(site)
        val response = client.request {
            it.users().listWithViewContext(params)
        }
        return when (response) {
            is WpRequestResult.Success -> {
                val authors =
                    response.response.data.map { user ->
                        userNameCache[userCacheKey(site, user.id)] = user.name
                        AuthorInfo(
                            id = user.id,
                            name = user.name
                        )
                    }
                AuthorPage(
                    authors = authors,
                    nextPageParams =
                        response.response.nextPageParams,
                )
            }
            else -> {
                val msg =
                    (response as? WpRequestResult.WpError<*>)
                        ?.errorMessage
                AppLog.w(
                    AppLog.T.POSTS,
                    "fetchSiteAuthors failed: $msg"
                )
                AuthorPage(
                    authors = emptyList(),
                    nextPageParams = null,
                )
            }
        }
    }

    /**
     * Up to two users who have published [postType] - enough to tell one author from several - or null
     * if the site couldn't say.
     */
    @Suppress("TooGenericExceptionCaught")
    suspend fun fetchPublishedAuthorIds(site: SiteModel, postType: String): List<Long>? {
        val response = try {
            wpApiClientProvider.getWpApiClient(site).request {
                it.users().filterListWithViewContext(
                    UserListParams(
                        perPage = 2u,
                        hasPublishedPosts = WpApiParamUsersHasPublishedPosts.PostTypes(listOf(postType))
                    ),
                    listOf(SparseUserFieldWithViewContext.ID)
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.e(AppLog.T.POSTS, "fetchPublishedAuthorIds failed for $postType", e)
            null
        }
        val ids = (response as? WpRequestResult.Success)?.response?.data?.mapNotNull { it.id }
        if (response != null && ids == null) {
            AppLog.w(AppLog.T.POSTS, "fetchPublishedAuthorIds failed for $postType")
        }
        return ids
    }

    /**
     * Fetches a single page of terms for the given
     * [endpointType]. Pass [nextPageParams] to fetch
     * subsequent pages. Also populates the name cache.
     */
    suspend fun fetchTermsPage(
        site: SiteModel,
        endpointType: TermEndpointType,
        search: String? = null,
        nextPageParams: TermListParams? = null,
    ): TermsPageResult {
        val client = wpApiClientProvider.getWpApiClient(site)
        val params = nextPageParams ?: TermListParams(
            perPage = PER_PAGE,
            search = search,
        )
        val response = client.request {
            it.terms().listWithViewContext(
                endpointType, params
            )
        }
        return when (response) {
            is WpRequestResult.Success -> {
                val terms = response.response.data
                cacheTermNames(site, endpointType, terms.associate { it.id to it.name })
                TermsPageResult(
                    terms = terms,
                    nextPageParams =
                        response.response.nextPageParams,
                )
            }
            else -> {
                val msg = (response
                    as? WpRequestResult.WpError<*>)
                    ?.errorMessage
                AppLog.w(
                    AppLog.T.POSTS,
                    "fetchTermsPage failed: $msg"
                )
                throw TermsFetchException(msg)
            }
        }
    }

    data class TermsPageResult(
        val terms: List<AnyTermWithViewContext>,
        val nextPageParams: TermListParams?,
    )

    class TermsFetchException(message: String?) :
        Exception(message ?: "Failed to fetch terms")

    /**
     * Creates a new term and returns its ID, or null on
     * failure. Also populates the name cache.
     */
    suspend fun createTerm(
        site: SiteModel,
        endpointType: TermEndpointType,
        name: String,
        parentId: Long? = null,
    ): Long? {
        val client = wpApiClientProvider.getWpApiClient(site)
        val response = client.request {
            it.terms().create(
                endpointType,
                TermCreateParams(
                    name = name,
                    parent = parentId
                )
            )
        }
        return when (response) {
            is WpRequestResult.Success -> {
                val term = response.response.data
                cacheTermNames(site, endpointType, mapOf(term.id to term.name))
                term.id
            }
            else -> {
                val msg =
                    (response as? WpRequestResult.WpError<*>)
                        ?.errorMessage
                AppLog.w(
                    AppLog.T.POSTS,
                    "createTerm failed: $msg"
                )
                null
            }
        }
    }

    /**
     * Fetches the post formats supported by the site's active
     * theme. Returns [DEFAULT_POST_FORMATS] on failure or when
     * the theme does not declare format support.
     *
     * The request itself lives in FluxC, so that the legacy
     * `SiteStore.fetchPostFormats` path reads the same thing
     * this screen does.
     */
    suspend fun fetchSitePostFormats(
        site: SiteModel,
    ): List<PostFormat> {
        val result =
            siteRsApiRestClient.fetchPostFormatSlugs(site)
        return when (result) {
            is PostFormatSlugsResult.Success ->
                result.slugs
                    ?.map { slugToPostFormat(it) }
                    ?.distinct()
                    ?: DEFAULT_POST_FORMATS

            is PostFormatSlugsResult.Failure -> {
                AppLog.w(
                    AppLog.T.POSTS,
                    "fetchSitePostFormats failed: " +
                        result.error.message
                )
                DEFAULT_POST_FORMATS
            }
        }
    }

    private fun slugToPostFormat(slug: String): PostFormat =
        SLUG_TO_FORMAT[slug] ?: PostFormat.Custom(slug)

    private fun mediaCacheKey(site: SiteModel, mediaId: Long): String =
        "${site.id}:$mediaId"

    private fun userCacheKey(site: SiteModel, userId: Long): String = "${site.id}:$userId"

    private fun termCacheKey(site: SiteModel, termId: Long): String = "${site.id}:$termId"

    /**
     * Reads the source URL and the available renders off the media
     * object. The `mediaDetails` handle is owned by the response, so
     * this has to be called while the response is still alive.
     */
    private fun MediaWithEditContext.toMediaImage(): MediaImage {
        val details = (mediaDetails.parseAsMimeType(mimeType)
            as? MediaDetailsPayload.Image)?.v1
        val sizes = details?.sizes.orEmpty()
            .map { (_, size) ->
                ScaledSize(
                    size.width.toInt(),
                    size.height.toInt(),
                    size.sourceUrl,
                )
            }
            .sortedBy { it.width }
        return MediaImage(
            sourceUrl = sourceUrl,
            sourceWidth = details?.width?.toInt() ?: 0,
            sourceHeight = details?.height?.toInt() ?: 0,
            sizes = sizes,
        )
    }

    private fun termCache(
        endpointType: TermEndpointType,
    ): ConcurrentHashMap<String, String> =
        if (endpointType is TermEndpointType.Categories) {
            categoryNameCache
        } else {
            tagNameCache
        }

    companion object {
        internal const val AUTHORS_PER_PAGE: UInt = 20u
        private const val PER_PAGE = 100u

        /** How the REST API spells "this post has no featured image". */
        private const val NO_FEATURED_MEDIA = 0L

        private const val MEDIA_CACHE_MAX_ENTRIES = 500
        private const val MEDIA_CACHE_CAPACITY = 64
        private const val MEDIA_CACHE_LOAD_FACTOR = 0.75f

        private const val MEDIA_ATTEMPTS = 2
        private const val MEDIA_RETRY_DELAY_MS = 500L
        private val HTTP_SERVER_ERRORS = 500u..599u

        private val SLUG_TO_FORMAT = mapOf(
            "standard" to PostFormat.Standard,
            "aside" to PostFormat.Aside,
            "audio" to PostFormat.Audio,
            "chat" to PostFormat.Chat,
            "gallery" to PostFormat.Gallery,
            "image" to PostFormat.Image,
            "link" to PostFormat.Link,
            "quote" to PostFormat.Quote,
            "status" to PostFormat.Status,
            "video" to PostFormat.Video,
        )

        val DEFAULT_POST_FORMATS =
            SLUG_TO_FORMAT.values.toList()
    }
}
