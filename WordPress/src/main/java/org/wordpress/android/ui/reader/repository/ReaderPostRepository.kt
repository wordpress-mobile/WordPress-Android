package org.wordpress.android.ui.reader.repository

import com.android.volley.VolleyError
import com.android.volley.toolbox.StringRequest
import com.wordpress.rest.RestRequest
import dagger.Reusable
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import org.wordpress.android.WordPress
import org.wordpress.android.WordPress.Companion.getRestClientUtilsV1_2
import org.wordpress.android.datasets.ReaderLikeTable
import org.wordpress.android.datasets.ReaderPostTable
import org.wordpress.android.datasets.ReaderTagTable
import org.wordpress.android.datasets.ReaderUserTable
import org.wordpress.android.fluxc.store.SiteStore
import org.wordpress.android.models.ReaderPost
import org.wordpress.android.models.ReaderPostList
import org.wordpress.android.models.ReaderTag
import org.wordpress.android.models.ReaderTagType
import org.wordpress.android.models.ReaderUserList
import org.wordpress.android.modules.APPLICATION_SCOPE
import org.wordpress.android.modules.IO_THREAD
import org.wordpress.android.networking.RestClientUtils
import org.wordpress.android.ui.bloggingprompts.BloggingPromptsPostTagProvider.Companion.BLOGGING_PROMPT_TAG
import org.wordpress.android.ui.prefs.AppPrefsWrapper
import org.wordpress.android.ui.reader.ReaderConstants
import org.wordpress.android.ui.reader.actions.ReaderActions.UpdateResult
import org.wordpress.android.ui.reader.actions.ReaderActions.UpdateResultListener
import org.wordpress.android.ui.reader.models.ReaderSimplePost
import org.wordpress.android.ui.reader.models.ReaderSimplePostList
import org.wordpress.android.ui.reader.repository.usecases.ParseDiscoverCardsJsonUseCase
import org.wordpress.android.ui.reader.repository.usecases.tags.GetFollowedTagsUseCase
import org.wordpress.android.ui.reader.sources.ReaderPostLocalSource
import org.wordpress.android.ui.reader.utils.ReaderUtils
import org.wordpress.android.util.AppLog
import org.wordpress.android.util.DateTimeUtils
import org.wordpress.android.util.JSONUtils
import org.wordpress.android.util.PerAppLocaleManager
import org.wordpress.android.util.UrlUtils
import org.wordpress.android.util.VolleyUtils
import java.util.Date
import java.util.function.Consumer
import javax.inject.Inject
import javax.inject.Named
import kotlin.random.Random

@Reusable
class ReaderPostRepository @Inject constructor(
    private val perAppLocaleManager: PerAppLocaleManager,
    private val localSource: ReaderPostLocalSource,
    private val getFollowedTagsUseCase: GetFollowedTagsUseCase,
    private val parseDiscoverCardsJsonUseCase: ParseDiscoverCardsJsonUseCase,
    private val appPrefsWrapper: AppPrefsWrapper,
    @Named(IO_THREAD) private val ioDispatcher: CoroutineDispatcher,
    @Named(APPLICATION_SCOPE) private val applicationScope: CoroutineScope,
    private val siteStore: SiteStore,
) {
    // runs on the app scope's dispatcher, under a supervisor of its own
    private val outlivingScope = CoroutineScope(applicationScope.coroutineContext.minusKey(Job) + SupervisorJob())

    fun requestPostsWithTag(
        tag: ReaderTag,
        updateAction: UpdateAction,
        resultListener: UpdateResultListener
    ) {
        if (routeDiscoverSubTab(tag, updateAction, resultListener)) return
        val path = getRelativeEndpointForTag(tag)
        if (path.isNullOrBlank()) {
            // saved posts are local, so there's nothing to request
            resultListener.onUpdateResult(if (tag.isBookmarked) UpdateResult.UNCHANGED else UpdateResult.FAILED)
            return
        }
        val sb = StringBuilder(path)

        // append #posts to retrieve
        sb.append("?number=").append(ReaderConstants.READER_MAX_POSTS_TO_REQUEST)

        // return newest posts first (this is the default, but make it explicit since it's important)
        sb.append("&order=DESC")

        // read before the oldest date, so a replace in between drops the older posts rather than adding them
        val replaceCount = getReplaceCountIfOlder(tag, updateAction)
        val beforeDate: String? = when (updateAction) {
            UpdateAction.REQUEST_OLDER -> {
                // request posts older than the oldest existing post with this tag
                ReaderPostTable.getOldestDateWithTag(tag)
            }

            UpdateAction.REQUEST_NEWER,
            UpdateAction.REQUEST_REFRESH -> null
        }

        if (!beforeDate.isNullOrBlank()) {
            sb.append("&before=").append(UrlUtils.urlEncode(beforeDate))
        }
        // lists don't show who liked a post, so only the single-post requests ask for "likes" meta
        sb.append("&meta=site")
        sb.append("&lang=").append(perAppLocaleManager.getCurrentLocaleLanguageCode())

        val listener = RestRequest.Listener { jsonObject: JSONObject? ->
            handleUpdatePostsResponse(tag, jsonObject, updateAction, resultListener, replaceCount = replaceCount)
        }

        val errorListener = RestRequest.ErrorListener { volleyError: VolleyError? ->
            AppLog.e(AppLog.T.READER, volleyError)
            resultListener.onUpdateResult(UpdateResult.FAILED)
        }

        getRestClientUtilsV1_2().get(sb.toString(), null, null, listener, errorListener)
    }

    fun requestPostsForBlog(
        blogId: Long,
        updateAction: UpdateAction,
        resultListener: UpdateResultListener
    ) {
        var path = "read/sites/$blogId/posts/?meta=site"

        // append the date of the oldest cached post in this blog when requesting older posts
        if (updateAction == UpdateAction.REQUEST_OLDER) {
            val dateOldest = ReaderPostTable.getOldestPubDateInBlog(blogId)
            if (!dateOldest.isNullOrBlank()) {
                path += "&before=" + UrlUtils.urlEncode(dateOldest)
            }
        }
        val listener = RestRequest.Listener { jsonObject ->
            handleUpdatePostsResponse(null, jsonObject, updateAction, resultListener)
        }
        val errorListener = RestRequest.ErrorListener { volleyError ->
            AppLog.e(AppLog.T.READER, volleyError)
            resultListener.onUpdateResult(UpdateResult.FAILED)
        }
        AppLog.d(AppLog.T.READER, "updating posts in blog $blogId")
        getRestClientUtilsV1_2().getWithLocale(path, null, null, listener, errorListener)
    }

    fun requestPostsForFeed(
        feedId: Long,
        updateAction: UpdateAction,
        resultListener: UpdateResultListener
    ) {
        var path = "read/feed/$feedId/posts/?meta=site"
        if (updateAction == UpdateAction.REQUEST_OLDER) {
            val dateOldest = ReaderPostTable.getOldestPubDateInFeed(feedId)
            if (!dateOldest.isNullOrBlank()) {
                path += "&before=" + UrlUtils.urlEncode(dateOldest)
            }
        }
        val listener = RestRequest.Listener { jsonObject ->
            handleUpdatePostsResponse(null, jsonObject, updateAction, resultListener, feedId)
        }
        val errorListener = RestRequest.ErrorListener { volleyError ->
            AppLog.e(AppLog.T.READER, volleyError)
            resultListener.onUpdateResult(UpdateResult.FAILED)
        }
        AppLog.d(AppLog.T.READER, "updating posts in feed $feedId")
        getRestClientUtilsV1_2().getWithLocale(path, null, null, listener, errorListener)
    }

    /**
     * Searches WordPress.com for posts matching the passed query, saves the results under the
     * query's search tag and returns whether the search succeeded
     */
    suspend fun searchPosts(query: String, offset: Int): Boolean {
        val path = "read/search?q=" + UrlUtils.urlEncode(query) +
                "&number=" + ReaderConstants.READER_MAX_SEARCH_RESULTS_TO_REQUEST +
                "&offset=" + offset +
                "&meta=site" +
                "&lang=" + perAppLocaleManager.getCurrentLocaleLanguageCode()

        AppLog.d(AppLog.T.READER, "reader search > starting search for $query")
        val jsonObject = awaitRestRequest { listener, errorListener ->
            getRestClientUtilsV1_2().get(path, null, null, listener, errorListener)
        }.response ?: return false

        withContext(ioDispatcher) {
            val serverPosts = ReaderPostList.fromJson(jsonObject)
            ReaderPostTable.addOrUpdatePosts(ReaderUtils.getTagForSearchQuery(query), serverPosts)
        }
        return true
    }

    /**
     * Likes or unlikes the post locally and returns whether that changed anything
     */
    suspend fun likePostLocal(post: ReaderPost, like: Boolean, wpComUserId: Long): Boolean =
        withContext(ioDispatcher) {
            if (ReaderPostTable.isPostLikedByCurrentUser(post) == like) {
                AppLog.w(AppLog.T.READER, "post like unchanged")
                return@withContext false
            }
            val numLikes = ReaderPostTable.getNumLikesForPost(post.blogId, post.postId)
            val newNumLikes = (if (like) numLikes + 1 else numLikes - 1).coerceAtLeast(0)
            ReaderPostTable.setLikesForPost(post, newNumLikes, like)
            ReaderLikeTable.setCurrentUserLikesPost(post, like, wpComUserId)
            true
        }

    /**
     * Likes or unlikes the post on the server and returns whether it succeeded. If it fails, the local like
     * is reverted to the passed post's state, if there is one. This finishes even if the caller is cancelled.
     */
    suspend fun likePostRemote(
        post: ReaderPost?,
        blogId: Long,
        postId: Long,
        like: Boolean,
        wpComUserId: Long
    ): Boolean = withContext(ioDispatcher + NonCancellable) {
        val actionName = if (like) "like" else "unlike"
        val path = "sites/$blogId/posts/$postId/likes/" + if (like) "new" else "mine/delete"
        val result = awaitRestRequest { listener, errorListener ->
            WordPress.getRestClientUtilsV1_1().post(path, listener, errorListener)
        }
        if (result is RestResult.Failure) {
            val error = result.errorString
            AppLog.w(AppLog.T.READER, "post $actionName failed" + if (error.isEmpty()) "" else " ($error)")
            // restore the post's state from before the action. Without the post there's nothing to restore,
            // and writing the like table anyway would add a like for a caller that never applied one locally
            if (!result.isCancelled) {
                post?.let {
                    ReaderPostTable.setLikesForPost(it, it.numLikes, it.isLikedByCurrentUser)
                    ReaderLikeTable.setCurrentUserLikesPost(it, it.isLikedByCurrentUser, wpComUserId)
                }
            }
        } else {
            AppLog.d(AppLog.T.READER, "post $actionName succeeded")
        }
        result is RestResult.Success
    }

    /**
     * Adds the post to, or removes it from, the bookmarks
     */
    suspend fun setBookmarked(post: ReaderPost, bookmarked: Boolean) = withContext(ioDispatcher) {
        if (bookmarked) {
            val posts = ReaderPostList().apply { add(post) }
            post.dateTagged = DateTimeUtils.iso8601UTCFromDate(Date())
            ReaderTagTable.getBookmarkTags().forEach { tag -> ReaderPostTable.addOrUpdatePosts(tag, posts) }
        }
        ReaderPostTable.setBookmarkFlag(post.blogId, post.postId, bookmarked)
    }

    /**
     * Fetches the post and saves it. Use this when the post may not be stored yet; [refreshPost] updates one
     * that is.
     */
    suspend fun fetchPost(blogId: Long, postId: Long, isFeed: Boolean = false): FetchPostResult =
        if (isFeed) {
            requestPost(WordPress.getRestClientUtilsV1_3(), "read/feed/$blogId/posts/$postId")
        } else {
            requestPost(WordPress.getRestClientUtilsV1_1(), "read/sites/$blogId/posts/$postId")
        }

    suspend fun fetchPostBySlug(blogSlug: String, postSlug: String): FetchPostResult =
        // the blog slug can come from an app link host, so encode it as a single path segment
        requestPost(
            WordPress.getRestClientUtilsV1_1(),
            "sites/" + UrlUtils.urlEncode(blogSlug) + "/posts/slug:$postSlug"
        )

    /**
     * Fetches the post in the background, outliving the caller, and passes it to [onFetched] on the main thread
     * if that succeeded
     */
    @JvmOverloads
    fun prefetchPost(blogId: Long, postId: Long, onFetched: Consumer<ReaderPost>? = null) {
        applicationScope.launch {
            val result = fetchPost(blogId, postId)
            if (result is FetchPostResult.Success && onFetched != null) {
                withContext(Dispatchers.Main) { onFetched.accept(result.post) }
            }
        }
    }

    /**
     * Requests the post at [path] with its site and likes. A cancelled caller still leaves the post stored for next
     * time.
     */
    private suspend fun requestPost(client: RestClientUtils, path: String): FetchPostResult = outlivingCaller {
        val result = getWithLocale(client, "$path/?meta=site,likes")
        val json = result.response ?: return@outlivingCaller FetchPostResult.Failure(
            (result as? RestResult.Failure)?.let { statusCode(it.error) } ?: 0
        )
        withContext(ioDispatcher) {
            val post = ReaderPost.fromJson(json)
            // keep the stored publish date, so editorial dates (e.g. Freshly Pressed "displayed_on") aren't
            // overwritten by this endpoint, which lacks the editorial section
            ReaderPostTable.getBlogPost(post.blogId, post.postId, true)?.let { post.datePublished = it.datePublished }
            ReaderPostTable.addPost(post)
            savePostLikes(post, json)
            FetchPostResult.Success(post)
        }
    }

    /**
     * Fetches the latest version of the stored post and copies its counts, flags and text into [localPost] and
     * the database. The post only counts as changed if those differ, or if its likes have changed. A cancelled
     * caller still leaves the changes stored.
     */
    suspend fun refreshPost(localPost: ReaderPost): UpdateResult = outlivingCaller {
        val path = "read/sites/${localPost.blogId}/posts/${localPost.postId}/?meta=site,likes"
        val json = getWithLocale(getRestClientUtilsV1_2(), path).response ?: return@outlivingCaller UpdateResult.FAILED

        withContext(ioDispatcher) {
            val serverPost = ReaderPost.fromJson(json)
            // this endpoint doesn't return the feed IDs, which would make isSamePost return false
            if (serverPost.feedId == 0L) serverPost.feedId = localPost.feedId
            if (serverPost.feedItemId == 0L) serverPost.feedItemId = localPost.feedItemId

            var hasChanges = !serverPost.isSamePost(localPost)
            if (hasChanges) {
                // copy the changes rather than storing the server post, since this endpoint is missing some
                // information: https://github.com/wordpress-mobile/WordPress-Android/issues/3164
                localPost.numReplies = serverPost.numReplies
                localPost.numLikes = serverPost.numLikes
                localPost.isFollowedByCurrentUser = serverPost.isFollowedByCurrentUser
                localPost.isLikedByCurrentUser = serverPost.isLikedByCurrentUser
                localPost.isCommentsOpen = serverPost.isCommentsOpen
                localPost.useExcerpt = serverPost.useExcerpt
                localPost.title = serverPost.title
                localPost.text = serverPost.text
                localPost.excerpt = serverPost.excerpt
                ReaderPostTable.updatePost(localPost)
            }
            // always update the liking users, so post detail has their avatars straight away
            if (savePostLikes(serverPost, json)) hasChanges = true
            if (hasChanges) UpdateResult.CHANGED else UpdateResult.UNCHANGED
        }
    }

    /**
     * Fetches the posts related to the passed one, and returns those from its site and those from across
     * WordPress.com, or null if the request failed
     */
    suspend fun fetchRelatedPosts(sourcePost: ReaderPost): Pair<ReaderSimplePostList, ReaderSimplePostList>? {
        val path = "/read/site/${sourcePost.blogId}/post/${sourcePost.postId}/related" +
            "?size_local=$NUM_RELATED_POSTS_TO_REQUEST" +
            "&size_global=$NUM_RELATED_POSTS_TO_REQUEST" +
            "&fields=" + ReaderSimplePost.SIMPLE_POST_FIELDS
        val jsonPosts = getWithLocale(getRestClientUtilsV1_2(), path).response?.optJSONArray("posts") ?: return null

        return withContext(ioDispatcher) {
            val local = ReaderSimplePostList()
            val global = ReaderSimplePostList()
            ReaderSimplePostList.fromJsonPosts(jsonPosts).forEach {
                if (it.siteId == sourcePost.blogId) local.add(it) else global.add(it)
            }
            local to global
        }
    }

    /**
     * Counts a view of the post, unless the user is a member of its site and it's public
     */
    fun bumpPageView(post: ReaderPost) {
        // views of private posts by the site's owner or members do count
        if (siteStore.getSiteBySiteId(post.blogId) != null && !post.isPrivate) {
            AppLog.d(AppLog.T.READER, "skipped bump page view - user is admin")
            return
        }
        val url = "https://pixel.wp.com/g.gif?v=wpcom&reader=1" +
            "&blog=" + post.blogId +
            "&post=" + post.postId +
            "&host=" + UrlUtils.urlEncode(UrlUtils.getHost(post.blogUrl)) +
            "&ref=" + UrlUtils.urlEncode(TRACKING_REFERRER) +
            "&t=" + Random.nextInt()
        val request = object : StringRequest(
            Method.GET,
            url,
            { AppLog.d(AppLog.T.READER, "bump page view succeeded") },
            { error ->
                AppLog.e(AppLog.T.READER, error)
                AppLog.w(AppLog.T.READER, "bump page view failed")
            }
        ) {
            // the request fails without the referrer
            override fun getHeaders() = mapOf("Referer" to TRACKING_REFERRER)
        }
        WordPress.requestQueue?.add(request)
    }

    /**
     * Runs [block] to completion even if the caller is cancelled, so a response still gets saved. A failure only
     * reaches the caller: [outlivingScope] is a supervisor, so it can't cancel the scope's other work.
     */
    private suspend fun <T> outlivingCaller(block: suspend CoroutineScope.() -> T): T =
        outlivingScope.async(block = block).await()

    private suspend fun getWithLocale(client: RestClientUtils, path: String) =
        awaitRestRequest(cancelWithCaller = true) { listener, errorListener ->
            client.getWithLocale(path, null, null, listener, errorListener)
        }

    /**
     * Stores the users who like the post, from the "likes" meta of its JSON, and returns whether they changed
     */
    private fun savePostLikes(post: ReaderPost, jsonPost: JSONObject): Boolean {
        val jsonLikes = JSONUtils.getJSONChild(jsonPost, "meta/data/likes") ?: return false
        val likingUsers = ReaderUserList.fromJsonLikes(jsonLikes)
        val likingUserIds = likingUsers.userIds
        val changed = !likingUserIds.isSameList(ReaderLikeTable.getLikesForPost(post))
        if (changed) {
            ReaderUserTable.addOrUpdateUsers(likingUsers)
            ReaderLikeTable.setLikesForPost(post, likingUserIds)
        }
        return changed
    }

    /**
     * The error's status code, preferring the one in its JSON body, e.g. {"code":403,"body":{"error":"unauthorized"}}
     */
    private fun statusCode(error: VolleyError?): Int =
        VolleyUtils.volleyErrorToJSON(error)?.optInt("code")?.takeIf { it != 0 }
            ?: VolleyUtils.statusCodeFromVolleyError(error)

    /**
     * called after requesting posts with a specific tag or in a specific blog/feed
     *
     * @param requestedFeedId If provided, ensures all posts have this feedId set. This is needed
     *        because the API response may not include feed_ID for external feeds, but we need it
     *        to properly query posts later.
     * @param replaceCount The tag's replace count when older posts were requested.
     */
    private fun handleUpdatePostsResponse(
        tag: ReaderTag?,
        jsonObject: JSONObject?,
        updateAction: UpdateAction,
        resultListener: UpdateResultListener,
        requestedFeedId: Long? = null,
        replaceCount: Int? = null
    ) {
        if (jsonObject == null) {
            resultListener.onUpdateResult(UpdateResult.FAILED)
            return
        }

        // this should ideally be done using coroutines, but this class is currently being used from Java, which makes
        // it difficult to use coroutines. This should be refactored to use coroutines when possible.
        object : Thread() {
            override fun run() {
                val serverPosts = ReaderPostList.fromJson(jsonObject)
                // For feed requests, always set the feedId on all posts to the requested feedId.
                // The API response may not include feed_ID, or may include a different value,
                // but we need the feedId to match what we'll query for later.
                if (requestedFeedId != null && requestedFeedId != 0L) {
                    serverPosts.forEach { post ->
                        post.feedId = requestedFeedId
                    }
                }
                val updateResult = localSource.saveUpdatedPosts(serverPosts, updateAction, tag, replaceCount)
                resultListener.onUpdateResult(updateResult)
            }
        }.start()
    }

    /**
     * Routes the Recommended and Latest Discover sub-tabs to their dedicated pipelines.
     * Returns true when the tag was handled so [requestPostsWithTag] can skip the default
     * tag flow. Freshly Pressed is not routed here — it falls through to the regular v1.2
     * endpoint carried on tag.endpoint.
     */
    private fun routeDiscoverSubTab(
        tag: ReaderTag,
        updateAction: UpdateAction,
        resultListener: UpdateResultListener,
    ): Boolean {
        if (tag.tagType != ReaderTagType.DEFAULT) return false
        return when (tag.tagSlug) {
            ReaderTag.TAG_SLUG_RECOMMENDED -> {
                requestPostsForDiscoverStream(tag, updateAction, resultListener)
                true
            }
            ReaderTag.TAG_SLUG_LATEST -> {
                requestPostsForLatestStream(tag, updateAction, resultListener)
                true
            }
            else -> false
        }
    }

    /**
     * Requests posts for the Discover "Recommended" sub-tab using the v2
     * /read/streams/discover endpoint. The response is editorially curated, so
     * pagination is cursor-based via an opaque page_handle stored per-stream in
     * AppPrefs. First-page requests include a "refresh" counter so the server
     * returns a different shard of content. Latest and Freshly Pressed are
     * handled by dedicated methods.
     */
    @Suppress("TooGenericExceptionCaught")
    private fun requestPostsForDiscoverStream(
        tag: ReaderTag,
        updateAction: UpdateAction,
        resultListener: UpdateResultListener
    ) {
        applicationScope.launch(ioDispatcher) {
            try {
                val params = mutableMapOf<String, String>()

                params["tags"] = buildFollowedTagsParam()

                val isFirstPage = updateAction != UpdateAction.REQUEST_OLDER
                // REQUEST_OLDER resumes pagination with the previously-stored cursor
                val pageHandle =
                    if (isFirstPage) null else appPrefsWrapper.getReaderDiscoverStreamPageHandle(tag.tagSlug)

                if (isFirstPage) {
                    // Bump the refresh counter so the server rotates the shard. The stored cursor is replaced
                    // once the new first page is saved, so the saved posts can still page if this fails.
                    params["refresh"] =
                        appPrefsWrapper.getReaderCardsRefreshCounter().toString()
                    appPrefsWrapper.incrementReaderCardsRefreshCounter()
                } else if (pageHandle.isNullOrEmpty()) {
                    resultListener.onUpdateResult(UpdateResult.UNCHANGED)
                    return@launch
                } else {
                    params["page_handle"] = pageHandle
                }

                params["_locale"] = perAppLocaleManager.getCurrentLocaleLanguageCode()
                val replaceCount = getReplaceCountIfOlder(tag, updateAction)

                val listener = RestRequest.Listener { jsonObject: JSONObject? ->
                    applicationScope.launch(ioDispatcher) {
                        handleDiscoverStreamResponse(
                            tag, jsonObject, updateAction, replaceCount, resultListener
                        )
                    }
                }
                val errorListener = RestRequest.ErrorListener { volleyError: VolleyError? ->
                    AppLog.e(AppLog.T.READER, volleyError)
                    resultListener.onUpdateResult(UpdateResult.FAILED)
                }

                WordPress.getRestClientUtilsV2().get(
                    tag.endpoint,
                    params,
                    null,
                    listener,
                    errorListener
                )
            } catch (e: Exception) {
                AppLog.e(AppLog.T.READER, "Discover stream request failed", e)
                resultListener.onUpdateResult(UpdateResult.FAILED)
            }
        }
    }

    /**
     * Requests posts for the Discover "Latest" sub-tab using the v2 /read/tags/posts
     * endpoint (matching web), seeded with the user's followed tags. The response is a
     * standard post list in date-descending order, so pagination uses before=<oldestDate>
     * and the existing date_published sort column just works — no page_handle, no
     * date_tagged stamping.
     */
    @Suppress("TooGenericExceptionCaught")
    private fun requestPostsForLatestStream(
        tag: ReaderTag,
        updateAction: UpdateAction,
        resultListener: UpdateResultListener
    ) {
        applicationScope.launch(ioDispatcher) {
            try {
                val params = mutableMapOf<String, String>()

                params["tags"] = buildFollowedTagsParam()

                params["orderBy"] = "date"
                params["number"] = ReaderConstants.READER_MAX_POSTS_TO_REQUEST.toString()

                val replaceCount = getReplaceCountIfOlder(tag, updateAction)
                val beforeDate =
                    if (updateAction == UpdateAction.REQUEST_OLDER) ReaderPostTable.getOldestDateWithTag(tag) else null
                if (!beforeDate.isNullOrBlank()) {
                    params["before"] = beforeDate
                }
                params["_locale"] = perAppLocaleManager.getCurrentLocaleLanguageCode()

                val listener = RestRequest.Listener { jsonObject: JSONObject? ->
                    handleUpdatePostsResponse(
                        tag, jsonObject, updateAction, resultListener, replaceCount = replaceCount
                    )
                }
                val errorListener = RestRequest.ErrorListener { volleyError: VolleyError? ->
                    AppLog.e(AppLog.T.READER, volleyError)
                    resultListener.onUpdateResult(UpdateResult.FAILED)
                }

                WordPress.getRestClientUtilsV2().get(
                    tag.endpoint,
                    params,
                    null,
                    listener,
                    errorListener
                )
            } catch (e: Exception) {
                AppLog.e(AppLog.T.READER, "Latest stream request failed", e)
                resultListener.onUpdateResult(UpdateResult.FAILED)
            }
        }
    }

    /**
     * Parses a /read/streams/discover response: filters the cards array down to post cards,
     * converts them into ReaderPosts, stores the next page handle, and saves the posts keyed
     * by the requesting stream tag via ReaderPostLocalSource (so that the existing
     * REQUEST_REFRESH/REQUEST_NEWER semantics keep working).
     *
     * @param replaceCount The tag's replace count when older posts were requested.
     *
     * Must be called from a coroutine on [ioDispatcher] (it does blocking DB work). Responses are handled one at a
     * time, so a refresh can't replace the posts between an older page's replace count check and its save.
     */
    private suspend fun handleDiscoverStreamResponse(
        tag: ReaderTag,
        jsonObject: JSONObject?,
        updateAction: UpdateAction,
        replaceCount: Int?,
        resultListener: UpdateResultListener
    ) = discoverResponseMutex.withLock {
        if (jsonObject == null) {
            resultListener.onUpdateResult(UpdateResult.FAILED)
            return@withLock
        }
        // a refresh replaced the posts while these older ones were on their way, so they'd land below the new set
        // and their page handle would replace the one for it
        if (replaceCount != null && replaceCount != ReaderPostTable.getReplaceCount(tag)) {
            resultListener.onUpdateResult(UpdateResult.UNCHANGED)
            return@withLock
        }
        try {
            val serverPosts = parsePostCards(jsonObject)
            val isOlderPage = updateAction == UpdateAction.REQUEST_OLDER
            if (isOlderPage) {
                // posts already saved keep their place: stamped below, they'd move to the bottom of the list
                val savedIds = ReaderPostTable.getBlogIdPostIdsWithTag(tag, ReaderConstants.READER_MAX_POSTS_TO_DISPLAY)
                serverPosts.removeAll { savedIds.indexOf(it.blogId, it.postId) != -1 }
            }

            // Recommended is editorially curated, so date_published ordering shuffles the list.
            // Stamp each post with a monotonically decreasing date_tagged so getSortColumnForTag's
            // datetime(date_tagged) sort reflects the server's insertion order.
            stampServerOrderOnPosts(serverPosts, tag, updateAction)

            val hadPosts = !isOlderPage && ReaderPostTable.getNumPostsWithTag(tag) > 0
            val updateResult = localSource.saveUpdatedPosts(serverPosts, updateAction, tag)
            // Store the next_page_handle for this stream (empty means we're at the end) when these posts continue
            // the saved ones or start a new set. A first page merged into the saved posts, or not saved at all,
            // keeps the handle that pages on from the oldest saved post - its own would ask for posts already saved
            if (isOlderPage || !hadPosts || updateResult == UpdateResult.REPLACED) {
                val nextPageHandle = parseDiscoverCardsJsonUseCase.parseNextPageHandle(jsonObject)
                    .takeIf { it.isNotEmpty() }
                appPrefsWrapper.setReaderDiscoverStreamPageHandle(tag.tagSlug, nextPageHandle)
            }
            resultListener.onUpdateResult(updateResult)
        } catch (e: JSONException) {
            AppLog.e(AppLog.T.READER, e)
            resultListener.onUpdateResult(UpdateResult.FAILED)
        }
    }

    /**
     * Builds the "tags" query param for Discover streams from the user's followed tags.
     * If the user doesn't follow anything (ignoring the default dailyprompt tag) fall back
     * to "dailyprompt,wordpress" — matches iOS behavior.
     */
    private suspend fun buildFollowedTagsParam(): String {
        val userTags = getFollowedTagsUseCase.get()
        return if (userTags.all { it.tagSlug == BLOGGING_PROMPT_TAG }) {
            "$BLOGGING_PROMPT_TAG,wordpress"
        } else {
            userTags.joinToString(",") { it.tagSlug }
        }
    }

    /**
     * Stamps each post's date_tagged with a monotonically decreasing timestamp in server
     * order so that ORDER BY date_tagged DESC returns posts in the order the server sent
     * them. For REQUEST_OLDER (pagination) we start from just before the oldest existing
     * post so the new batch lands after existing ones; otherwise we start from now.
     */
    private fun stampServerOrderOnPosts(
        serverPosts: ReaderPostList,
        tag: ReaderTag,
        updateAction: UpdateAction,
    ) {
        if (serverPosts.isEmpty()) return
        val nowSeconds = System.currentTimeMillis() / MILLIS_PER_SECOND
        val baseTimestampSeconds: Long =
            if (updateAction == UpdateAction.REQUEST_OLDER) {
                // Read the raw date_tagged column rather than SELECT datetime(date_tagged),
                // since SQLite's datetime() returns a normalized "YYYY-MM-DD HH:MM:SS" string
                // that DateTimeUtils can't parse back to a Date.
                ReaderPostTable.getOldestDateTaggedForTag(tag)
                    ?.takeIf { it.isNotBlank() }
                    ?.let { DateTimeUtils.dateFromIso8601(it) }
                    ?.time?.div(MILLIS_PER_SECOND)
                    ?: nowSeconds
            } else {
                nowSeconds
            }
        serverPosts.forEachIndexed { index, post ->
            post.dateTagged = DateTimeUtils.iso8601UTCFromTimestamp(
                baseTimestampSeconds - (index + 1)
            )
        }
    }

    private fun parsePostCards(jsonObject: JSONObject): ReaderPostList {
        val posts = ReaderPostList()
        val cardsJson = jsonObject.optJSONArray(ReaderConstants.JSON_CARDS)
            ?: return posts
        val seenPostIds = HashSet<Long>()
        for (i in 0 until cardsJson.length()) {
            val post = parsePostCard(cardsJson.optJSONObject(i)) ?: continue
            if (seenPostIds.add(post.postId)) {
                posts.add(post)
            }
        }
        return posts
    }

    private fun parsePostCard(cardJson: JSONObject?): ReaderPost? {
        if (cardJson == null ||
            cardJson.optString(ReaderConstants.JSON_CARD_TYPE) != ReaderConstants.JSON_CARD_POST
        ) return null
        return try {
            parseDiscoverCardsJsonUseCase.parsePostCard(cardJson)
        } catch (e: JSONException) {
            AppLog.w(
                AppLog.T.READER,
                "Failed to parse discover post card: ${e.message}"
            )
            null
        }
    }

    private fun getReplaceCountIfOlder(tag: ReaderTag, updateAction: UpdateAction) =
        if (updateAction == UpdateAction.REQUEST_OLDER) ReaderPostTable.getReplaceCount(tag) else null

    /**
     * returns the endpoint to use when requesting posts with the passed tag
     */
    private fun getRelativeEndpointForTag(tag: ReaderTag): String? {
        val endpoint = tag.endpoint?.takeIf { it.isNotBlank() } // if passed tag has an assigned endpoint, use it
            ?: ReaderTagTable.getEndpointForTag(tag)?.takeIf { it.isNotBlank() } // check the db for the endpoint

        return endpoint
            ?.let { getRelativeEndpoint(it) }
            ?: if (tag.tagType == ReaderTagType.DEFAULT || tag.isBookmarked) {
                // never hand craft the endpoint for default tags, since these MUST be updated using their endpoints,
                // or for saved posts, which would be requested from the public "bookmarked-posts" tag
                null
            } else {
                ReaderUtils.getTagApiPath(tag.tagSlug, "posts")
            }
    }

    /**
     * returns the passed endpoint without the unnecessary path - this is
     * needed because as of 20-Feb-2015 the /read/menu/ call returns the
     * full path but we don't want to use the full path since it may change
     * between API versions (as it did when we moved from v1 to v1.1)
     *
     * ex: https://public-api.wordpress.com/rest/v1/read/tags/fitness/posts
     * becomes just read/tags/fitness/posts
     */
    @Suppress("MagicNumber")
    private fun getRelativeEndpoint(endpoint: String): String {
        return endpoint.takeIf { it.startsWith("http") }
            ?.let {
                var pos = it.indexOf("/read/")
                if (pos > -1) {
                    return@let it.substring(pos + 1)
                }
                pos = it.indexOf("/v1/")
                if (pos > -1) {
                    return@let it.substring(pos + 4)
                }
                return@let it
            }
            ?: endpoint
    }

    companion object {
        private const val MILLIS_PER_SECOND = 1000L
        private const val NUM_RELATED_POSTS_TO_REQUEST = 2
        private const val TRACKING_REFERRER = "https://wordpress.com/"

        // shared by every instance, since the repository is @Reusable rather than a singleton
        private val discoverResponseMutex = Mutex()

        fun formatFullEndpointForTag(tagSlug: String): String? =
            ReaderUtils.getTagApiPath(tagSlug, "posts")?.let { getRestClientUtilsV1_2().restClient.endpointURL + it }
    }
}

sealed interface FetchPostResult {
    data class Success(val post: ReaderPost) : FetchPostResult

    /**
     * [statusCode] is 0 if the request didn't reach the server
     */
    data class Failure(val statusCode: Int) : FetchPostResult
}
