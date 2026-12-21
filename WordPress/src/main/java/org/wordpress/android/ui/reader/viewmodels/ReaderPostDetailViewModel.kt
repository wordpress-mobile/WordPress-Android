package org.wordpress.android.ui.reader.viewmodels

import androidx.annotation.AttrRes
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.LiveData
import androidx.lifecycle.MediatorLiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.wordpress.android.R
import org.wordpress.android.analytics.AnalyticsTracker.Stat
import org.wordpress.android.datasets.ReaderBlogTableWrapper
import org.wordpress.android.datasets.wrappers.ReaderCommentTableWrapper
import org.wordpress.android.datasets.wrappers.ReaderPostTableWrapper
import org.wordpress.android.fluxc.model.LikeModel
import org.wordpress.android.fluxc.store.AccountStore
import org.wordpress.android.fluxc.store.SiteStore
import org.wordpress.android.models.ReaderCommentList
import org.wordpress.android.models.ReaderPost
import org.wordpress.android.models.ReaderTagType.FOLLOWED
import org.wordpress.android.modules.BG_THREAD
import org.wordpress.android.modules.IO_THREAD
import org.wordpress.android.modules.UI_THREAD
import org.wordpress.android.ui.avatars.TrainOfAvatarsItem
import org.wordpress.android.ui.avatars.TrainOfAvatarsItem.AvatarItem
import org.wordpress.android.ui.avatars.TrainOfAvatarsItem.TrailingLabelTextItem
import org.wordpress.android.ui.engagement.AuthorName.AuthorNameString
import org.wordpress.android.ui.engagement.EngagementUtils
import org.wordpress.android.ui.engagement.GetLikesHandler
import org.wordpress.android.ui.engagement.GetLikesUseCase.GetLikesState
import org.wordpress.android.ui.engagement.GetLikesUseCase.GetLikesState.Failure
import org.wordpress.android.ui.engagement.GetLikesUseCase.GetLikesState.LikesData
import org.wordpress.android.ui.engagement.GetLikesUseCase.GetLikesState.Loading
import org.wordpress.android.ui.engagement.GetLikesUseCase.LikeGroupFingerPrint
import org.wordpress.android.ui.engagement.HeaderData
import org.wordpress.android.ui.pages.SnackbarMessageHolder
import org.wordpress.android.ui.reader.ReaderAvailability
import org.wordpress.android.ui.reader.ReaderConstants.READER_COMMENTS_TO_REQUEST_FOR_POST_SNIPPET
import org.wordpress.android.ui.reader.ReaderPostDetailUiStateBuilder
import org.wordpress.android.ui.reader.actions.ReaderActions.UpdateResult
import org.wordpress.android.ui.reader.actions.ReaderActions.UpdateResult.CHANGED
import org.wordpress.android.ui.reader.actions.ReaderActions.UpdateResult.DEFERRED
import org.wordpress.android.ui.reader.actions.ReaderActions.UpdateResult.FAILED
import org.wordpress.android.ui.reader.actions.ReaderActions.UpdateResult.HAS_NEW
import org.wordpress.android.ui.reader.actions.ReaderActions.UpdateResult.REPLACED
import org.wordpress.android.ui.reader.actions.ReaderActions.UpdateResult.UNCHANGED
import org.wordpress.android.ui.reader.comments.ThreadedCommentsActionSource
import org.wordpress.android.ui.reader.discover.ReaderNavigationEvents
import org.wordpress.android.ui.reader.discover.ReaderNavigationEvents.ReplaceRelatedPostDetailsWithHistory
import org.wordpress.android.ui.reader.discover.ReaderNavigationEvents.ShowEngagedPeopleList
import org.wordpress.android.ui.reader.discover.ReaderNavigationEvents.ShowPostInWebView
import org.wordpress.android.ui.reader.discover.ReaderNavigationEvents.ShowPostsByTag
import org.wordpress.android.ui.reader.discover.ReaderNavigationEvents.ShowRelatedPostDetails
import org.wordpress.android.ui.reader.discover.ReaderNavigationEvents.ShowSitePickerForResult
import org.wordpress.android.ui.reader.discover.ReaderPostActions
import org.wordpress.android.ui.reader.discover.ReaderPostCardAction
import org.wordpress.android.ui.reader.discover.ReaderPostCardActionType
import org.wordpress.android.ui.reader.discover.ReaderPostCardActionType.COMMENTS
import org.wordpress.android.ui.reader.discover.ReaderPostCardActionType.FOLLOW
import org.wordpress.android.ui.reader.discover.ReaderPostCardActionsHandler
import org.wordpress.android.ui.reader.discover.ReaderPostMoreButtonUiStateBuilder
import org.wordpress.android.ui.reader.models.ReaderSimplePostList
import org.wordpress.android.ui.reader.reblog.ReblogUseCase
import org.wordpress.android.ui.reader.repository.ReaderCommentRepository
import org.wordpress.android.ui.reader.repository.ReaderPostRepository
import org.wordpress.android.ui.reader.tracker.ReaderTracker
import org.wordpress.android.ui.reader.usecases.ReaderFetchPostUseCase
import org.wordpress.android.ui.reader.usecases.ReaderFetchPostUseCase.FetchReaderPostState
import org.wordpress.android.ui.reader.usecases.ReaderFetchRelatedPostsUseCase
import org.wordpress.android.ui.reader.usecases.ReaderFetchRelatedPostsUseCase.FetchRelatedPostsState
import org.wordpress.android.ui.reader.usecases.ReaderGetPostUseCase
import org.wordpress.android.ui.reader.usecases.ReaderMarkPostAsSeenUseCase
import org.wordpress.android.ui.reader.utils.ReaderUtilsWrapper
import org.wordpress.android.ui.reader.viewmodels.ReaderPostDetailViewModel.CommentSnippetState.CommentSnippetData
import org.wordpress.android.ui.reader.viewmodels.ReaderPostDetailViewModel.UiState.ErrorUiState
import org.wordpress.android.ui.reader.viewmodels.ReaderPostDetailViewModel.UiState.LoadingUiState
import org.wordpress.android.ui.reader.viewmodels.ReaderPostDetailViewModel.UiState.ReaderPostDetailsUiState
import org.wordpress.android.ui.reader.views.uistates.CommentSnippetItemState
import org.wordpress.android.ui.reader.views.uistates.ReaderPostDetailsHeaderAction
import org.wordpress.android.ui.reader.views.uistates.ReaderPostDetailsHeaderUiState
import org.wordpress.android.ui.utils.HtmlMessageUtils
import org.wordpress.android.ui.utils.UiDimen
import org.wordpress.android.ui.utils.UiString
import org.wordpress.android.ui.utils.UiString.UiStringRes
import org.wordpress.android.ui.utils.UiString.UiStringText
import org.wordpress.android.util.AppLog
import org.wordpress.android.util.AppLog.T
import org.wordpress.android.util.NetworkUtilsWrapper
import org.wordpress.android.util.WpUrlUtilsWrapper
import org.wordpress.android.util.config.CommentsSnippetFeatureConfig
import org.wordpress.android.util.config.LikesEnhancementsFeatureConfig
import org.wordpress.android.util.config.ReaderReadingPreferencesFeatureConfig
import org.wordpress.android.util.mapSafe
import org.wordpress.android.viewmodel.Event
import org.wordpress.android.viewmodel.ScopedViewModel
import javax.inject.Inject
import javax.inject.Named

@Suppress("LargeClass")
@HiltViewModel
class ReaderPostDetailViewModel @Inject constructor(
    private val readerPostCardActionsHandler: ReaderPostCardActionsHandler,
    private val readerUtilsWrapper: ReaderUtilsWrapper,
    private val readerPostTableWrapper: ReaderPostTableWrapper,
    private val readerBlogTableWrapper: ReaderBlogTableWrapper,
    private val readerPostMoreButtonUiStateBuilder: ReaderPostMoreButtonUiStateBuilder,
    private val postDetailUiStateBuilder: ReaderPostDetailUiStateBuilder,
    private val reblogUseCase: ReblogUseCase,
    private val readerFetchRelatedPostsUseCase: ReaderFetchRelatedPostsUseCase,
    private val readerGetPostUseCase: ReaderGetPostUseCase,
    private val readerFetchPostUseCase: ReaderFetchPostUseCase,
    private val siteStore: SiteStore,
    private val accountStore: AccountStore,
    private val readerTracker: ReaderTracker,
    private val wpUrlUtilsWrapper: WpUrlUtilsWrapper,
    @Named(UI_THREAD) private val mainDispatcher: CoroutineDispatcher,
    @Named(IO_THREAD) private val ioDispatcher: CoroutineDispatcher,
    @Named(BG_THREAD) private val bgDispatcher: CoroutineDispatcher,
    private val getLikesHandler: GetLikesHandler,
    private val likesEnhancementsFeatureConfig: LikesEnhancementsFeatureConfig,
    private val engagementUtils: EngagementUtils,
    private val htmlMessageUtils: HtmlMessageUtils,
    private val networkUtilsWrapper: NetworkUtilsWrapper,
    private val commentsSnippetFeatureConfig: CommentsSnippetFeatureConfig,
    private val readerCommentTableWrapper: ReaderCommentTableWrapper,
    private val readerCommentRepository: ReaderCommentRepository,
    private val readerPostRepository: ReaderPostRepository,
    private val readingPreferencesFeatureConfig: ReaderReadingPreferencesFeatureConfig,
    private val readerAvailability: ReaderAvailability,
    private val markPostAsSeenUseCase: ReaderMarkPostAsSeenUseCase,
) : ScopedViewModel(mainDispatcher) {
    private var getLikesJob: Job? = null
    private var commentSnippetJob: Job? = null
    private var refreshJob: Job? = null

    private val _uiState = MediatorLiveData<UiState>()
    val uiState: LiveData<UiState> = _uiState

    private val _refreshPost = MediatorLiveData<Event<Unit>>()
    val refreshPost: LiveData<Event<Unit>> = _refreshPost

    private val _navigationEvents = MediatorLiveData<Event<ReaderNavigationEvents>>()
    val navigationEvents: LiveData<Event<ReaderNavigationEvents>> = _navigationEvents

    private val _snackbarEvents = MediatorLiveData<Event<SnackbarMessageHolder>>()
    val snackbarEvents: LiveData<Event<SnackbarMessageHolder>> = _snackbarEvents

    private val _updateLikesState = MediatorLiveData<GetLikesState>()
    val likesUiState: LiveData<TrainOfFacesUiState> = _updateLikesState.mapSafe { state ->
        buildLikersUiState(state)
    }

    private val _commentSnippetState = MutableLiveData<CommentSnippetState>()
    val commentSnippetState: LiveData<CommentSnippetUiState> = _commentSnippetState.mapSafe { state ->
        postDetailUiStateBuilder.buildCommentSnippetUiState(state, post, ::onCommentSnippetClicked)
    }

    private val _showJetpackPoweredBottomSheet = MutableLiveData<Event<Boolean>>()
    val showJetpackPoweredBottomSheet: LiveData<Event<Boolean>> = _showJetpackPoweredBottomSheet

    private val _postRefreshed = MutableLiveData<Event<PostRefreshed>>()
    val postRefreshed: LiveData<Event<PostRefreshed>> = _postRefreshed

    private val _postBlocked = MutableLiveData(false)
    val postBlocked: LiveData<Boolean> = _postBlocked

    /**
     * Post which is about to be reblogged after the user selects a target site.
     */
    private var pendingReblogPost: ReaderPost? = null
    private var isStarted = false
    private var isRelatedPost: Boolean = false
    var isFeed: Boolean = false
    var interceptedUri: String? = null
    var post: ReaderPost? = null
    val hasPost: Boolean
        get() = post != null

    /**
     * The load started by the most recent [onShowPost]. The same screen is reused when navigating
     * to a related post or back through the post history, so a load can outlive the post it was
     * started for - it is cancelled rather than left to resolve against a post no longer shown.
     */
    private var showPostJob: Job? = null

    /** Whether this screen is the one on screen, i.e. resumed - pagers only resume their current page */
    private var isOnScreen = false

    /**
     * Whether the post's fetch has finished, so it's marked seen with its fresh copy and the fetch can't then
     * overwrite the seen state with one the server read before the mark
     */
    private var isPostFetched = false

    /** Posts marked seen on this screen, so each is marked once however often it's loaded or shown */
    private val markedSeenPosts = mutableSetOf<Pair<Long, Long>>()

    private data class RenderedLikesData(val blogId: Long, val postId: Long, val numLikes: Int, val iLike: Boolean) {
        fun isMatchingPostLikeStatus(post: ReaderPost): Boolean {
            return blogId != post.blogId || postId != post.postId ||
                    numLikes != post.numLikes || iLike != post.isLikedByCurrentUser
        }
    }

    private data class RenderedRepliesData(val blogId: Long?, val postId: Long?, val numReplies: Int?) {
        fun isMatchingPostCommentsStatus(blogId: Long, postId: Long, numReplies: Int): Boolean {
            return blogId != this.blogId || postId != this.postId || numReplies != this.numReplies
        }
    }

    private var lastRenderedLikesData: RenderedLikesData? = null
    private var lastRenderedRepliesData: RenderedRepliesData? = null

    private val shouldOfferSignIn: Boolean
        get() = wpUrlUtilsWrapper.isWordPressCom(interceptedUri) && !accountStore.hasAccessToken()

    data class TrainOfFacesUiState(
        val showLikeFacesTrainContainer: Boolean,
        val engageItemsList: List<TrainOfAvatarsItem>,
        val showEmptyState: Boolean,
        val emptyStateTitle: UiString? = null,
        val contentDescription: UiString,
        val goingToShowFaces: Boolean
    )

    sealed class CommentSnippetState {
        object Loading : CommentSnippetState()
        data class Empty(
            val message: UiString
        ) : CommentSnippetState()

        data class Failure(
            val message: UiString
        ) : CommentSnippetState()

        data class CommentSnippetData(
            val comments: ReaderCommentList
        ) : CommentSnippetState()
    }

    /**
     * [post] is null if there was no WordPress.com post to refresh, or the user moved on to another post. Only a
     * new body needs the WebView to render it again.
     */
    data class PostRefreshed(val post: ReaderPost?, val hasNewBody: Boolean = false)

    data class CommentSnippetUiState(
        val commentsNumber: Int,
        val showFollowConversation: Boolean,
        val snippetItems: List<CommentSnippetItemState>
    )

    fun start(isRelatedPost: Boolean, isFeed: Boolean, interceptedUri: String?) {
        if (isStarted) {
            return
        }
        isStarted = true
        this.isRelatedPost = isRelatedPost
        this.isFeed = isFeed
        this.interceptedUri = interceptedUri

        init()
    }

    private fun init() {
        readerPostCardActionsHandler.initScope(viewModelScope)
        _uiState.addSource(readerPostCardActionsHandler.followStatusUpdated) { data ->
            val currentUiState: ReaderPostDetailsUiState? = (_uiState.value as? ReaderPostDetailsUiState)

            currentUiState?.let {
                findPost(currentUiState.postId, currentUiState.blogId)?.let { post ->
                    post.isFollowedByCurrentUser = data.following
                    updateFollowButtonUiState(
                        currentUiState = currentUiState,
                        isFollowed = post.isFollowedByCurrentUser,
                        isFollowActionRunning = !data.isChangeFinal
                    )
                }
            }
            if (data.isChangeFinal) _refreshPost.value = Event(Unit)
        }

        _refreshPost.addSource(readerPostCardActionsHandler.refreshPosts) { event ->
            val currentUiState: ReaderPostDetailsUiState? = (_uiState.value as? ReaderPostDetailsUiState)
            currentUiState?.let {
                findPost(currentUiState.postId, currentUiState.blogId)?.let { post ->
                    if (likesEnhancementsFeatureConfig.isEnabled()) {
                        onRefreshLikersData(
                            post,
                            true
                        )
                    }
                    if (commentsSnippetFeatureConfig.isEnabled()) {
                        onRefreshCommentsData(post.blogId, post.postId)
                    }
                    updatePostActions(post)
                }
            }
            _refreshPost.value = event
        }

        _snackbarEvents.addSource(readerPostCardActionsHandler.snackbarEvents) { event ->
            _snackbarEvents.value = event
        }

        if (likesEnhancementsFeatureConfig.isEnabled()) {
            _snackbarEvents.addSource(getLikesHandler.snackbarEvents) { event ->
                _snackbarEvents.value = event
            }
        }

        _navigationEvents.addSource(readerPostCardActionsHandler.navigationEvents) { event ->
            val target = event.peekContent()
            if (target is ShowSitePickerForResult) {
                pendingReblogPost = target.post
            }
            _navigationEvents.value = event
        }

        if (likesEnhancementsFeatureConfig.isEnabled()) {
            _updateLikesState.addSource(getLikesHandler.likesStatusUpdate) { state ->
                _updateLikesState.value = state
            }
        }

        readerPostCardActionsHandler.initUpdateBlockedStateFunction { state ->
            _postBlocked.postValue(state)
        }
    }

    fun showJetpackPoweredBottomSheet() {
        _showJetpackPoweredBottomSheet.value = Event(true)
    }

    fun onRefreshCommentsData(blogId: Long, postId: Long) {
        if (!commentsSnippetFeatureConfig.isEnabled()) return

        val post = readerPostTableWrapper.getBlogPost(blogId, postId, true)
        post?.let {
            if (!post.isExternal) {
                val isRepliesDataChanged = lastRenderedRepliesData?.isMatchingPostCommentsStatus(
                    it.blogId,
                    it.postId,
                    it.numReplies
                ) ?: true

                if (!isRepliesDataChanged) return

                fetchCommentSnippet(blogId, postId)
            }
        }
    }

    fun onRefreshLikersData(post: ReaderPost, isLikingAction: Boolean = false) {
        if (
            !likesEnhancementsFeatureConfig.isEnabled() ||
            readerUtilsWrapper.isExternalFeed(post.blogId, post.feedId)
        ) {
            return
        }

        val isLikeDataChanged = lastRenderedLikesData?.isMatchingPostLikeStatus(post) ?: true

        if (!isLikeDataChanged) return

        lastRenderedLikesData = RenderedLikesData(
            post.blogId,
            post.postId,
            post.numLikes,
            post.isLikedByCurrentUser
        )

        if (isLikingAction) {
            val state = _updateLikesState.value

            state?.let {
                when (it) {
                    is Failure -> _updateLikesState.value = it.copy(
                        iLike = post.isLikedByCurrentUser,
                        expectedNumLikes = post.numLikes
                    )
                    is LikesData -> _updateLikesState.value = it.copy(
                        iLike = post.isLikedByCurrentUser,
                        expectedNumLikes = post.numLikes
                    )
                    Loading -> {}
                }
            }
        } else {
            getLikesJob?.cancel()
            getLikesJob = launch(bgDispatcher) {
                getLikesHandler.handleGetLikesForPost(
                    LikeGroupFingerPrint(
                        post.blogId,
                        post.postId,
                        post.numLikes
                    ),
                    requestNextPage = false,
                    pageLength = MAX_NUM_LIKES_FACES_WITH_SELF
                )
            }
        }
    }

    fun onShowPost(blogId: Long, postId: Long) {
        // Stop the previous load before starting this one. It reads from the database and then
        // waits on the network, either of which can resolve after the user has moved on, and
        // would otherwise render - or report an error - over the post now on screen.
        showPostJob?.cancel()
        isPostFetched = false
        showPostJob = launch {
            getOrFetchReaderPost(blogId = blogId, postId = postId)
            isPostFetched = true
            markPostSeenIfOnScreen()
        }
    }

    private suspend fun getOrFetchReaderPost(blogId: Long, postId: Long) {
        getReaderPostFromDb(blogId = blogId, postId = postId)

        // Only render the cached copy immediately if there is actually something to render. A
        // header-only post (whose body hasn't been fetched yet) would otherwise leave the
        // user staring at a blank article, so keep the loading state until the fetch lands.
        val hasRenderableContent = post.hasRenderableContent()
        if (hasRenderableContent) {
            updatePostDetailsUi()
        } else {
            _uiState.value = LoadingUiState
        }

        // Always fetch fresh content from the server
        val oldPostText = post?.text
        val fetchState = readerFetchPostUseCase.fetchPost(blogId = blogId, postId = postId, isFeed = isFeed)

        if (fetchState is FetchReaderPostState.Success) {
            renderFetchedPost(blogId, postId, hadRenderableContent = hasRenderableContent, oldPostText = oldPostText)
        } else if (!hasRenderableContent) {
            // A non-success outcome only changes the UI when there's nothing on screen yet; a
            // rendered post is kept rather than torn down by a failed background refresh.
            showFetchOutcomeWithoutContent(fetchState)
        }
    }

    private suspend fun renderFetchedPost(
        blogId: Long,
        postId: Long,
        hadRenderableContent: Boolean,
        oldPostText: String?
    ) {
        getReaderPostFromDb(blogId, postId)
        if (post == null) {
            // The fetch reported success but left us with no post at all. Surface an error
            // rather than an endless spinner - but only when there is nothing on screen to keep.
            if (!hadRenderableContent) {
                _uiState.value = ErrorUiState(UiStringRes(R.string.reader_err_get_post_generic))
            }
        } else if (post.hasRenderableContent()) {
            // Render when the body changed, or we didn't already have renderable content
            if (!hadRenderableContent || post?.text != oldPostText) {
                updatePostDetailsUi()
            }
        } else if (!hadRenderableContent) {
            // The post exists but its body is empty. A post can't be published without at least
            // a title, and usually has a featured image too, so render that rather than an
            // error - the header, image and actions are all built from fields other than the
            // body. Skipped when something is already on screen, which a refetch that blanked
            // the body must not tear down.
            updatePostDetailsUi()
        }
    }

    /**
     * Whether the post has something [org.wordpress.android.ui.reader.ReaderPostRenderer] can
     * actually put on screen. It renders the excerpt in place of the body for Jetpack posts that
     * ask for it, so an empty body is normal - and renderable - for those; testing `hasText()`
     * alone would report a perfectly displayable post as empty.
     */
    private fun ReaderPost?.hasRenderableContent() = this != null && (hasText() || shouldShowExcerpt())

    private fun showFetchOutcomeWithoutContent(fetchState: FetchReaderPostState) {
        when (fetchState) {
            FetchReaderPostState.AlreadyRunning -> {
                // A sibling fetch for this post is already in flight (e.g. a re-entry after a
                // config change); stay on loading and let it resolve the UI.
                AppLog.i(T.READER, "reader post detail > fetch post already running")
                _uiState.value = LoadingUiState
            }
            FetchReaderPostState.Failed.NoNetwork ->
                _uiState.value = ErrorUiState(UiStringRes(R.string.no_network_message))
            FetchReaderPostState.Failed.RequestFailed ->
                _uiState.value = ErrorUiState(UiStringRes(R.string.reader_err_get_post_generic))
            FetchReaderPostState.Failed.NotAuthorised ->
                trackAndUpdateNotAuthorisedErrorState()
            FetchReaderPostState.Failed.PostNotFound ->
                _uiState.value = ErrorUiState(UiStringRes(R.string.reader_err_get_post_not_found))
            FetchReaderPostState.Success -> Unit // handled by renderFetchedPost
        }
    }

    private suspend fun getReaderPostFromDb(blogId: Long, postId: Long) {
        val (readerPost, isFeedPost) = readerGetPostUseCase.get(blogId = blogId, postId = postId, isFeed = this.isFeed)
        this.post = readerPost
        this.isFeed = isFeedPost
    }

    fun onScreenVisibilityChanged(isVisible: Boolean) {
        val wasOnScreen = isOnScreen
        isOnScreen = isVisible
        if (wasOnScreen && !isVisible) {
            // the post was read but left before its fetch finished, so mark its cached copy now
            markPostSeen()
        } else {
            markPostSeenIfOnScreen()
        }
    }

    /**
     * Marks the post seen once it's both fetched and on screen, whichever comes last. Covers every way a
     * post is opened - the Reader pager, notifications, related posts and post history.
     */
    private fun markPostSeenIfOnScreen() {
        if (isOnScreen && isPostFetched) markPostSeen()
    }

    private fun markPostSeen() {
        val post = post ?: return
        val key = post.blogId to post.postId
        // only a started request counts, so a post that couldn't be marked (e.g. offline) is tried again later
        if (key !in markedSeenPosts && markPostAsSeenUseCase.markPostAsSeenInBackground(post)) {
            markedSeenPosts += key
        }
    }

    /**
     * Shows the error for a post whose slug couldn't be looked up
     */
    fun onPostSlugRequestFailed(statusCode: Int) {
        showFetchOutcomeWithoutContent(
            if (networkUtilsWrapper.isNetworkAvailable()) {
                FetchReaderPostState.fromStatusCode(statusCode)
            } else {
                FetchReaderPostState.Failed.NoNetwork
            }
        )
    }

    fun onMoreButtonClicked() {
        changeMoreMenuVisibility(true)
    }

    fun onMoreMenuDismissed() {
        changeMoreMenuVisibility(false)
    }

    fun onMoreMenuItemClicked(type: ReaderPostCardActionType) {
        val currentUiState = (_uiState.value as? ReaderPostDetailsUiState)
        currentUiState?.let {
            onButtonClicked(currentUiState.postId, currentUiState.blogId, type)
        }
        changeMoreMenuVisibility(false)
    }

    /**
     * Post detail is reachable without the Reader (e.g. from a comment in the WordPress app), where reading
     * preferences have never been offered.
     */
    fun isReadingPreferencesEnabled() =
        readingPreferencesFeatureConfig.isEnabled() && readerAvailability.isReaderAvailable()

    private fun changeMoreMenuVisibility(show: Boolean) {
        val currentUiState = (_uiState.value as? ReaderPostDetailsUiState)
        currentUiState?.let {
            findPost(it.postId, it.blogId)?.let { post ->
                val moreMenuItems = if (show) {
                    readerPostMoreButtonUiStateBuilder.buildMoreMenuItemsBlocking(
                        post,
                        includeBookmark = false,
                        includeReadingPreferences = isReadingPreferencesEnabled(),
                        onButtonClicked = this@ReaderPostDetailViewModel::onButtonClicked
                    )
                } else {
                    null
                }

                _uiState.value = it.copy(moreMenuItems = moreMenuItems)
            }
        }
    }

    fun onFeaturedImageClicked(blogId: Long, featuredImageUrl: String) {
        readerTracker.track(Stat.READER_ARTICLE_FEATURED_IMAGE_TAPPED)
        val site = siteStore.getSiteBySiteId(blogId)
        _navigationEvents.value = Event(
            ReaderNavigationEvents.ShowMediaPreview(site = site, featuredImage = featuredImageUrl)
        )
    }

    fun onCommentSnippetClicked(postId: Long, blogId: Long) {
        if (!commentsSnippetFeatureConfig.isEnabled()) return
        onActionClicked(
            postId,
            blogId,
            COMMENTS,
            ReaderTracker.SOURCE_POST_DETAIL_COMMENT_SNIPPET
        )
    }

    /*
     * opens the comments list scrolled to the tapped comment
     */
    fun onSnippetCommentClicked(blogId: Long, postId: Long, commentId: Long) {
        if (!commentsSnippetFeatureConfig.isEnabled()) return
        _navigationEvents.value = Event(
            ReaderNavigationEvents.ShowReaderComments(
                blogId,
                postId,
                ThreadedCommentsActionSource.READER_POST_DETAILS_COMMENTS,
                commentId
            )
        )
    }

    fun onButtonClicked(postId: Long, blogId: Long, type: ReaderPostCardActionType) {
        onActionClicked(postId, blogId, type, ReaderTracker.SOURCE_POST_DETAIL)
    }

    private fun onActionClicked(postId: Long, blogId: Long, type: ReaderPostCardActionType, source: String) {
        launch {
            findPost(postId, blogId)?.let {
                readerPostCardActionsHandler.onAction(
                    it,
                    type,
                    isBookmarkList = false,
                    source = source
                )
            }
        }
    }

    fun onReblogSiteSelected(siteLocalId: Int) {
        launch {
            val state = reblogUseCase.onReblogSiteSelected(siteLocalId, pendingReblogPost)
            val navigationTarget = reblogUseCase.convertReblogStateToNavigationEvent(state)
            if (navigationTarget != null) {
                _navigationEvents.value = Event(navigationTarget)
            } else {
                _snackbarEvents.value = Event(SnackbarMessageHolder(UiStringRes(R.string.reader_reblog_error)))
            }
            pendingReblogPost = null
        }
    }

    /**
     * Fetches the latest version of the post, then reloads what shows its counts
     */
    fun onRefreshPost() {
        val post = post
        if (post == null || !post.isWP) {
            _postRefreshed.value = Event(PostRefreshed(post = null))
            return
        }
        // refreshPost copies the server's changes into this very post, so remember the body on screen
        val bodyBeforeRefresh = post.text
        // a newer refresh, e.g. of a related post opened since, supersedes this one
        refreshJob?.cancel()
        refreshJob = launch {
            val isChanged = readerPostRepository.refreshPost(post).isNewOrChanged
            // the user may have moved on, e.g. to a related post, while this one was refreshing
            val current = this@ReaderPostDetailViewModel.post
            if (current == null || current.blogId != post.blogId || current.postId != post.postId) {
                _postRefreshed.value = Event(PostRefreshed(post = null))
                return@launch
            }
            onRefreshCommentsData(post.blogId, post.postId)
            val refreshedPost = if (isChanged) {
                withContext(bgDispatcher) { readerPostTableWrapper.getBlogPost(post.blogId, post.postId, false) }
            } else {
                null
            }
            refreshedPost?.let {
                this@ReaderPostDetailViewModel.post = it
                onRefreshLikersData(it)
                onUpdatePost(it)
            }
            val hasNewBody = refreshedPost != null && refreshedPost.text != bodyBeforeRefresh
            _postRefreshed.value = Event(PostRefreshed(this@ReaderPostDetailViewModel.post, hasNewBody))
        }
    }

    fun onUpdatePost(post: ReaderPost) {
        updateUiState { _uiState.value = convertPostToUiState(post) }
    }

    fun onTagItemClicked(tagSlug: String) {
        launch(ioDispatcher) {
            val readerTag = readerUtilsWrapper.getTagFromTagName(tagSlug, FOLLOWED)
            _navigationEvents.postValue(Event(ShowPostsByTag(readerTag)))
        }
    }

    fun handleHeaderAction(action: ReaderPostDetailsHeaderAction) {
        post?.let { onHeaderAction(it, action) }
    }

    private fun onHeaderAction(post: ReaderPost, action: ReaderPostDetailsHeaderAction) {
        when (action) {
            is ReaderPostDetailsHeaderAction.BlogSectionClicked -> onBlogSectionClicked(post.postId, post.blogId)
            is ReaderPostDetailsHeaderAction.FollowClicked -> onButtonClicked(post.postId, post.blogId, FOLLOW)
            is ReaderPostDetailsHeaderAction.TagItemClicked -> onTagItemClicked(action.tagSlug)
            is ReaderPostDetailsHeaderAction.FeaturedImageClicked ->
                onFeaturedImageClicked(action.blogId, action.featuredImageUrl)
            is ReaderPostDetailsHeaderAction.AuthorClicked ->
                onAuthorClicked(post)
        }
    }

    private fun onBlogSectionClicked(postId: Long, blogId: Long) {
        launch {
            findPost(postId, blogId)?.let {
                readerPostCardActionsHandler.handleHeaderClicked(
                    blogId,
                    it.feedId,
                    it.isFollowedByCurrentUser
                )
            }
        }
    }

    private fun onAuthorClicked(post: ReaderPost) {
        val authorName = post.authorName?.takeIf { it.isNotBlank() }
            ?: return
        val blogUrl = post.blogUrl.orEmpty()
            .ifBlank { post.url.orEmpty() }
        _navigationEvents.value = Event(
            ReaderNavigationEvents.ShowAuthorProfile(
                authorName = authorName,
                authorAvatar = post.postAvatar.orEmpty(),
                blogName = post.blogName.orEmpty(),
                blogUrl = blogUrl,
            )
        )
    }

    fun onVisitPostExcerptFooterClicked(postLink: String) {
        _navigationEvents.value = Event(ReaderNavigationEvents.OpenUrl(url = postLink))
    }

    private fun onRelatedPostItemClicked(postId: Long, blogId: Long, isGlobal: Boolean) {
        trackRelatedPostClickAction(postId, blogId, isGlobal)
        _navigationEvents.value = if (isRelatedPost) {
            Event(ReplaceRelatedPostDetailsWithHistory(postId = postId, blogId = blogId, isGlobal = isGlobal))
        } else {
            Event(ShowRelatedPostDetails(postId = postId, blogId = blogId))
        }
    }

    fun onRelatedPostsRequested(sourcePost: ReaderPost) {
        /* Related posts only available for wp.com */
        if (!sourcePost.isWP) return

        launch {
            when (val fetchRelatedPostsState = readerFetchRelatedPostsUseCase.fetchRelatedPosts(sourcePost)) {
                is FetchRelatedPostsState.AlreadyRunning,
                is FetchRelatedPostsState.Failed.NoNetwork,
                is FetchRelatedPostsState.Failed.RequestFailed -> Unit // Do Nothing
                is FetchRelatedPostsState.Success -> updateRelatedPostsUiState(sourcePost, fetchRelatedPostsState)
            }
        }
    }

    private fun trackRelatedPostClickAction(postId: Long, blogId: Long, isGlobal: Boolean) {
        val stat = if (isGlobal) {
            Stat.READER_GLOBAL_RELATED_POST_CLICKED
        } else {
            Stat.READER_LOCAL_RELATED_POST_CLICKED
        }
        readerTracker.trackPost(stat, findPost(blogId, postId))
    }

    private fun findPost(postId: Long, blogId: Long): ReaderPost? {
        return readerPostTableWrapper.getBlogPost(
            blogId,
            postId,
            true
        )
    }

    /** Off the main thread, as whether the post is saved is read from the saved posts cache. */
    private suspend fun convertPostToUiState(
        post: ReaderPost
    ): ReaderPostDetailsUiState {
        val newUiState = withContext(bgDispatcher) {
            postDetailUiStateBuilder.mapPostToUiState(
                post = post,
                onButtonClicked = this@ReaderPostDetailViewModel::onButtonClicked,
                onHeaderAction = { action -> onHeaderAction(post, action) },
            )
        }
        return preserveTransientState(newUiState)
    }

    private fun preserveTransientState(
        newUiState: ReaderPostDetailsUiState
    ): ReaderPostDetailsUiState {
        val currentUiState = _uiState.value as? ReaderPostDetailsUiState
            ?: return newUiState

        var headerUiState = newUiState.headerUiState

        // Keep the follow-action-running flag across re-renders
        if (currentUiState.headerUiState.followButtonUiState.isFollowActionRunning) {
            headerUiState = headerUiState.copy(
                followButtonUiState = headerUiState.followButtonUiState.copy(
                    isFollowActionRunning = true
                )
            )
        }

        // Once the featured image is shown, keep it visible across
        // re-renders so it doesn't flicker when fresh post text causes
        // the deduplication heuristic to change its mind.
        if (currentUiState.headerUiState.featuredImageUiState != null &&
            headerUiState.featuredImageUiState == null
        ) {
            headerUiState = headerUiState.copy(
                featuredImageUiState = currentUiState.headerUiState.featuredImageUiState
            )
        }

        val withHeader = if (headerUiState !== newUiState.headerUiState) {
            newUiState.copy(headerUiState = headerUiState)
        } else {
            newUiState
        }

        // A re-render of the same post keeps the related posts already fetched for it, which the screen renders
        // from this state and would otherwise drop until they're requested again
        val isSamePost = currentUiState.postId == newUiState.postId && currentUiState.blogId == newUiState.blogId
        return if (isSamePost) {
            withHeader.copy(
                localRelatedPosts = currentUiState.localRelatedPosts,
                globalRelatedPosts = currentUiState.globalRelatedPosts,
            )
        } else {
            withHeader
        }
    }

    private fun convertRelatedPostsToUiState(
        sourcePost: ReaderPost,
        relatedPosts: ReaderSimplePostList,
        isGlobal: Boolean
    ) = postDetailUiStateBuilder.mapRelatedPostsToUiState(
        sourcePost = sourcePost,
        relatedPosts = relatedPosts,
        isGlobal = isGlobal,
        onItemClicked = this@ReaderPostDetailViewModel::onRelatedPostItemClicked
    )

    private fun updatePostDetailsUi() {
        post?.let {
            readerTracker.trackPost(Stat.READER_ARTICLE_RENDERED, it)
            _navigationEvents.postValue(Event(ShowPostInWebView(it)))
            onUpdatePost(it)
            onRefreshLikersData(it)
            if (commentsSnippetFeatureConfig.isEnabled()) {
                onRefreshCommentsData(it.blogId, it.postId)
            }
        }
    }

    /**
     * Moves the header's subscribe button to the subscription the Reader holds for the post's blog.
     *
     * The button is otherwise only moved by [ReaderPostCardActionsHandler.followStatusUpdated], which carries
     * only the subscriptions made through that handler. A subscription made anywhere else -- from the liker
     * profile the likes list opens, for one -- leaves the button showing what it was built with, while the next
     * tap takes its direction from the Reader's own subscriptions and so goes the opposite way to what the
     * button offers.
     *
     * The subscription is read with [ReaderBlogTableWrapper.isSiteFollowed], which is the same read the tap
     * takes its direction from, so the two cannot disagree. The post's own follow flag is not used: it is
     * written to a different table, which a subscription only updates for a site the Reader already holds a row
     * for, and it is carried on rows that unsubscribing deletes.
     *
     * Called when the screen comes back, by which time a subscription made on top of it has been written. A
     * change of this screen's own is left alone while it is still running, since the handler reports its
     * outcome, including a revert if the request failed.
     */
    fun refreshFollowState() {
        val currentUiState = _uiState.value as? ReaderPostDetailsUiState ?: return
        val followButtonUiState = currentUiState.headerUiState.followButtonUiState
        if (followButtonUiState.isFollowActionRunning) return

        val isFollowed = readerBlogTableWrapper.isSiteFollowed(currentUiState.blogId, post?.feedId ?: 0L)
        if (isFollowed != followButtonUiState.isFollowed) {
            updateFollowButtonUiState(
                currentUiState = currentUiState,
                isFollowed = isFollowed,
                isFollowActionRunning = false
            )
        }
    }

    private fun updateFollowButtonUiState(
        currentUiState: ReaderPostDetailsUiState,
        isFollowed: Boolean,
        isFollowActionRunning: Boolean,
    ) {
        val updatedFollowButtonUiState = currentUiState
            .headerUiState
            .followButtonUiState
            .copy(
                isFollowed = isFollowed,
                isFollowActionRunning = isFollowActionRunning
            )

        val updatedHeaderUiState = currentUiState
            .headerUiState
            .copy(followButtonUiState = updatedFollowButtonUiState)

        _uiState.value = currentUiState.copy(headerUiState = updatedHeaderUiState)
    }

    private val uiStateMutex = Mutex()

    /**
     * Runs [update] after the ones before it. The state is built off the main thread, where updates could
     * otherwise finish out of order and an older one overwrite a newer one.
     */
    private fun updateUiState(update: suspend () -> Unit) {
        // undispatched, so updates queue for the lock in the order they're asked for
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            uiStateMutex.withLock { update() }
        }
    }

    private fun updatePostActions(post: ReaderPost) {
        updateUiState {
            // off the main thread, as whether the post is saved is read from the saved posts cache
            val actions = withContext(bgDispatcher) {
                postDetailUiStateBuilder.buildPostActions(post, this@ReaderPostDetailViewModel::onButtonClicked)
            }
            // unless another post is showing by now
            (_uiState.value as? ReaderPostDetailsUiState)
                ?.takeIf { it.postId == post.postId && it.blogId == post.blogId }
                ?.let { _uiState.value = it.copy(actions = actions) }
        }
    }

    private fun updateRelatedPostsUiState(sourcePost: ReaderPost, state: FetchRelatedPostsState.Success) {
        // The displayed post can have been replaced while the request was in flight - a tapped
        // related post, or back out of one. These cards belong to the post that asked for them,
        // and their clicks are tracked against it, so they must not land on a different post.
        if (sourcePost.blogId != post?.blogId || sourcePost.postId != post?.postId) return

        (_uiState.value as? ReaderPostDetailsUiState)?.let {
            _uiState.value = it.copy(
                localRelatedPosts = convertRelatedPostsToUiState(
                    sourcePost = sourcePost,
                    relatedPosts = state.localRelatedPosts,
                    isGlobal = false
                ),
                globalRelatedPosts = convertRelatedPostsToUiState(
                    sourcePost = sourcePost,
                    relatedPosts = state.globalRelatedPosts,
                    isGlobal = true
                )
            )
        }
    }

    private fun trackAndUpdateNotAuthorisedErrorState() {
        trackNotAuthorisedState()

        _uiState.value = ErrorUiState(
            message = UiStringRes(getNotAuthorisedErrorMessageRes()),
            signInButtonVisibility = shouldOfferSignIn,
            openInBrowserButtonVisibility = interceptedUri != null
        )
    }

    private fun trackNotAuthorisedState() {
        if (shouldOfferSignIn) {
            post?.let { readerTracker.trackPost(Stat.READER_WPCOM_SIGN_IN_NEEDED, it) }
        }
        post?.let { readerTracker.trackPost(Stat.READER_USER_UNAUTHORIZED, it) }
    }

    private fun getNotAuthorisedErrorMessageRes() = if (!shouldOfferSignIn) {
        if (interceptedUri == null) {
            R.string.reader_err_get_post_not_authorized
        } else {
            R.string.reader_err_get_post_not_authorized_fallback
        }
    } else {
        if (interceptedUri == null) {
            R.string.reader_err_get_post_not_authorized_signin
        } else {
            R.string.reader_err_get_post_not_authorized_signin_fallback
        }
    }

    private fun buildLikersUiState(updateLikesState: GetLikesState?): TrainOfFacesUiState {
        val (likers, numLikes) = getLikersEssentials(updateLikesState)

        var showEmptyState = false
        var emptyStateTitle: UiString? = null

        if (updateLikesState is Failure) {
            updateLikesState.emptyStateData.let {
                showEmptyState = it.showEmptyState
                emptyStateTitle = it.title
            }
        }

        val showLikeFacesTrainContainer = post?.let {
            it.isWP && numLikes > 0 && (likers.isNotEmpty() || showEmptyState)
        } ?: false

        val engageItemsList = if (showLikeFacesTrainContainer) {
            likers + getLikersFacesText(showEmptyState, numLikes)
        } else {
            listOf()
        }

        val goingToShowFaces = showLikeFacesTrainContainer && !showEmptyState

        val contentDescription = getContentDescription(goingToShowFaces, engageItemsList)

        return TrainOfFacesUiState(
            showLikeFacesTrainContainer = showLikeFacesTrainContainer,
            engageItemsList = engageItemsList,
            showEmptyState = showEmptyState,
            emptyStateTitle = emptyStateTitle,
            contentDescription = contentDescription,
            goingToShowFaces = goingToShowFaces
        )
    }

    private fun getContentDescription(
        goingToShowFaces: Boolean,
        items: List<TrainOfAvatarsItem>
    ) = if (goingToShowFaces) {
        when (val lastItem = items.lastOrNull()) {
            is TrailingLabelTextItem -> lastItem.text
            is AvatarItem, null -> UiStringText("")
        }
    } else {
        UiStringText("")
    }

    @Suppress("LongMethod")
    private fun getLikersFacesText(showEmptyState: Boolean, numLikes: Int): List<TrainOfAvatarsItem> {
        @AttrRes val labelColor = R.attr.wpColorOnSurfaceMedium
        return when {
            showEmptyState -> {
                listOf()
            }
            numLikes == 1 -> {
                TrailingLabelTextItem(
                    UiStringText(
                        htmlMessageUtils.getHtmlMessageFromStringFormatResId(R.string.like_title_singular)
                    ),
                    labelColor
                ).toList()
            }
            numLikes > 1 -> {
                TrailingLabelTextItem(
                    UiStringText(
                        htmlMessageUtils.getHtmlMessageFromStringFormatResId(
                            R.string.like_title_plural,
                            numLikes
                        )
                    ),
                    labelColor
                ).toList()
            }
            else -> {
                listOf()
            }
        }
    }

    private fun TrailingLabelTextItem.toList() = listOf(this)

    private fun getLikersEssentials(updateLikesState: GetLikesState?): Triple<List<TrainOfAvatarsItem>, Int, Boolean> {
        return when (updateLikesState) {
            is LikesData -> {
                val liked = isLikedByCurrentUser(updateLikesState.iLike)
                Triple(
                    engagementUtils.likesToTrainOfFaces(updateLikesState.likes.manageSelfLike(liked)),
                    updateLikesState.expectedNumLikes,
                    liked
                )
            }
            is Failure -> {
                val liked = isLikedByCurrentUser(updateLikesState.iLike)
                Triple(
                    engagementUtils.likesToTrainOfFaces(updateLikesState.cachedLikes.manageSelfLike(liked)),
                    updateLikesState.expectedNumLikes,
                    liked
                )
            }
            Loading, null -> Triple(listOf(), 0, false)
        }
    }

    private fun List<LikeModel>.manageSelfLike(iLiked: Boolean): List<LikeModel> {
        return this.take(MAX_NUM_LIKES_FACES_WITH_SELF).filter {
            it.likerId != accountStore.account.userId
        }.take(MAX_NUM_LIKES_FACES_WITHOUT_SELF).let { likersList ->
            if (iLiked) {
                likersList + LikeModel().apply {
                    likerId = accountStore.account.userId
                    likerAvatarUrl = accountStore.account.avatarUrl
                }
            } else {
                likersList
            }
        }
    }

    private fun isLikedByCurrentUser(iLiked: Boolean?): Boolean {
        return iLiked ?: post?.isLikedByCurrentUser ?: false
    }

    fun onLikesClicked() {
        post?.let { readerPost ->
            _navigationEvents.value = Event(
                ShowEngagedPeopleList(
                    readerPost.blogId,
                    readerPost.postId,
                    HeaderData(
                        AuthorNameString(readerPost.authorName),
                        readerPost.title,
                        readerPost.postAvatar,
                        readerPost.authorId,
                        readerPost.authorBlogId,
                        readerPost.authorBlogUrl,
                        lastRenderedLikesData?.numLikes ?: readerPost.numLikes
                    )
                )
            )
        }
    }

    sealed class UiState(
        val loadingVisible: Boolean = false,
        val errorVisible: Boolean = false
    ) {
        object LoadingUiState : UiState(loadingVisible = true)

        data class ErrorUiState(
            val message: UiString?,
            val signInButtonVisibility: Boolean = false,
            val openInBrowserButtonVisibility: Boolean = false
        ) : UiState(errorVisible = true)

        data class ReaderPostDetailsUiState(
            val postId: Long,
            val blogId: Long,
            val headerUiState: ReaderPostDetailsHeaderUiState,
            val excerptFooterUiState: ExcerptFooterUiState?,
            val moreMenuItems: List<ReaderPostCardAction>? = null,
            val actions: ReaderPostActions,
            val localRelatedPosts: RelatedPostsUiState? = null,
            val globalRelatedPosts: RelatedPostsUiState? = null
        ) : UiState() {
            data class ExcerptFooterUiState(val visitPostExcerptFooterLinkText: UiString? = null, val postLink: String?)

            data class RelatedPostsUiState(
                val cards: List<ReaderRelatedPostUiState>?,
                val isGlobal: Boolean,
                val headerLabel: UiString?,
                val railcarJsonStrings: List<String?>
            ) {
                data class ReaderRelatedPostUiState(
                    val postId: Long,
                    val blogId: Long,
                    val isGlobal: Boolean,
                    val title: UiString?,
                    val excerpt: UiString?,
                    val featuredImageUrl: String?,
                    val featuredImageVisibility: Boolean,
                    val featuredImageCornerRadius: UiDimen,
                    val onItemClicked: (Long, Long, Boolean) -> Unit
                )
            }
        }
    }

    private fun fetchCommentSnippet(blogId: Long, postId: Long) {
        commentSnippetJob?.cancel()
        commentSnippetJob = launch(mainDispatcher) {
            _commentSnippetState.value = CommentSnippetState.Loading
            val result = readerCommentRepository.fetchCommentsForSnippet(blogId, postId)
            val comments = post?.let {
                withContext(bgDispatcher) {
                    readerCommentTableWrapper.getCommentsForPostSnippet(
                        it,
                        READER_COMMENTS_TO_REQUEST_FOR_POST_SNIPPET
                    ) ?: ReaderCommentList()
                }
            }
            _commentSnippetState.value = getUpdatedSnippetState(comments, result)
        }
    }

    fun onUserNavigateFromComments() {
        // reload post from DB (including text column for featured image
        // deduplication) and update UI state
        (_uiState.value as? ReaderPostDetailsUiState)?.let { state ->
            launch(mainDispatcher) {
                val reloadedPost = withContext(bgDispatcher) {
                    readerPostTableWrapper.getBlogPost(
                        state.blogId, state.postId, false
                    )
                }
                reloadedPost?.let { post ->
                    this@ReaderPostDetailViewModel.post = post
                    onUpdatePost(post)
                }
            }
        }

        if (commentsSnippetFeatureConfig.isEnabled()) {
            // reload comments from DB and update comments snippet if they are not being loaded
            if (_commentSnippetState.value !is CommentSnippetState.Loading) {
                launch(mainDispatcher) {
                    val comments: ReaderCommentList? = post?.let {
                        withContext(bgDispatcher) {
                            readerCommentTableWrapper.getCommentsForPostSnippet(
                                it,
                                READER_COMMENTS_TO_REQUEST_FOR_POST_SNIPPET
                            ) ?: ReaderCommentList()
                        }
                    }

                    _commentSnippetState.value = getUpdatedSnippetState(comments, CHANGED)
                }
            }
        }
    }

    private fun getUpdatedSnippetState(comments: ReaderCommentList?, result: UpdateResult): CommentSnippetState {
        return if (comments == null) {
            lastRenderedRepliesData = null
            CommentSnippetState.Failure(UiStringRes(R.string.reader_comments_post_fetch_failure))
        } else {
            when (result) {
                HAS_NEW, REPLACED, DEFERRED, CHANGED, UNCHANGED -> {
                    lastRenderedRepliesData = RenderedRepliesData(
                        blogId = post?.blogId,
                        postId = post?.postId,
                        numReplies = post?.numReplies
                    )

                    if (comments.isNotEmpty()) {
                        CommentSnippetData(comments = comments)
                    } else {
                        CommentSnippetState.Empty(
                            UiStringRes(
                                if (post?.isCommentsOpen != false) {
                                    R.string.reader_empty_comments
                                } else {
                                    R.string.reader_label_comments_closed
                                }
                            )
                        )
                    }
                }
                FAILED -> {
                    lastRenderedRepliesData = null
                    if (!networkUtilsWrapper.isNetworkAvailable()) {
                        CommentSnippetState.Failure(UiStringRes(R.string.no_network_message))
                    } else {
                        CommentSnippetState.Failure(UiStringRes(R.string.reader_comments_fetch_failure))
                    }
                }
            }
        }
    }

    override fun onCleared() {
        getLikesJob?.cancel()
        getLikesHandler.clear()
        readerPostCardActionsHandler.onCleared()
    }

    fun onArticleTextCopied() {
        readerTracker.track(Stat.READER_ARTICLE_TEXT_COPIED)
    }

    fun onArticleTextHighlighted() {
        readerTracker.track(Stat.READER_ARTICLE_TEXT_HIGHLIGHTED)
    }

    companion object {
        @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
        const val MAX_NUM_LIKES_FACES_WITH_SELF = 6

        @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
        const val MAX_NUM_LIKES_FACES_WITHOUT_SELF = 5
    }
}
