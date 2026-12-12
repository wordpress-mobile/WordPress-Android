package org.wordpress.android.ui.reader.viewmodels.tagsfeed

import androidx.annotation.VisibleForTesting
import androidx.lifecycle.LiveData
import androidx.lifecycle.MediatorLiveData
import androidx.lifecycle.asFlow
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import org.wordpress.android.R
import org.wordpress.android.analytics.AnalyticsTracker
import org.wordpress.android.datasets.wrappers.ReaderPostTableWrapper
import org.wordpress.android.datasets.wrappers.ReaderTagTableWrapper
import org.wordpress.android.models.ReaderPost
import org.wordpress.android.models.ReaderPostList
import org.wordpress.android.models.ReaderTag
import org.wordpress.android.modules.BG_THREAD
import org.wordpress.android.ui.pages.SnackbarMessageHolder
import org.wordpress.android.ui.reader.discover.ReaderNavigationEvents
import org.wordpress.android.ui.reader.discover.ReaderPostCardAction
import org.wordpress.android.ui.reader.discover.ReaderPostCardAction.PrimaryAction
import org.wordpress.android.ui.reader.discover.ReaderPostCardActionType
import org.wordpress.android.ui.reader.discover.ReaderPostCardActionsHandler
import org.wordpress.android.ui.reader.discover.ReaderPostMoreButtonUiStateBuilder
import org.wordpress.android.ui.reader.exceptions.ReaderPostFetchException
import org.wordpress.android.ui.reader.repository.ReaderPostRepository
import org.wordpress.android.ui.reader.repository.usecases.PostLikeUseCase
import org.wordpress.android.ui.reader.saved.ReaderSavedPostsRepository
import org.wordpress.android.ui.reader.tracker.ReaderTracker
import org.wordpress.android.ui.reader.views.compose.tagsfeed.TagsFeedMoreMenu
import org.wordpress.android.ui.reader.views.compose.tagsfeed.TagsFeedPostItem
import org.wordpress.android.util.NetworkUtilsWrapper
import org.wordpress.android.viewmodel.Event
import org.wordpress.android.viewmodel.ScopedViewModel
import org.wordpress.android.viewmodel.SingleLiveEvent
import org.wordpress.android.viewmodel.helpers.ConnectionStatus
import javax.inject.Inject
import javax.inject.Named

@HiltViewModel
class ReaderTagsFeedViewModel @Inject constructor(
    @Named(BG_THREAD) private val bgDispatcher: CoroutineDispatcher,
    private val readerPostRepository: ReaderPostRepository,
    private val readerTagsFeedUiStateMapper: ReaderTagsFeedUiStateMapper,
    private val readerPostCardActionsHandler: ReaderPostCardActionsHandler,
    private val postLikeUseCase: PostLikeUseCase,
    private val readerPostTableWrapper: ReaderPostTableWrapper,
    private val readerTagTableWrapper: ReaderTagTableWrapper,
    private val readerPostMoreButtonUiStateBuilder: ReaderPostMoreButtonUiStateBuilder,
    private val readerTracker: ReaderTracker,
    private val networkUtilsWrapper: NetworkUtilsWrapper,
    private val connectionStatus: LiveData<ConnectionStatus>,
    private val savedPostsRepository: ReaderSavedPostsRepository,
) : ScopedViewModel(bgDispatcher) {
    private val _uiStateFlow: MutableStateFlow<UiState> = MutableStateFlow(UiState.Initial)
    val uiStateFlow: StateFlow<UiState> = _uiStateFlow

    private val _actionEvents = SingleLiveEvent<ActionEvent>()
    val actionEvents: LiveData<ActionEvent> = _actionEvents

    private val _navigationEvents = MediatorLiveData<Event<ReaderNavigationEvents>>()
    val navigationEvents: LiveData<Event<ReaderNavigationEvents>> = _navigationEvents

    // Unlike the snackbarEvents observable which only expects messages from ReaderPostCardActionsHandler,
    // this observable is controlled by this ViewModel.
    private val _errorMessageEvents = MediatorLiveData<Event<Int>>()
    val errorMessageEvents: LiveData<Event<Int>> = _errorMessageEvents

    // This observable just expects messages from ReaderPostCardActionsHandler. Nothing is directly triggered
    // from this ViewModel.
    private val _snackbarEvents = MediatorLiveData<Event<SnackbarMessageHolder>>()
    val snackbarEvents: LiveData<Event<SnackbarMessageHolder>> = _snackbarEvents

    private var hasInitialized = false

    fun onViewCreated() {
        if (!hasInitialized) {
            hasInitialized = true
            readerPostCardActionsHandler.initScope(viewModelScope)
            initNavigationEvents()
            initSnackbarEvents()
            initUiState()
            refreshCachedRowsOnReconnect()
        }
    }

    /**
     * A cached row whose fetch failed keeps its posts and isn't fetched again, so once the connection is back every
     * row with posts is fetched again as it comes into view
     */
    private fun refreshCachedRowsOnReconnect() {
        launch {
            connectionStatus.asFlow()
                .filter { it == ConnectionStatus.AVAILABLE }
                .collect { updateTagFeedItems { it.withNeedsRefresh(true) } }
        }
    }

    fun onTagsChanged(tags: List<ReaderTag>) {
        return _uiStateFlow.update { currentState ->
            when {
                tags.isEmpty() -> {
                    UiState.Empty(::onOpenTagsListClick)
                }

                currentState is UiState.Loaded -> {
                    val currentTags = currentState.data.map { it.tagChip.tag }
                    if (currentState.isRefreshing) {
                        refreshedStateForTags(currentState, tags)
                    } else if (currentTags != tags) {
                        updateLoadedStateWithTags(currentState, tags)
                    } else {
                        currentState
                    }
                }

                else -> {
                    // Add tags to the list with the posts initial/loading UI
                    initialStateForTags(tags)
                }
            }
        }
    }

    private fun initialStateForTags(tags: List<ReaderTag>) = readerTagsFeedUiStateMapper.mapInitialPostsUiState(
        tags,
        false,
        ::onTagChipClick,
        ::onMoreFromTagClick,
        ::onItemEnteredView,
        ::onRefresh
    )

    private fun initNavigationEvents() {
        _navigationEvents.addSource(readerPostCardActionsHandler.navigationEvents) { event ->
            _navigationEvents.value = event
        }
    }

    private fun initSnackbarEvents() {
        _snackbarEvents.addSource(readerPostCardActionsHandler.snackbarEvents) { event ->
            _snackbarEvents.value = event
        }
    }

    private fun initUiState() {
        val isOnline = networkUtilsWrapper.isNetworkAvailable()
        _uiStateFlow.value = if (isOnline) UiState.Loading else UiState.NoConnection(::onNoConnectionRetryClick)
        showCachedTags(isOnline)
    }

    /**
     * The followed tags otherwise arrive only after they're fetched, which never happens offline, so start with the
     * ones in the DB, each showing its cached posts until it's refreshed. Offline, this only replaces the no
     * connection state if there are cached posts to show.
     */
    private fun showCachedTags(isOnline: Boolean) {
        launch {
            val data = readerTagTableWrapper.getFollowedTags().map { tag ->
                cachedTagFeedItem(tag)?.withNeedsRefresh(true) ?: initialTagFeedItem(tag)
            }
            if (data.isEmpty() || (!isOnline && data.none { it.postList is PostList.Loaded })) return@launch
            _uiStateFlow.update {
                val isWaitingForTags = it is UiState.Loading || it is UiState.NoConnection
                if (isWaitingForTags) UiState.Loaded(data, onRefresh = ::onRefresh) else it
            }
        }
    }

    private fun updateLoadedStateWithTags(state: UiState.Loaded, tags: List<ReaderTag>): UiState.Loaded {
        val currentTagsMap = state.data.associateBy { it.tagChip.tag.tagSlug }
        val updatedData = tags.map { tag ->
            currentTagsMap[tag.tagSlug] ?: initialTagFeedItem(tag)
        }
        return state.copy(data = updatedData)
    }

    /**
     * After a pull to refresh, rows showing posts keep them and are fetched again as they come into view, so they
     * don't flash their loading state or lose their place. A row still loading keeps its fetch, and the rest start
     * over.
     */
    private fun refreshedStateForTags(state: UiState.Loaded, tags: List<ReaderTag>): UiState.Loaded {
        val currentItems = state.data.associateBy { it.tagChip.tag.tagSlug }
        val refreshedData = tags.map { tag ->
            val current = currentItems[tag.tagSlug]
            when (current?.postList) {
                is PostList.Loaded -> current.withNeedsRefresh(true)
                PostList.Loading -> current
                else -> initialTagFeedItem(tag)
            }
        }
        return state.copy(data = refreshedData, isRefreshing = false)
    }

    private fun onNoConnectionRetryClick() {
        _uiStateFlow.value = UiState.Loading
        if (networkUtilsWrapper.isNetworkAvailable()) {
            _actionEvents.value = ActionEvent.RefreshTags
        } else {
            // delay a bit before returning to NoConnection for a better feedback to the user
            launch {
                delay(NO_CONNECTION_DELAY)
                // the cached tags may have been shown meanwhile
                _uiStateFlow.update {
                    if (it is UiState.Loading) UiState.NoConnection(::onNoConnectionRetryClick) else it
                }
            }
        }
    }

    /**
     * Fetches the tag's newest posts, updating only that tag's row. Cached posts are shown while the newest are
     * fetched, and are kept if the fetch fails.
     */
    @Suppress("SwallowedException")
    private suspend fun fetchTag(tag: ReaderTag) {
        val hasCachedPosts = showCachedPosts(tag)
        val cardsBeforeFetch = shownCards(tag)
        val posts = try {
            readerPostRepository.fetchNewerPostsForTag(tag)
        } catch (e: ReaderPostFetchException) {
            null
        }
        when {
            !posts.isNullOrEmpty() -> {
                // the fetch was answered before these likes, so it saved each post's older like state
                val likedDuringFetch = shownCards(tag).filter { card ->
                    val before = cardsBeforeFetch.firstOrNull { it.isSamePost(card) }
                    before != null && before.isPostLiked != card.isPostLiked
                }
                likedDuringFetch.forEach { readerPostRepository.restoreLocalLike(it.blogId, it.postId, it.isPostLiked) }
                val freshItem = mapLoadedTagFeedItem(tag, posts)
                updateTagFeedItem(tag) { freshItem.keepingCardStateFrom(it, likedDuringFetch) }
            }
            // the cached cards stay as they are, with any like or open menu since they were shown
            hasCachedPosts -> Unit
            else -> {
                val errorType = if (posts == null) ErrorType.Default else ErrorType.NoContent
                updateTagFeedItem(tag) { mapErrorTagFeedItem(tag, errorType) }
            }
        }
    }

    /**
     * Shows the tag's cached posts while it's fetched, or its loading state if there are none, and returns whether
     * there were any. Cards the tag already shows from the cache are left as they are.
     */
    private fun showCachedPosts(tag: ReaderTag): Boolean {
        val isShowingCache = findTagFeedItem(tag)?.postList.let { it is PostList.Loaded && it.needsRefresh }
        if (isShowingCache) {
            updateTagFeedItem(tag) { it.withNeedsRefresh(false) }
            return true
        }
        val cachedItem = cachedTagFeedItem(tag)
        updateTagFeedItem(tag) {
            cachedItem ?: readerTagsFeedUiStateMapper.mapLoadingTagFeedItem(
                tag = tag,
                onTagChipClick = ::onTagChipClick,
                onMoreFromTagClick = ::onMoreFromTagClick,
                onItemEnteredView = ::onItemEnteredView,
            )
        }
        return cachedItem != null
    }

    private fun cachedTagFeedItem(tag: ReaderTag): TagFeedItem? =
        readerPostRepository.getCachedPostsForTag(tag).takeIf { it.isNotEmpty() }?.let { mapLoadedTagFeedItem(tag, it) }

    private fun initialTagFeedItem(tag: ReaderTag) = readerTagsFeedUiStateMapper.mapInitialTagFeedItem(
        tag = tag,
        onTagChipClick = ::onTagChipClick,
        onMoreFromTagClick = ::onMoreFromTagClick,
        onItemEnteredView = ::onItemEnteredView,
    )

    private fun TagFeedItem.withNeedsRefresh(needsRefresh: Boolean) =
        (postList as? PostList.Loaded)?.let { copy(postList = it.copy(needsRefresh = needsRefresh)) } ?: this

    private fun findTagFeedItem(tag: ReaderTag) =
        (_uiStateFlow.value as? UiState.Loaded)?.data?.firstOrNull { it.tagChip.tag == tag }

    private fun shownCards(tag: ReaderTag) = (findTagFeedItem(tag)?.postList as? PostList.Loaded)?.items.orEmpty()

    /**
     * Fresh cards for posts the tag already shows keep a like that's still being sent or was made during the fetch
     * ([likedDuringFetch]), and an open more menu, which the fresh posts know nothing about
     */
    private fun TagFeedItem.keepingCardStateFrom(
        current: TagFeedItem,
        likedDuringFetch: List<TagsFeedPostItem>,
    ): TagFeedItem {
        val shown = (current.postList as? PostList.Loaded)?.items.orEmpty()
        val fresh = postList as? PostList.Loaded ?: return this
        return copy(postList = fresh.copy(items = fresh.items.map { item ->
            val old = shown.firstOrNull { it.isSamePost(item) }
            val isLikedDuringFetch = likedDuringFetch.any { it.isSamePost(item) }
            when {
                old == null -> item
                // the like's state as the card shows it, which the fetch's posts predate
                !old.isLikeButtonEnabled || isLikedDuringFetch -> item.copy(
                    isPostLiked = old.isPostLiked,
                    isLikeButtonEnabled = old.isLikeButtonEnabled,
                    moreMenu = old.moreMenu,
                )
                // only the menu: the fresh post's like state is newer than the card's
                else -> item.copy(moreMenu = old.moreMenu)
            }
        }))
    }

    private fun mapLoadedTagFeedItem(tag: ReaderTag, posts: ReaderPostList) =
        readerTagsFeedUiStateMapper.mapLoadedTagFeedItem(
            tag = tag,
            posts = posts,
            onTagChipClick = ::onTagChipClick,
            onMoreFromTagClick = ::onMoreFromTagClick,
            onSiteClick = ::onSiteClick,
            onPostCardClick = ::onPostCardClick,
            onPostLikeClick = ::onPostLikeClick,
            onPostMoreMenuClick = ::onPostMoreMenuClick,
            onSaveClick = ::onSaveClick,
            onItemEnteredView = ::onItemEnteredView,
        )

    private fun mapErrorTagFeedItem(tag: ReaderTag, errorType: ErrorType) =
        readerTagsFeedUiStateMapper.mapErrorTagFeedItem(
            tag = tag,
            errorType = errorType,
            onTagChipClick = ::onTagChipClick,
            onMoreFromTagClick = ::onMoreFromTagClick,
            onRetryClick = ::onRetryClick,
            onItemEnteredView = ::onItemEnteredView,
        )

    /**
     * Updates the tag's feed item, as it is now, atomically so we don't lose any updates. Only a shown list of tags
     * is updated: a fetch that ends after the screen moved on (to the empty state, say) changes nothing.
     */
    private fun updateTagFeedItem(tag: ReaderTag, transform: (TagFeedItem) -> TagFeedItem) =
        updateTagFeedItems { if (it.tagChip.tag == tag) transform(it) else it }

    private fun updateTagFeedItems(transform: (TagFeedItem) -> TagFeedItem) {
        _uiStateFlow.update { uiState ->
            if (uiState !is UiState.Loaded) return@update uiState
            uiState.copy(data = uiState.data.map(transform))
        }
    }

    @VisibleForTesting
    fun onRefresh() {
        if (!networkUtilsWrapper.isNetworkAvailable()) {
            _errorMessageEvents.postValue(Event(R.string.no_network_message))
            return
        }

        _uiStateFlow.update {
            (it as? UiState.Loaded)?.copy(isRefreshing = true) ?: it
        }
        _actionEvents.value = ActionEvent.RefreshTags
    }

    fun onBackFromTagDetails() {
        if (!networkUtilsWrapper.isNetworkAvailable()) return

        _actionEvents.value = ActionEvent.RefreshTags
    }

    @VisibleForTesting
    fun onItemEnteredView(item: TagFeedItem) {
        val postList = item.postList
        val needsFetch = postList == PostList.Initial || (postList as? PostList.Loaded)?.needsRefresh == true
        if (!needsFetch) {
            // do nothing as it's still loading, already loaded or being refreshed
            return
        }

        launch {
            fetchTag(item.tagChip.tag)
        }
    }

    @VisibleForTesting
    fun onOpenTagsListClick() {
        _actionEvents.value = ActionEvent.ShowTagsList
    }

    @VisibleForTesting
    fun onTagChipClick(readerTag: ReaderTag) {
        readerTracker.track(AnalyticsTracker.Stat.READER_TAGS_FEED_HEADER_TAPPED)
        _actionEvents.value = ActionEvent.FilterTagPostsFeed(readerTag)
    }

    @VisibleForTesting
    fun onMoreFromTagClick(readerTag: ReaderTag) {
        readerTracker.track(AnalyticsTracker.Stat.READER_TAGS_FEED_MORE_FROM_TAG_TAPPED)
        _actionEvents.value = ActionEvent.OpenTagPostList(readerTag)
    }

    @VisibleForTesting
    fun onRetryClick(readerTag: ReaderTag) {
        launch {
            fetchTag(readerTag)
        }
    }

    @VisibleForTesting
    fun onSiteClick(postItem: TagsFeedPostItem) {
        launch {
            findPost(postItem.postId, postItem.blogId)?.let {
                _navigationEvents.postValue(
                    Event(
                        ReaderNavigationEvents.ShowBlogPreview(
                            it.blogId,
                            it.feedId,
                            it.isFollowedByCurrentUser
                        )
                    )
                )
            }
        }
    }

    @VisibleForTesting
    fun onPostCardClick(postItem: TagsFeedPostItem) {
        launch {
            findPost(postItem.postId, postItem.blogId)?.let {
                readerTracker.trackBlog(
                    AnalyticsTracker.Stat.READER_POST_CARD_TAPPED,
                    it.blogId,
                    it.feedId,
                    it.isFollowedByCurrentUser,
                    ReaderTracker.SOURCE_TAGS_FEED,
                )
                readerPostCardActionsHandler.handleOnItemClicked(
                    it,
                    ReaderTracker.SOURCE_TAGS_FEED
                )
            }
        }
    }

    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    fun onPostLikeClick(postItem: TagsFeedPostItem) {
        // Immediately update the UI and disable the like button. If the request fails, show error and revert UI state.
        // If the request fails or succeeds, the like button is enabled again.
        val isPostLikedUpdated = !postItem.isPostLiked
        updatePostItemUI(
            postItemToUpdate = postItem,
            isPostLikedUpdated = isPostLikedUpdated,
            isLikeButtonEnabled = false,
        )

        // After updating the like button UI to the intended state and disabling the like button, send a request to the
        // like endpoint by using the PostLikeUseCase
        likePostRemote(postItem, isPostLikedUpdated)
    }

    /*
     * sets the like state on every card showing the post, starting from each card as it is now
     */
    private fun updatePostItemUI(
        postItemToUpdate: TagsFeedPostItem,
        isPostLikedUpdated: Boolean,
        isLikeButtonEnabled: Boolean,
    ) = updatePostItems { item ->
        if (item.isSamePost(postItemToUpdate)) {
            item.copy(isPostLiked = isPostLikedUpdated, isLikeButtonEnabled = isLikeButtonEnabled)
        } else {
            item
        }
    }

    private fun likePostRemote(postItem: TagsFeedPostItem, isPostLikedUpdated: Boolean) {
        launch {
            findPost(postItem.postId, postItem.blogId)?.let { post ->
                postLikeUseCase.perform(
                    post,
                    !post.isLikedByCurrentUser,
                    ReaderTracker.SOURCE_TAGS_FEED
                ).collect {
                    when (it) {
                        is PostLikeUseCase.PostLikeState.Success -> {
                            // Re-enable like button without changing the current post item UI.
                            updatePostItemUI(
                                postItemToUpdate = postItem,
                                isPostLikedUpdated = isPostLikedUpdated,
                                isLikeButtonEnabled = true,
                            )
                        }

                        is PostLikeUseCase.PostLikeState.Failed.NoNetwork -> {
                            // Revert post item like button UI to the previous state and re-enable like button.
                            updatePostItemUI(
                                postItemToUpdate = postItem,
                                isPostLikedUpdated = !isPostLikedUpdated,
                                isLikeButtonEnabled = true,
                            )
                            _errorMessageEvents.postValue(Event(R.string.no_network_message))
                        }

                        is PostLikeUseCase.PostLikeState.Failed.RequestFailed -> {
                            // Revert post item like button UI to the previous state and re-enable like button.
                            updatePostItemUI(
                                postItemToUpdate = postItem,
                                isPostLikedUpdated = !isPostLikedUpdated,
                                isLikeButtonEnabled = true,
                            )
                            _errorMessageEvents.postValue(Event(R.string.reader_error_request_failed_title))
                        }

                        else -> {
                            // no-op
                        }
                    }
                }
            }
        }
    }

    private fun onPostMoreMenuClick(postItem: TagsFeedPostItem) {
        readerTracker.track(AnalyticsTracker.Stat.POST_CARD_MORE_TAPPED)
        launch {
            findPost(postItem.postId, postItem.blogId)?.let { post ->
                val moreMenu = TagsFeedMoreMenu(tileMenuItems(post, postItem), onDismiss = ::closeMoreMenu)
                // only the tapped card, since a post under two tags has a card in each row
                updatePostItems { item ->
                    val isCard = item.tagSlug == postItem.tagSlug && item.isSamePost(postItem)
                    item.withMoreMenu(if (isCard) moreMenu else null)
                }
            }
        }
    }

    /**
     * The gallery tiles' menu: save and like, with the like count, then the card menu's share
     */
    private suspend fun tileMenuItems(post: ReaderPost, postItem: TagsFeedPostItem): List<ReaderPostCardAction> {
        val save = PrimaryAction(
            isEnabled = true,
            isSelected = postItem.isSaved,
            type = ReaderPostCardActionType.BOOKMARK,
            onClicked = { _, _, _ -> onSaveClick(postItem) },
        )
        val like = PrimaryAction(
            isEnabled = post.canLikePost() && postItem.isLikeButtonEnabled,
            isSelected = postItem.isPostLiked,
            count = post.numLikes,
            type = ReaderPostCardActionType.LIKE,
            // the card's own like, which updates every card showing the post as the visible button did
            onClicked = { _, _, _ -> onPostLikeClick(postItem) },
        )
        val share = readerPostMoreButtonUiStateBuilder.buildMoreMenuItems(
            post = post,
            includeBookmark = false,
            onButtonClicked = ::onMoreMenuButtonClicked,
        ).filter { it.type == ReaderPostCardActionType.SHARE }
        return listOf(save, like).filter { it.isEnabled } + share
    }

    /**
     * Saves or unsaves the post, showing it on every card at once, then as the saved posts have it once that's done,
     * which undoes it if the save failed
     */
    private fun onSaveClick(postItem: TagsFeedPostItem) {
        launch {
            val post = findPost(postItem.postId, postItem.blogId) ?: return@launch
            updateSavedState(postItem, !postItem.isSaved)
            readerPostCardActionsHandler.onAction(
                post,
                ReaderPostCardActionType.BOOKMARK,
                isBookmarkList = false,
                source = ReaderTracker.SOURCE_TAGS_FEED,
            )
            updateSavedState(postItem, savedPostsRepository.isSaved(post))
        }
    }

    private fun updateSavedState(postItem: TagsFeedPostItem, isSaved: Boolean) = updatePostItems { item ->
        if (item.isSamePost(postItem)) item.copy(isSaved = isSaved) else item
    }

    private fun closeMoreMenu() = updatePostItems { it.withMoreMenu(null) }

    private fun TagsFeedPostItem.withMoreMenu(moreMenu: TagsFeedMoreMenu?) =
        if (this.moreMenu == moreMenu) this else copy(moreMenu = moreMenu)

    private fun TagsFeedPostItem.isSamePost(other: TagsFeedPostItem) = postId == other.postId && blogId == other.blogId

    /*
     * applies [transform] to the cards as they are now, atomically, so it can't undo a change made since the tap
     */
    private fun updatePostItems(transform: (TagsFeedPostItem) -> TagsFeedPostItem) = updateTagFeedItems { tagFeedItem ->
        val postList = tagFeedItem.postList as? PostList.Loaded ?: return@updateTagFeedItems tagFeedItem
        tagFeedItem.copy(postList = postList.copy(items = postList.items.map(transform)))
    }

    private fun onMoreMenuButtonClicked(
        postId: Long,
        blogId: Long,
        type: ReaderPostCardActionType
    ) {
        launch {
            findPost(postId, blogId)?.let {
                readerPostCardActionsHandler.onAction(
                    it,
                    type,
                    isBookmarkList = false,
                    source = ReaderTracker.SOURCE_TAGS_FEED,
                )
            }
        }
    }

    private fun findPost(postId: Long, blogId: Long): ReaderPost? {
        return readerPostTableWrapper.getBlogPost(
            blogId = blogId,
            postId = postId,
            excludeTextColumn = true,
        )
    }

    sealed class ActionEvent {
        data class FilterTagPostsFeed(val readerTag: ReaderTag) : ActionEvent()

        data class OpenTagPostList(val readerTag: ReaderTag) : ActionEvent()

        data object RefreshTags : ActionEvent()

        data object ShowTagsList : ActionEvent()
    }

    sealed class UiState {
        data object Initial : UiState()

        data class Loaded(
            val data: List<TagFeedItem>,
            val isRefreshing: Boolean = false,
            val onRefresh: () -> Unit = {},
        ) : UiState()

        data object Loading : UiState()

        data class Empty(val onOpenTagsListClick: () -> Unit) : UiState()

        data class NoConnection(val onRetryClick: () -> Unit) : UiState()
    }

    data class TagFeedItem(
        val tagChip: TagChip,
        val postList: PostList,
        private val onItemEnteredView: (TagFeedItem) -> Unit = {},
    ) {
        fun onEnteredView() {
            onItemEnteredView(this)
        }
    }

    data class TagChip(
        val tag: ReaderTag,
        val onTagChipClick: (ReaderTag) -> Unit,
        val onMoreFromTagClick: (ReaderTag) -> Unit,
    )

    sealed class PostList {
        data object Initial : PostList()

        /** [needsRefresh] is set while the posts come from the cache and haven't been fetched yet */
        data class Loaded(val items: List<TagsFeedPostItem>, val needsRefresh: Boolean = false) : PostList()

        data object Loading : PostList()

        data class Error(
            val type: ErrorType,
            val onRetryClick: (ReaderTag) -> Unit
        ) : PostList()
    }

    sealed interface ErrorType {
        data object Default : ErrorType

        data object NoContent : ErrorType
    }

    companion object {
        private const val NO_CONNECTION_DELAY = 500L
    }
}
