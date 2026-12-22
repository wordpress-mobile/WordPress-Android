package org.wordpress.android.ui.reader.saved

import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.wordpress.android.analytics.AnalyticsTracker
import org.wordpress.android.datasets.ReaderBlogTableWrapper
import org.wordpress.android.datasets.wrappers.ReaderPostTableWrapper
import org.wordpress.android.models.ReaderPost
import org.wordpress.android.modules.IO_THREAD
import org.wordpress.android.ui.pages.SnackbarMessageHolder
import org.wordpress.android.ui.reader.discover.ReaderCardUiState.ReaderPostUiState
import org.wordpress.android.ui.reader.discover.ReaderNavigationEvents
import org.wordpress.android.ui.reader.discover.ReaderPostCardAction
import org.wordpress.android.ui.reader.discover.ReaderPostCardAction.SubmenuAction
import org.wordpress.android.ui.reader.discover.ReaderPostCardActionType
import org.wordpress.android.ui.reader.discover.ReaderPostCardActionsHandler
import org.wordpress.android.ui.reader.discover.ReaderPostMoreButtonUiStateBuilder
import org.wordpress.android.ui.reader.reblog.ReblogUseCase
import org.wordpress.android.ui.reader.repository.FetchPostResult
import org.wordpress.android.ui.reader.repository.ReaderPostRepository
import org.wordpress.android.ui.reader.saved.ReaderSavedPostsRepository.WriteResult
import org.wordpress.android.ui.reader.tracker.ReaderTracker
import org.wordpress.android.ui.reader.viewmodels.ReaderPostListEmptyState
import org.wordpress.android.util.AppLog
import org.wordpress.android.util.AppLog.T
import org.wordpress.android.util.NetworkUtilsWrapper
import org.wordpress.android.viewmodel.Event as LiveEvent
import rs.wordpress.cache.kotlin.ObservableCollection
import rs.wordpress.cache.kotlin.createObservableCollection
import uniffi.wp_api.ReaderPostSaveIdentity
import uniffi.wp_api.ReaderSavedKey
import uniffi.wp_mobile.ReaderSavedException
import uniffi.wp_mobile.ReaderSavedListItem
import uniffi.wp_mobile.ReaderSavedPostsCollection
import javax.inject.Inject
import javax.inject.Named

/**
 * The Saved tab when saves are synced: the account's saved list from the wordpress-rs cache, which
 * reloads whenever the cache changes, so saves made anywhere in the app show up without bookkeeping.
 */
@HiltViewModel
class ReaderSavedPostsViewModel @Inject constructor(
    private val repository: ReaderSavedPostsRepository,
    private val readerPostTableWrapper: ReaderPostTableWrapper,
    private val readerTracker: ReaderTracker,
    private val networkUtilsWrapper: NetworkUtilsWrapper,
    private val cardBuilder: ReaderSavedPostCardBuilder,
    private val actionsHandler: ReaderPostCardActionsHandler,
    private val moreMenuBuilder: ReaderPostMoreButtonUiStateBuilder,
    private val readerPostRepository: ReaderPostRepository,
    private val readerBlogTableWrapper: ReaderBlogTableWrapper,
    private val reblogUseCase: ReblogUseCase,
    private val savedStateHandle: SavedStateHandle,
    @Named(IO_THREAD) private val ioDispatcher: CoroutineDispatcher,
) : ViewModel() {
    /** A saved item and the card that shows it. */
    data class SavedPost(val item: ReaderSavedListItem, val card: ReaderPostUiState)

    data class UiState(
        val posts: List<SavedPost> = emptyList(),
        val isLoaded: Boolean = false,
        val isRefreshing: Boolean = false,
        val isLoadingMore: Boolean = false,
        val hasMore: Boolean = false,
        /** Why the last refresh didn't load, shown when there's nothing else to show. */
        val error: ReaderPostListEmptyState? = null,
    )

    sealed class Event {
        data class OpenItem(val item: ReaderSavedListItem) : Event()
        data class OpenComments(val blogId: Long, val postId: Long) : Event()
        data class Unsaved(val item: ReaderSavedListItem) : Event()
        data object RequestFailed : Event()
        data object NoNetwork : Event()

        /** Undoing an unsave went past the account's limit of saved posts. */
        data object TooManySaves : Event()
        data object LoadMoreFailed : Event()

        /** Where reblogging a post goes once a site is picked for it */
        data class Reblog(val target: ReaderNavigationEvents) : Event()
        data object ReblogFailed : Event()

        /** The saved list doesn't say whether a post is private, so this is only known once Reblog is tapped */
        data object ReblogPrivatePost : Event()

        /** Shows the item at [index], such as a post an undo restored, which comes back as the newest. */
        data class ScrollTo(val index: Int) : Event()
    }

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private val _events = Channel<Event>(Channel.BUFFERED)
    val events: Flow<Event> = _events.receiveAsFlow()

    /** What the post's actions, shared with the Reader's other post lists, open */
    val navigationEvents: LiveData<LiveEvent<ReaderNavigationEvents>> = actionsHandler.navigationEvents
    val snackbarEvents: LiveData<LiveEvent<SnackbarMessageHolder>> = actionsHandler.snackbarEvents

    private val reloadRequests = Channel<Unit>(Channel.CONFLATED)

    private var isStarted = false

    // a post an undo restores, scrolled to once the list has it: saving it again makes it the newest save, so it
    // comes back at the top rather than where it was
    private var revealKey: ReaderSavedKey? = null

    // a card only changes when its item does, so cards are kept across reloads
    private var cards = emptyMap<ReaderSavedListItem, ReaderPostUiState>()

    // posts liked or unliked here, and the saved list's copy each was liked against: their cards show the local
    // copy's likes until the saved list has a newer copy, as this one doesn't have them
    private val likedItems = mutableMapOf<ReaderSavedKey, ReaderSavedListItem>()

    // how many saves the list had when a page of only blocked sites' posts last asked for more
    private var hiddenPageItemCount = 0

    // the next reload rebuilds liked posts' cards, rather than a reload already under way putting them back
    private var areLikedCardsStale = false

    // where the post being reblogged is stored while the site picker is open, kept in case the process dies
    // meanwhile
    private var pendingReblogIds: ReaderSavedPostIds?
        get() = savedStateHandle.get<LongArray>(KEY_PENDING_REBLOG)?.let { (blogId, postId, isFeed) ->
            ReaderSavedPostIds(blogId, postId, isFeed != 0L)
        }
        set(ids) {
            savedStateHandle[KEY_PENDING_REBLOG] = ids?.run { longArrayOf(blogId, postId, if (isFeed) 1 else 0) }
        }

    // the Reblog tap getting its post, which a later one cancels so a slow fetch can't replace the post the picker
    // is open for
    private var reblogJob: Job? = null

    // the post whose more menu is open, and the menu's items
    private var moreMenu: Pair<ReaderSavedKey, List<ReaderPostCardAction>>? = null

    // builds the more menu, which may need its post fetched first, cancelled if the menu is dismissed meanwhile
    private var moreMenuJob: Job? = null
    private var photonWidth = 0
    private var photonHeight = 0
    private val cardCallbacks = ReaderSavedPostCardBuilder.Callbacks(
        onClicked = ::onItemClicked,
        onUnsaveClicked = ::onUnsaveClicked,
        onActionClicked = ::onActionClicked,
        onSiteClicked = ::onSiteClicked,
        onMoreClicked = ::onMoreClicked,
        onMoreDismissed = ::closeMoreMenu,
    )

    // a like or other action changed the local copy of a post
    private val refreshPostsObserver = Observer<LiveEvent<Unit>> { event ->
        event.getContentIfNotHandled()?.let {
            areLikedCardsStale = true
            requestReload()
        }
    }

    private var collection: ReaderSavedPostsCollection? = null
    private var observable: ObservableCollection<ReaderSavedListItem>? = null

    init {
        actionsHandler.initScope(viewModelScope)
        actionsHandler.refreshPosts.observeForever(refreshPostsObserver)
    }

    /** [photonWidth] and [photonHeight] size the cards' images, as in the Reader's other post lists. */
    fun start(photonWidth: Int, photonHeight: Int) {
        // the window width, and so the image size, changes on rotation
        val isPhotonSizeChanged = photonWidth != this.photonWidth || photonHeight != this.photonHeight
        this.photonWidth = photonWidth
        this.photonHeight = photonHeight
        // set before the collection, which is created off the main thread, so a view recreated meanwhile
        // doesn't start a second one
        if (isStarted) {
            if (isPhotonSizeChanged) {
                cards = emptyMap()
                requestReload()
            }
            return
        }
        isStarted = true
        viewModelScope.launch {
            val collection = repository.savedPosts()?.also { collection = it } ?: run {
                // shows the failure rather than a blank list, and a refresh tries again
                isStarted = false
                _uiState.update {
                    it.copy(isLoaded = true, error = ReaderPostListEmptyState.RequestFailed(isSearch = false))
                }
                return@launch
            }
            observable = createObservableCollection(
                loadData = { collection.loadItems() },
                isRelevantUpdate = { collection.isRelevantUpdate(it) }
            ).also { observable ->
                // The cache reports changes from inside the write that made them, while it still holds the
                // database. Reloading in place (on Main.immediate, from a write polled on main) would wait for
                // that lock on the thread holding it, so only queue the reload here.
                observable.addObserver { requestReload() }
            }
            // one reload at a time, and at most one more queued behind it, since a burst of writes would
            // otherwise read the list once per write and could land out of order
            launch { reloadRequests.receiveAsFlow().collect { reload() } }
            // what the cache has first, then catch up with the server
            requestReload()
            refresh()
        }
    }

    fun refresh() {
        val collection = collection
        when {
            // the saved list couldn't be opened, so try again
            collection == null -> start(photonWidth, photonHeight)
            // a refresh would replace the page being loaded
            _uiState.value.isRefreshing || _uiState.value.isLoadingMore -> Unit
            !networkUtilsWrapper.isNetworkAvailable() -> {
                _uiState.update { it.copy(error = ReaderPostListEmptyState.NoConnection) }
                // the error only shows in place of an empty list, so say so when there are posts
                if (_uiState.value.posts.isNotEmpty()) _events.trySend(Event.NoNetwork)
            }
            else -> refresh(collection)
        }
    }

    private fun refresh(collection: ReaderSavedPostsCollection) {
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshing = true, error = null) }
            val succeeded = runRequest { collection.refresh() }
            val error = if (succeeded) null else ReaderPostListEmptyState.RequestFailed(isSearch = false)
            _uiState.update { it.copy(isRefreshing = false, error = error) }
            // a refresh replaces the list, so its hidden pages can be asked for again
            hiddenPageItemCount = 0
            if (!succeeded && _uiState.value.posts.isNotEmpty()) _events.send(Event.RequestFailed)
            requestReload()
        }
    }

    /** Picks up a site blocked elsewhere, such as from a saved post's detail, which the saved list doesn't hear of. */
    fun onResume() {
        requestReload()
    }

    fun loadMore() {
        val collection = collection ?: return
        val state = _uiState.value
        if (!state.hasMore || state.isLoadingMore || state.isRefreshing) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingMore = true) }
            val succeeded = runRequest { collection.loadNextPage() }
            _uiState.update { it.copy(isLoadingMore = false) }
            requestReload()
            // the list only asks for more when it's scrolled to the end again, so offer a retry
            if (!succeeded) _events.send(Event.LoadMoreFailed)
        }
    }

    private fun onItemClicked(item: ReaderSavedListItem) {
        closeMoreMenu()
        track(AnalyticsTracker.Stat.READER_SAVED_POST_OPENED_FROM_SAVED_POST_LIST, item)
        _events.trySend(Event.OpenItem(item))
    }

    /** Comments open as they always have here, and the other actions go through the Reader's shared handler. */
    private fun onActionClicked(item: ReaderSavedListItem, type: ReaderPostCardActionType) {
        closeMoreMenu()
        if (type == ReaderPostCardActionType.COMMENTS) {
            val identity = item.post?.identity ?: return
            _events.trySend(Event.OpenComments(identity.localBlogId, identity.localPostId))
            return
        }
        val job = viewModelScope.launch {
            storedPost(item)?.let { onAction(item, it, type) }
        }
        if (type == ReaderPostCardActionType.REBLOG) {
            reblogJob?.cancel()
            reblogJob = job
        }
    }

    private suspend fun onAction(item: ReaderSavedListItem, post: ReaderPost, type: ReaderPostCardActionType) {
        if (type == ReaderPostCardActionType.LIKE && likedItems.put(item.key, item) != item) {
            matchCardLikes(item, post)
        }
        if (type == ReaderPostCardActionType.REBLOG) {
            if (post.isPrivate) {
                _events.send(Event.ReblogPrivatePost)
                return
            }
            pendingReblogIds = item.postIds()
        }
        actionsHandler.onAction(post, type, isBookmarkList = true, source = ReaderTracker.SOURCE_SAVED)
    }

    fun onReblogSiteSelected(siteLocalId: Int) {
        viewModelScope.launch {
            // read again from where it's stored, which a fetched post is too
            val post = pendingReblogIds?.let { withContext(ioDispatcher) { readStoredPost(it) } }
            pendingReblogIds = null
            val target = post?.let {
                reblogUseCase.convertReblogStateToNavigationEvent(reblogUseCase.onReblogSiteSelected(siteLocalId, it))
            }
            _events.trySend(if (target != null) Event.Reblog(target) else Event.ReblogFailed)
        }
    }

    private fun onMoreClicked(item: ReaderSavedListItem) {
        readerTracker.track(AnalyticsTracker.Stat.POST_CARD_MORE_TAPPED)
        moreMenuJob?.cancel()
        moreMenuJob = viewModelScope.launch {
            // a post that isn't stored locally is fetched first, so the menu opens loading, and can be dismissed
            val post = storedPost(item, onFetching = { setMoreMenu(item.key to emptyList()) }) ?: run {
                setMoreMenu(null)
                return@launch
            }
            // the card's own save button removes the post, so the menu doesn't offer it
            val items = moreMenuBuilder.buildMoreMenuItems(post, includeBookmark = false) { _, _, type ->
                closeMoreMenu()
                viewModelScope.launch { onAction(item, post, type) }
            }
            setMoreMenu(item.key to items.withoutUnsupportedBlocks(post))
        }
    }

    /**
     * Without Block user, as the saved list doesn't say who wrote a post, so it couldn't hide the author's other
     * saved posts, and without Block site for an external feed's post, which has no site to block.
     */
    private fun List<ReaderPostCardAction>.withoutUnsupportedBlocks(post: ReaderPost) = map { action ->
        if (action is SubmenuAction) {
            action.copy(
                items = action.items.filterNot {
                    it.type == ReaderPostCardActionType.BLOCK_USER ||
                        (it.type == ReaderPostCardActionType.BLOCK_SITE && post.blogId == 0L)
                }
            )
        } else {
            action
        }
    }

    private fun closeMoreMenu() {
        moreMenuJob?.cancel()
        if (moreMenu != null) setMoreMenu(null)
    }

    private fun setMoreMenu(menu: Pair<ReaderSavedKey, List<ReaderPostCardAction>>?) {
        moreMenu = menu
        _uiState.update { it.copy(posts = withMoreMenu(it.posts)) }
    }

    /** The cards with the open more menu's items, which is how a card shows its menu as open */
    private fun withMoreMenu(posts: List<SavedPost>): List<SavedPost> = posts.map { post ->
        val items = moreMenu?.takeIf { it.first == post.item.key }?.second
        if (post.card.moreMenuItems == items) post else post.copy(card = post.card.copy(moreMenuItems = items))
    }

    /**
     * Gives the local copy the card's likes, which differ for a post liked elsewhere or since it was stored, so
     * Like does what the card shows and counts on from the card's number.
     */
    private suspend fun matchCardLikes(item: ReaderSavedListItem, post: ReaderPost) {
        val isLiked = item.post?.iLike ?: return
        val numLikes = item.post?.likeCount?.toInt() ?: post.numLikes
        if (post.isLikedByCurrentUser == isLiked && post.numLikes == numLikes) return
        post.isLikedByCurrentUser = isLiked
        post.numLikes = numLikes
        withContext(ioDispatcher) {
            readerPostTableWrapper.setLikesForPost(post, post.numLikes, post.isLikedByCurrentUser)
        }
    }

    /**
     * The post as the Reader's shared actions need it: stored locally, as many saved posts aren't, such as those
     * saved on another device, so it's fetched when it isn't
     */
    private suspend fun storedPost(item: ReaderSavedListItem, onFetching: () -> Unit = {}): ReaderPost? {
        val ids = item.postIds() ?: return null
        val stored = withContext(ioDispatcher) { readStoredPost(ids) }
        return when {
            stored != null -> stored
            !networkUtilsWrapper.isNetworkAvailable() -> {
                _events.send(Event.NoNetwork)
                null
            }
            else -> {
                onFetching()
                when (val result = readerPostRepository.fetchPost(ids.blogId, ids.postId, ids.isFeed)) {
                    is FetchPostResult.Success -> result.post
                    is FetchPostResult.Failure -> {
                        _events.send(Event.RequestFailed)
                        null
                    }
                }
            }
        }
    }

    private fun readStoredPost(ids: ReaderSavedPostIds): ReaderPost? = if (ids.isFeed) {
        readerPostTableWrapper.getFeedPost(ids.blogId, ids.postId, excludeTextColumn = true)
    } else {
        readerPostTableWrapper.getBlogPost(ids.blogId, ids.postId, excludeTextColumn = true)
    }

    private fun onSiteClicked(item: ReaderSavedListItem) {
        val identity = item.post?.identity ?: return
        val feedId = identity.feedId?.toLong() ?: 0L
        val isFollowed = item.post?.isFollowing == true
        viewModelScope.launch { actionsHandler.handleHeaderClicked(identity.localBlogId, feedId, isFollowed) }
    }

    fun onUnsaveClicked(item: ReaderSavedListItem) {
        // offline, the unsave waits on this device and goes with the next sync
        viewModelScope.launch {
            val identity = item.post?.identity
            val result = if (identity != null) {
                setSaved(identity, saved = false)
            } else {
                repository.unsaveKey(item.key)
            }
            if (result == WriteResult.SUCCEEDED) {
                // a failed refresh's message no longer describes the list, such as one this leaves empty
                _uiState.update { state ->
                    state.copy(error = state.error.takeUnless { it is ReaderPostListEmptyState.RequestFailed })
                }
                track(AnalyticsTracker.Stat.READER_POST_UNSAVED_FROM_SAVED_POST_LIST, item)
                _events.send(Event.Unsaved(item))
            } else {
                _events.send(Event.RequestFailed)
            }
        }
    }

    /** Undoes an unsave. Only offered for items with a post, since a key alone can't be saved again. */
    fun onUndoUnsave(item: ReaderSavedListItem) {
        val identity = item.post?.identity ?: return
        // before the save, as the list shows it again as soon as it starts
        revealKey = item.key
        viewModelScope.launch {
            val result = setSaved(identity, saved = true)
            if (result != WriteResult.SUCCEEDED) revealKey = null
            when (result) {
                WriteResult.SUCCEEDED -> track(AnalyticsTracker.Stat.READER_POST_SAVED_FROM_SAVED_POST_LIST, item)
                WriteResult.FAILED -> _events.send(Event.RequestFailed)
                WriteResult.TOO_MANY_SAVES -> _events.send(Event.TooManySaves)
            }
        }
    }

    /** Tracks as the device's Saved list does, so the two lists' numbers compare. */
    private fun track(stat: AnalyticsTracker.Stat, item: ReaderSavedListItem) {
        val identity = item.post?.identity
        readerTracker.trackBlog(
            stat,
            identity?.localBlogId ?: 0L,
            identity?.feedId?.toLong() ?: 0L,
            item.post?.isFollowing,
            ReaderTracker.SOURCE_SAVED
        )
    }

    /** Saves or unsaves on the account, and keeps the post's local copy, if there is one, in step. */
    private suspend fun setSaved(identity: ReaderPostSaveIdentity, saved: Boolean): WriteResult {
        val result = repository.setSaved(identity, saved)
        if (result == WriteResult.SUCCEEDED) {
            // not waited on, so the snackbar with its Undo shows as soon as the account has the change
            viewModelScope.launch(ioDispatcher) {
                readerPostTableWrapper.setBookmarkFlag(identity.localBlogId, identity.localPostId, saved)
            }
        }
        return result
    }

    private fun requestReload() {
        reloadRequests.trySend(Unit)
    }

    private suspend fun reload() {
        val collection = collection ?: return
        val isRebuildingLikedCards = areLikedCardsStale
        areLikedCardsStale = false
        try {
            val likedItems = likedItems.toMap()
            val cards = if (isRebuildingLikedCards) cards.filterKeys { it.key !in likedItems } else cards
            val (loaded, info) = withContext(ioDispatcher) {
                // as the Reader's other lists, which drop a blocked site's posts
                val blockedBlogIds = readerBlogTableWrapper.getBlockedBlogIds()
                val items = collection.loadItems()
                val posts = items.filterNot { it.siteId() in blockedBlogIds }.map { item ->
                    SavedPost(item, cards[item] ?: buildCard(item, likedItems))
                }
                (items.size to posts) to collection.listInfo()
            }
            val (itemCount, posts) = loaded
            this.cards = posts.associate { it.item to it.card }
            // an open menu stays open, unless its post is gone
            if (posts.none { it.item.key == moreMenu?.first }) moreMenu = null
            _uiState.update {
                it.copy(posts = withMoreMenu(posts), isLoaded = true, hasMore = info.hasMore == true)
            }
            if (posts.isEmpty() && info.hasMore == true) loadMoreHidden(itemCount)
            revealKey?.let { key ->
                val index = posts.indexOfFirst { it.item.key == key }
                if (index >= 0) {
                    revealKey = null
                    _events.send(Event.ScrollTo(index))
                }
            }
            // back online, such as after the sync a reconnect starts, so the offline message no longer holds
            val isBackOnline = _uiState.value.error == ReaderPostListEmptyState.NoConnection &&
                networkUtilsWrapper.isNetworkAvailable()
            if (isBackOnline) refresh()
        } catch (e: ReaderSavedException) {
            AppLog.e(T.READER, "Loading saved posts failed", e)
            // the next reload rebuilds them instead
            if (isRebuildingLikedCards) areLikedCardsStale = true
            _uiState.update { it.copy(isLoaded = true) }
        }
    }

    /**
     * With only blocked sites' posts there's nothing to scroll, so the list wouldn't ask for more. Once per count of
     * saves, so a failed page doesn't keep retrying.
     */
    private fun loadMoreHidden(itemCount: Int) {
        if (itemCount <= hiddenPageItemCount) return
        hiddenPageItemCount = itemCount
        loadMore()
    }

    /** The site a saved post is from, also for a Jetpack site's post saved as external; null for an external feed's */
    private fun ReaderSavedListItem.siteId(): Long? =
        (post?.identity?.siteId ?: (key as? ReaderSavedKey.Post)?.blogId)?.toLong()?.takeIf { it != 0L }

    /** [likedItems] is a snapshot taken on the main thread, as cards are built off it. */
    private fun buildCard(
        item: ReaderSavedListItem,
        likedItems: Map<ReaderSavedKey, ReaderSavedListItem>,
    ): ReaderPostUiState {
        val likedPost = item.takeIf { likedItems[it.key] == it }?.postIds()?.let { readStoredPost(it) }
        return cardBuilder.build(item, photonWidth, photonHeight, cardCallbacks, likedPost)
    }

    /**
     * Runs a request against the server, and returns whether it worked. Off the main thread, since the
     * cache writes what comes back as part of the call.
     */
    private suspend fun runRequest(request: suspend () -> Unit): Boolean = try {
        withContext(ioDispatcher) { request() }
        true
    } catch (e: ReaderSavedException) {
        AppLog.e(T.READER, "Fetching saved posts failed", e)
        false
    }

    override fun onCleared() {
        actionsHandler.refreshPosts.removeObserver(refreshPostsObserver)
        actionsHandler.onCleared()
        observable?.close()
        collection?.close()
    }

    companion object {
        private const val KEY_PENDING_REBLOG = "pending_reblog"
    }
}
