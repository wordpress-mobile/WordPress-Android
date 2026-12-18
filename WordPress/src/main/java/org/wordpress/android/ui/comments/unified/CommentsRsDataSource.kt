package org.wordpress.android.ui.comments.unified

import kotlinx.coroutines.CancellationException
import org.wordpress.android.fluxc.model.CommentStatus
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.fluxc.network.rest.wpapi.rs.WpApiClientProvider
import org.wordpress.android.util.AppLog
import rs.wordpress.api.kotlin.WpComApiClient
import rs.wordpress.api.kotlin.WpRequestResult
import uniffi.wp_api.CommentCreateParams
import uniffi.wp_api.CommentDeleteParams
import uniffi.wp_api.CommentListParams
import uniffi.wp_api.CommentRetrieveParams
import uniffi.wp_api.CommentUpdateParams
import uniffi.wp_api.CommentWithEditContext
import uniffi.wp_api.CommentWithViewContext
import uniffi.wp_api.PostEndpointType
import uniffi.wp_api.PostListParams
import uniffi.wp_api.RequestExecutionErrorReason
import uniffi.wp_api.SparseAnyPostFieldWithViewContext
import uniffi.wp_api.UniffiWpApiClient
import uniffi.wp_api.UserAvatarSize
import uniffi.wp_api.WpErrorCode
import uniffi.wp_api.WpApiParamCommentsOrderBy
import uniffi.wp_api.WpApiParamCommentsStatus
import uniffi.wp_api.WpApiParamOrder
import java.util.Date
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import uniffi.wp_api.CommentType
import uniffi.wp_api.CommentStatus as RsCommentStatus

/**
 * Comment CRUD and list paging against the wordpress-rs `/wp/v2/comments` endpoint, used by the
 * unified comment detail and rs comment list screens. Works on WP.com and self-hosted
 * application-password sites — the same sites the postsrs/pagesrs screens support.
 *
 * Liking is the exception to that reach: comment likes have no `wp/v2` equivalent, so
 * [setCommentLiked] and [fetchLikeState] go through the WordPress.com `reader_likes` endpoints
 * (keyed by WP.com site id) via [wpComApiClient] instead, and only work on a site reached over the
 * WP.com REST API. The detail screen hides the like control on the rest.
 */
@Singleton
class CommentsRsDataSource @Inject constructor(
    private val wpApiClientProvider: WpApiClientProvider,
    private val wpComApiClient: WpComApiClient
) {
    // Keyed by (local site id, post id): post ids are only unique per site, and this is a
    // singleton shared across site switches. An empty value is a negative-cache entry for ids
    // whose title can't be resolved (custom post types, non-published posts).
    private val postTitleCache = ConcurrentHashMap<Pair<Int, Long>, String>()

    // Bumped by [clearPostTitles]: a fetch already in flight when the user cleared would
    // otherwise re-poison the cache with its pre-clear "not found" results.
    @Volatile
    private var unresolvedCacheGeneration = 0

    /** A comment mapped from [CommentWithViewContext], shared by the detail and list screens. */
    data class RsComment(
        val remoteCommentId: Long,
        // The commenter's WP user id (0 when anonymous), and the parent comment id (0 when
        // top-level). Both feed the Unreplied tab's client-side threading — the view context has
        // no author email, so "is this reply mine?" is a user-id comparison.
        val authorId: Long = 0,
        val parentId: Long = 0,
        val authorName: String,
        val authorAvatarUrl: String,
        val dateGmt: Date,
        val contentHtml: String,
        val url: String,
        val postId: Long,
        val status: CommentStatus,
        /**
         * The status as the server sent it. [status] collapses anything the app does not model
         * onto [CommentStatus.ALL], whose label is the word "All"; this keeps the real value so
         * a custom status can be shown verbatim.
         */
        val rawStatus: String = "",
        val authorUrl: String = "",
        // Edit context only (see [getComment]); blank otherwise.
        val authorEmail: String = "",
        val authorIp: String = "",
        /** A pingback or trackback, whose "author" is the linking site rather than a person. */
        val isPingback: Boolean = false
    )

    /** Result of a write request, carrying the server error message when one is available. */
    sealed interface RsResult {
        object Success : RsResult
        data class Error(val message: String?) : RsResult
    }

    /** Result of fetching one page of the comment list. */
    sealed interface RsCommentsPageResult {
        data class Success(
            val comments: List<RsComment>,
            /** Ready-made params for the next page; null when this was the last page. */
            val nextPageParams: CommentListParams?
        ) : RsCommentsPageResult

        /**
         * [reason] is set when the request failed before a response came back (offline, DNS,
         * TLS, rejected credentials); [errorCode] when the server answered with a WP error
         * envelope. Together they let the caller classify the failure the same way the post and
         * page lists do from a thrown exception - a rejected credential can arrive either way.
         */
        data class Error(
            val message: String?,
            val reason: RequestExecutionErrorReason? = null,
            val errorCode: WpErrorCode? = null
        ) : RsCommentsPageResult
    }

    /**
     * [withEditContext] (moderators only) adds the author's email and IP; if the server refuses it, this
     * falls back to the view context rather than failing the load.
     */
    suspend fun getComment(
        site: SiteModel,
        commentId: Long,
        withEditContext: Boolean = false
    ): RsComment? = safe(errorValue = null) {
        val client = wpApiClientProvider.getWpApiClient(site)
        if (withEditContext) {
            when (
                val result = client.request {
                    it.comments().retrieveWithEditContext(commentId, CommentRetrieveParams())
                }
            ) {
                is WpRequestResult.Success -> return@safe result.response.data.toRsComment()
                is WpRequestResult.WpError -> Unit
                else -> return@safe null
            }
        }
        when (
            val result = client.request {
                it.comments().retrieveWithViewContext(commentId, CommentRetrieveParams())
            }
        ) {
            is WpRequestResult.Success -> result.response.data.toRsComment()
            else -> null
        }
    }

    /**
     * Fetches a comment's editable state for pre-filling the edit screen. Uses the edit context —
     * unlike the view context, it returns the raw (unrendered) content and the author email.
     * Requires the `edit_comment` capability; a denial returns null, which the editor surfaces
     * as its load-error snackbar.
     */
    suspend fun getCommentForEdit(site: SiteModel, commentId: Long): RsEditedComment? = safe(errorValue = null) {
        val client = wpApiClientProvider.getWpApiClient(site)
        when (
            val result = client.request {
                it.comments().retrieveWithEditContext(commentId, CommentRetrieveParams())
            }
        ) {
            is WpRequestResult.Success -> result.response.data.toRsEditedComment()
            else -> null
        }
    }

    /**
     * Fetches one page of the site's comments. Pass [firstPageParams] for the first page and the
     * previous page's [RsCommentsPageResult.Success.nextPageParams] for subsequent pages.
     */
    suspend fun fetchCommentsPage(site: SiteModel, params: CommentListParams): RsCommentsPageResult =
        safe(errorValue = RsCommentsPageResult.Error(null)) {
            val client = wpApiClientProvider.getWpApiClient(site)
            when (val result = client.request { it.comments().listWithViewContext(params) }) {
                is WpRequestResult.Success -> RsCommentsPageResult.Success(
                    comments = result.response.data.map { it.toRsComment() },
                    nextPageParams = result.response.nextPageParams
                )
                is WpRequestResult.WpError ->
                    RsCommentsPageResult.Error(result.errorMessage, errorCode = result.errorCode)
                is WpRequestResult.RequestExecutionFailed -> RsCommentsPageResult.Error(null, result.reason)
                else -> RsCommentsPageResult.Error(null)
            }
        }

    fun firstPageParams(status: WpApiParamCommentsStatus?, search: String? = null): CommentListParams =
        CommentListParams(
            perPage = COMMENTS_PAGE_SIZE,
            search = search,
            status = status,
            orderby = WpApiParamCommentsOrderBy.DATE_GMT,
            order = WpApiParamOrder.DESC
        )

    /**
     * Fetches post titles for the given [postIds] in batched sparse-field network calls, returning
     * a map of post id to rendered title. Ids already cached skip the network round-trip.
     * (List rows show "author commented on {post}", but the comment payload only has the post id.)
     *
     * Comments can be attached to posts or pages, so unresolved ids fall back to the pages
     * endpoint. Ids neither endpoint returns (custom post types, non-published posts) resolve to
     * an empty title and are negative-cached so they aren't re-requested on every page load.
     */
    suspend fun fetchPostTitles(site: SiteModel, postIds: List<Long>): Map<Long, String> {
        val result = mutableMapOf<Long, String>()
        val uncached = mutableListOf<Long>()
        for (id in postIds.distinct()) {
            val cached = postTitleCache[site.id to id]
            if (cached != null) result[id] = cached else uncached.add(id)
        }
        if (uncached.isEmpty()) return result

        safe(errorValue = Unit) {
            val generation = unresolvedCacheGeneration
            val postsSucceeded = fetchTitlesFromEndpoint(site, PostEndpointType.Posts, uncached, result)
            val remaining = uncached.filter { it !in result }
            val pagesSucceeded = if (remaining.isEmpty()) {
                true
            } else {
                fetchTitlesFromEndpoint(site, PostEndpointType.Pages, remaining, result)
            }
            // Only when both endpoints succeeded are the leftover ids genuinely unresolvable
            // (custom post types, non-published posts) rather than a transient failure — and
            // only when no clear happened mid-flight, so pre-clear results can't re-poison it.
            if (postsSucceeded && pagesSucceeded && generation == unresolvedCacheGeneration) {
                for (id in uncached.filter { it !in result }) {
                    postTitleCache[site.id to id] = ""
                    result[id] = ""
                }
            }
        }
        return result
    }

    /**
     * Forgets all cached titles for [site] so they're re-fetched, e.g. on a user-initiated
     * refresh — a post that wasn't published when first seen may be by now, and a resolved
     * title may have been renamed since it was cached. Fetches are batched, so re-resolving a
     * page of titles costs a single request.
     */
    fun clearPostTitles(site: SiteModel) {
        unresolvedCacheGeneration++
        postTitleCache.entries.removeIf { it.key.first == site.id }
    }

    /**
     * Fetches titles for [ids] from [endpointType] into [into] (and the cache), returning whether
     * every request succeeded. [PostListParams.perPage] is set explicitly (the server default of
     * 10 would silently truncate larger batches) and ids are chunked to the server's per_page
     * maximum of 100 (a larger value is rejected outright with `rest_invalid_param`).
     */
    private suspend fun fetchTitlesFromEndpoint(
        site: SiteModel,
        endpointType: PostEndpointType,
        ids: List<Long>,
        into: MutableMap<Long, String>
    ): Boolean {
        val client = wpApiClientProvider.getWpApiClient(site)
        var allSucceeded = true
        for (chunk in ids.chunked(MAX_TITLES_PER_REQUEST)) {
            val response = client.request {
                it.posts().filterListWithViewContext(
                    endpointType,
                    PostListParams(include = chunk, perPage = chunk.size.toUInt()),
                    listOf(SparseAnyPostFieldWithViewContext.ID, SparseAnyPostFieldWithViewContext.TITLE)
                )
            }
            if (response is WpRequestResult.Success) {
                for (post in response.response.data) {
                    val id = post.id ?: continue
                    val title = post.title?.rendered.orEmpty()
                    postTitleCache[site.id to id] = title
                    into[id] = title
                }
            } else {
                val message = (response as? WpRequestResult.WpError<*>)?.errorMessage
                AppLog.w(AppLog.T.COMMENTS, "fetchPostTitles ($endpointType) failed: $message")
                allSucceeded = false
            }
        }
        return allSucceeded
    }

    suspend fun updateStatus(site: SiteModel, commentId: Long, status: CommentStatus): RsResult =
        write(site) { it.comments().update(commentId, CommentUpdateParams(status = status.toRsCommentStatus())) }

    /** Editable author-identity fields, applied to the comment record for any comment. */
    data class CommentAuthor(val name: String, val email: String, val url: String)

    /**
     * A comment's editable state (edit context): the edit screen's pre-fill and the server's
     * post-save echo. Mirroring the echo (rather than the values that were sent) into the FluxC
     * cache keeps the cache faithful when the server normalises fields — e.g. content passes
     * through KSES filtering.
     */
    data class RsEditedComment(
        val authorName: String,
        val authorEmail: String,
        val authorUrl: String,
        val contentRaw: String
    )

    /** Result of editing a comment, carrying the server's resulting state on success. */
    sealed interface RsEditResult {
        data class Success(val comment: RsEditedComment) : RsEditResult
        data class Error(val message: String?) : RsEditResult
    }

    /** Edits a comment's body and author identity, returning the state the server stored. */
    suspend fun updateComment(
        site: SiteModel,
        commentId: Long,
        content: String,
        author: CommentAuthor
    ): RsEditResult = safe(errorValue = RsEditResult.Error(null)) {
        val client = wpApiClientProvider.getWpApiClient(site)
        val result = client.request {
            it.comments().update(
                commentId,
                CommentUpdateParams(
                    content = content,
                    authorName = author.name,
                    authorEmail = author.email,
                    authorUrl = author.url
                )
            )
        }
        when (result) {
            is WpRequestResult.Success -> RsEditResult.Success(result.response.data.toRsEditedComment())
            is WpRequestResult.WpError -> RsEditResult.Error(result.errorMessage)
            else -> RsEditResult.Error(null)
        }
    }

    private fun CommentWithEditContext.toRsEditedComment() = RsEditedComment(
        authorName = authorName,
        authorEmail = authorEmail,
        authorUrl = authorUrl,
        contentRaw = content.raw
    )

    suspend fun delete(site: SiteModel, commentId: Long): RsResult =
        write(site) { it.comments().delete(commentId, CommentDeleteParams()) }

    suspend fun createReply(
        site: SiteModel,
        postId: Long,
        parentCommentId: Long,
        content: String
    ): RsResult = write(site) {
        it.comments().create(CommentCreateParams(post = postId, parent = parentCommentId, content = content))
    }

    /** Result of a restore, carrying the status the comment actually came back as. */
    sealed interface RsRestoreResult {
        data class Success(val status: CommentStatus) : RsRestoreResult
        data class Error(val message: String?) : RsRestoreResult
    }

    /**
     * Lifts a comment out of spam or the bin, returning the status it came back as.
     *
     * Deliberately not a plain `status=approve` write: core restores a comment to whatever it was
     * before it was spammed or binned, so forcing "approve" would silently publish a comment that
     * was only ever pending. Sending `unspam`/`untrash` lets core decide, and fires the hooks a
     * bare status write skips.
     *
     * The action is not idempotent - untrashing something already out of the bin would downgrade
     * it - so the current status is probed first and a comment that has already moved on is
     * reported rather than written to.
     */
    suspend fun restore(site: SiteModel, commentId: Long): RsRestoreResult =
        safe(errorValue = RsRestoreResult.Error(null)) {
            val current = getComment(site, commentId)
                ?: return@safe RsRestoreResult.Error(null)
            val restoreValue = when (current.status) {
                CommentStatus.SPAM -> UNSPAM_STATUS
                CommentStatus.TRASH -> UNTRASH_STATUS
                // Someone else already restored it; report where it landed and write nothing.
                else -> return@safe RsRestoreResult.Success(current.status)
            }
            val params = CommentUpdateParams(status = RsCommentStatus.Custom(restoreValue))
            when (val result = wpApiClientProvider.getWpApiClient(site)
                .request { it.comments().update(commentId, params) }) {
                is WpRequestResult.Success ->
                    RsRestoreResult.Success(result.response.data.status.toAppCommentStatus())
                is WpRequestResult.WpError -> RsRestoreResult.Error(result.errorMessage)
                else -> RsRestoreResult.Error(null)
            }
        }

    /** Result of liking or unliking a comment. */
    sealed interface RsLikeResult {
        /** [isLiked] is the state the server reports the comment is in after the write. */
        data class Success(val isLiked: Boolean) : RsLikeResult
        data class Error(val message: String?) : RsLikeResult
    }

    /**
     * Likes or unlikes a comment on a WordPress.com-reached site, returning the like state the
     * server settled on.
     *
     * These are `/rest/v1.1` WP.com routes rather than `wp/v2` ones, so unlike the rest of this
     * class they need a WP.com site id and don't work on a self-hosted application-password site.
     * They are not Reader-scoped despite living under `reader_likes` upstream: both take a site and
     * a comment id, so the moderation screens can use them too.
     */
    suspend fun setCommentLiked(site: SiteModel, commentId: Long, liked: Boolean): RsLikeResult =
        safe(errorValue = RsLikeResult.Error(null)) {
            val siteId = site.siteId.toULong()
            val result = if (liked) {
                // The response owns its handle, so read `data` out before the lambda returns.
                wpComApiClient.request { it.readerLikes().likeComment(siteId, commentId).data }
            } else {
                wpComApiClient.request { it.readerLikes().unlikeComment(siteId, commentId).data }
            }
            when (result) {
                // The endpoint can answer 200 with `success: false`, so what counts is whether the
                // comment ended up in the asked-for state: it reports failure for an unlike of a
                // comment that wasn't liked, which leaves the comment exactly as the tap intended.
                is WpRequestResult.Success -> if (result.response.iLike == liked) {
                    RsLikeResult.Success(result.response.iLike)
                } else {
                    RsLikeResult.Error(null)
                }
                is WpRequestResult.WpError -> RsLikeResult.Error(result.errorMessage)
                else -> RsLikeResult.Error(null)
            }
        }

    /**
     * Whether the current user has liked [commentId], or null when it couldn't be determined
     * (the request failed, or the site isn't reached over the WP.com REST API).
     */
    suspend fun fetchLikeState(site: SiteModel, commentId: Long): Boolean? = safe(errorValue = null) {
        val result = wpComApiClient.request {
            it.readerLikes().getCommentLikeState(site.siteId.toULong(), commentId).data
        }
        (result as? WpRequestResult.Success)?.response?.iLike
    }

    /**
     * How many replies a comment has, or null when the count could not be determined.
     */
    suspend fun fetchReplyCount(site: SiteModel, commentId: Long): Int? = countComments(
        site,
        CommentListParams(perPage = COUNT_PAGE_SIZE, parent = listOf(commentId), status = WpApiParamCommentsStatus.Any)
    )

    /** Approved comments from [authorEmail], as wp-admin counts them; filtering by email needs moderation. */
    suspend fun fetchAuthorCommentCount(site: SiteModel, authorEmail: String): Int? =
        countComments(site, CommentListParams(perPage = COUNT_PAGE_SIZE, authorEmail = authorEmail))

    /** Null when unreadable: core only exposes users with published posts unless the caller can list users. */
    suspend fun fetchUserBio(site: SiteModel, userId: Long): String? = safe(errorValue = null) {
        val result = wpApiClientProvider.getWpApiClient(site)
            .request { it.users().retrieveWithViewContext(userId) }
        (result as? WpRequestResult.Success)?.response?.data?.description
    }

    /** Reads the `X-WP-Total` header rather than the body, so only one row is transferred. */
    private suspend fun countComments(site: SiteModel, params: CommentListParams): Int? = safe(errorValue = null) {
        val result = wpApiClientProvider.getWpApiClient(site)
            .request { it.comments().listWithViewContext(params) }
        (result as? WpRequestResult.Success)?.response?.headerMap?.wpTotal()?.toInt()
    }

    private suspend fun write(site: SiteModel, request: suspend (UniffiWpApiClient) -> Any): RsResult =
        safe(errorValue = RsResult.Error(null)) {
            val client = wpApiClientProvider.getWpApiClient(site)
            when (val result = client.request(request)) {
                is WpRequestResult.Success -> RsResult.Success
                is WpRequestResult.WpError -> RsResult.Error(result.errorMessage)
                else -> RsResult.Error(null)
            }
        }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun <R> safe(errorValue: R, block: suspend () -> R): R = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppLog.e(AppLog.T.COMMENTS, "wordpress-rs comment request failed", e)
        errorValue
    }

    companion object {
        internal const val COMMENTS_PAGE_SIZE = 30u
        private const val COUNT_PAGE_SIZE = 1u
        private const val UNSPAM_STATUS = "unspam"
        private const val UNTRASH_STATUS = "untrash"
        private const val MAX_TITLES_PER_REQUEST = 100
    }
}

internal fun CommentWithViewContext.toRsComment() = CommentsRsDataSource.RsComment(
    remoteCommentId = id,
    authorId = author,
    parentId = parent,
    authorName = authorName,
    authorAvatarUrl = pickAvatarUrl(),
    // dateGmt is a UTC java.util.Date (an absolute instant), so relative-time formatting is
    // correct regardless of the site's timezone — unlike the offset-less local `date` field.
    // 0.8.0 types the comment date as nullable; a comment realistically always has one, so fall
    // back to the epoch if it is ever absent rather than propagate nullability through the model.
    dateGmt = dateGmt ?: Date(0),
    contentHtml = content.rendered,
    url = link,
    postId = post,
    status = status.toAppCommentStatus(),
    rawStatus = status.rawValue(),
    authorUrl = authorUrl,
    isPingback = commentType.isPingback()
)

private fun CommentWithEditContext.toRsComment() = CommentsRsDataSource.RsComment(
    remoteCommentId = id,
    authorId = author,
    parentId = parent,
    authorName = authorName,
    authorAvatarUrl = authorAvatarUrls.orEmpty().pickAvatarUrl(),
    dateGmt = dateGmt ?: Date(0),
    contentHtml = content.rendered,
    url = link,
    postId = post,
    status = status.toAppCommentStatus(),
    rawStatus = status.rawValue(),
    authorUrl = authorUrl,
    authorEmail = authorEmail,
    authorIp = authorIp,
    isPingback = commentType.isPingback()
)

private fun CommentType.isPingback() = this == CommentType.Pingback || this == CommentType.Trackback

// Sites with "Show Avatars" disabled omit the avatar URLs field entirely.
internal fun CommentWithViewContext.pickAvatarUrl(): String = authorAvatarUrls.orEmpty().pickAvatarUrl()

private fun Map<UserAvatarSize, String?>.pickAvatarUrl(): String =
    (this[UserAvatarSize.Size96] ?: values.firstOrNull { !it.isNullOrEmpty() }).orEmpty()

internal fun CommentStatus.toRsCommentStatus(): RsCommentStatus = when (this) {
    CommentStatus.APPROVED -> RsCommentStatus.Approved
    CommentStatus.UNAPPROVED -> RsCommentStatus.Hold
    CommentStatus.SPAM -> RsCommentStatus.Spam
    CommentStatus.TRASH -> RsCommentStatus.Trash
    else -> RsCommentStatus.Approved
}

internal fun RsCommentStatus.rawValue(): String = when (this) {
    is RsCommentStatus.Approved -> "approved"
    is RsCommentStatus.Hold -> "hold"
    is RsCommentStatus.Spam -> "spam"
    is RsCommentStatus.Trash -> "trash"
    is RsCommentStatus.Custom -> v1
}

internal fun RsCommentStatus.toAppCommentStatus(): CommentStatus = when (this) {
    is RsCommentStatus.Approved -> CommentStatus.APPROVED
    is RsCommentStatus.Hold -> CommentStatus.UNAPPROVED
    is RsCommentStatus.Spam -> CommentStatus.SPAM
    is RsCommentStatus.Trash -> CommentStatus.TRASH
    else -> CommentStatus.ALL
}
