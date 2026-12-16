package org.wordpress.android.ui.postsrs

import androidx.annotation.MainThread
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.wordpress.android.R
import org.wordpress.android.analytics.AnalyticsTracker.Stat
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.fluxc.model.post.PostStatus as FluxCPostStatus
import org.wordpress.android.fluxc.store.AccountStore
import org.wordpress.android.fluxc.store.PostStore
import org.wordpress.android.ui.blaze.BlazeFeatureUtils
import org.wordpress.android.ui.mysite.SelectedSiteRepository
import org.wordpress.android.ui.newstats.datasource.StatsDataSource
import org.wordpress.android.ui.posts.AuthorFilterSelection
import org.wordpress.android.ui.rs.RsAuthorNames
import org.wordpress.android.ui.rs.RsCollectionScope
import org.wordpress.android.ui.rs.RsCommentCountFetcher
import org.wordpress.android.ui.rs.RsErrorUtils
import org.wordpress.android.ui.rs.RsFeaturedImages
import org.wordpress.android.ui.rs.RsFluxCBridge
import org.wordpress.android.ui.rs.RsLocalDraftDeletion
import org.wordpress.android.ui.rs.RsLocalDraftUiModel
import org.wordpress.android.ui.rs.RsLocalDrafts
import org.wordpress.android.ui.rs.RsPostChangeListener
import org.wordpress.android.ui.rs.RsReveal
import org.wordpress.android.ui.rs.RsSnackbarMessage
import org.wordpress.android.ui.rs.RsTabLoading
import org.wordpress.android.ui.rs.RsTabRefreshJobs
import org.wordpress.android.ui.rs.RsTabUiState
import org.wordpress.android.ui.rs.RsTagNamePrefetch
import org.wordpress.android.ui.rs.RsUploadedPost
import org.wordpress.android.ui.rs.RsViewCounts
import org.wordpress.android.ui.rs.RsVisibleRows
import org.wordpress.android.ui.rs.checkNetwork
import org.wordpress.android.ui.rs.contentlist.ContentListDefaults.MIN_SEARCH_QUERY_LENGTH
import org.wordpress.android.ui.rs.contentlist.ContentListDefaults.SEARCH_DEBOUNCE_MS
import org.wordpress.android.ui.rs.contentlist.ContentListDensity
import org.wordpress.android.ui.rs.contentlist.cachedPostOrNull
import org.wordpress.android.ui.rs.contentlist.toContentItemUiModel
import org.wordpress.android.ui.rs.data.FeaturedImageUrls
import org.wordpress.android.ui.rs.data.RsSiteRestClient
import org.wordpress.android.ui.rs.data.WpServiceProvider
import org.wordpress.android.ui.rs.sendWithRetry
import org.wordpress.android.ui.rs.toRsPostStatus
import org.wordpress.android.ui.prefs.AppPrefsWrapper
import org.wordpress.android.util.AppLog
import org.wordpress.android.util.NetworkUtilsWrapper
import org.wordpress.android.util.SiteUtils
import org.wordpress.android.util.analytics.AnalyticsTrackerWrapper
import org.wordpress.android.viewmodel.ResourceProvider
import rs.wordpress.cache.kotlin.ObservableMetadataCollection
import rs.wordpress.cache.kotlin.getObservablePostMetadataCollectionWithEditContext
import rs.wordpress.cache.kotlin.hasMorePages
import uniffi.wp_api.PostEndpointType
import uniffi.wp_api.PostStatus
import uniffi.wp_api.PostUpdateParams
import uniffi.wp_api.WpApiParamPostsOrderBy
import uniffi.wp_mobile.FetchException
import uniffi.wp_mobile.PostListFilter
import uniffi.wp_mobile_cache.ListState
import javax.inject.Inject

@HiltViewModel
@Suppress("LargeClass")
class PostRsListViewModel @Inject constructor(
    selectedSiteRepository: SelectedSiteRepository,
    private val serviceProvider: WpServiceProvider,
    private val restClient: RsSiteRestClient,
    private val resourceProvider: ResourceProvider,
    private val postStore: PostStore,
    private val fluxCBridge: RsFluxCBridge,
    private val blazeFeatureUtils: BlazeFeatureUtils,
    private val networkUtilsWrapper: NetworkUtilsWrapper,
    private val accountStore: AccountStore,
    private val appPrefsWrapper: AppPrefsWrapper,
    private val analyticsTracker: AnalyticsTrackerWrapper,
    private val changeListener: RsPostChangeListener,
    private val statsDataSource: StatsDataSource,
    private val commentCountFetcher: RsCommentCountFetcher,
    private val localDraftsSource: RsLocalDrafts,
) : ViewModel() {
    private val _tabStates = MutableStateFlow<Map<PostRsListTab, RsTabUiState<PostRsUiModel>>>(emptyMap())
    val tabStates: StateFlow<Map<PostRsListTab, RsTabUiState<PostRsUiModel>>> = _tabStates.asStateFlow()

    private val _isOpeningPost = MutableStateFlow(false)
    val isOpeningPost: StateFlow<Boolean> = _isOpeningPost.asStateFlow()
    private var openingJob: Job? = null

    private val _isSearchActive = MutableStateFlow(false)
    val isSearchActive: StateFlow<Boolean> = _isSearchActive.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()
    private var activeSearchTab = PostRsListTab.PUBLISHED

    private val collections = mutableMapOf<PostRsListTab, ObservableMetadataCollection>()
    private val collectionScope = RsCollectionScope(viewModelScope)
    private val initializingTabs = mutableSetOf<PostRsListTab>()
    private val userRefreshingTabs = mutableSetOf<PostRsListTab>()
    private val refreshJobs = RsTabRefreshJobs<PostRsListTab>()

    private var isScreenVisible = false
    private var hasDeferredChange = false

    /**
     * Posts that exist only on this device: never uploaded, or their upload failed. The server's
     * collections can't contain them, so they're read from FluxC and offered from a banner.
     */
    private val _localDrafts = MutableStateFlow<List<RsLocalDraftUiModel>>(emptyList())
    val localDrafts: StateFlow<List<RsLocalDraftUiModel>> = _localDrafts.asStateFlow()
    private var localDraftsJob: Job? = null

    // A local draft opens without a fetch, so nothing else stops a second tap, on it or on a server
    // post, from stacking another editor before this screen stops. Cleared when it comes back.
    private var isOpeningLocalDraft = false
    private var pendingReveal: RsReveal<PostRsListTab>? = null

    /** Tabs whose collection has completed at least one fetch, so an empty list means empty. */
    private val fetchedTabs = mutableSetOf<PostRsListTab>()
    private val visiblePostIds = RsVisibleRows<PostRsListTab>()
    private val viewCounts = RsViewCounts(
        scope = collectionScope,
        statsDataSource = statsDataSource,
        visibleRows = visiblePostIds,
        logTag = AppLog.T.POSTS,
        onCountsChanged = ::applyMetrics,
    )
    private val featuredImages = RsFeaturedImages(
        scope = viewModelScope,
        restClient = restClient,
        onImagesResolved = ::applyFeaturedImages,
    )
    private val authorNames = RsAuthorNames(
        scope = viewModelScope,
        restClient = restClient,
        postType = POST_TYPE,
        onNamesResolved = ::applyAuthorNames,
        // A "Me" list is all the user's own, so naming the author on every row adds nothing.
        isEnabled = { _authorFilter.value != AuthorFilterSelection.ME },
    )
    private val tagNamePrefetch = RsTagNamePrefetch(
        scope = viewModelScope,
        restClient = restClient,
        networkUtilsWrapper = networkUtilsWrapper,
    )

    /**
     * Comment counts by remote post id; null means "fetched, nothing to show". Kept apart from
     * [viewCounts] because these come from the site's own REST API and work on every site.
     */
    private val commentCountCache = mutableMapOf<Long, Long?>()
    private val inFlightCommentCounts = mutableSetOf<Long>()

    private var lastTrackedTab: PostRsListTab? = null

    private val _events = Channel<PostRsListEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    private val _snackbarMessages = Channel<RsSnackbarMessage>(Channel.BUFFERED)
    val snackbarMessages = _snackbarMessages.receiveAsFlow()

    private val _revealRequests = Channel<RsReveal<PostRsListTab>>(Channel.BUFFERED)
    val revealRequests = _revealRequests.receiveAsFlow()

    private val _pendingConfirmation = MutableStateFlow<PostRsConfirmation?>(null)
    val pendingConfirmation: StateFlow<PostRsConfirmation?> = _pendingConfirmation.asStateFlow()

    private val _site: SiteModel? = selectedSiteRepository.getSelectedSite()
    private val site: SiteModel
        get() = requireNotNull(_site) { "No selected site — Activity should have finished" }
    private val postService by lazy { serviceProvider.getService(site).posts() }

    val avatarUrl: String? = accountStore.account?.avatarUrl

    val isAuthorFilterSupported: Boolean by lazy {
        _site != null &&
            _site.isUsingWpComRestApi &&
            _site.hasCapabilityEditOthersPosts &&
            _site.isSingleUserSite == false
    }

    /**
     * View counts come from the WP.com stats endpoint, so they need a WP.com site ID and the
     * capability to read stats. Self-hosted sites reached over application passwords have neither
     * and show no view counts - their comment counts still work, since those come from the site's
     * own REST API.
     */
    private val canFetchViewCounts: Boolean by lazy {
        _site != null &&
            _site.siteId > 0 &&
            SiteUtils.isAccessedViaWPComRest(_site) &&
            _site.hasCapabilityViewStats
    }

    private val _density = MutableStateFlow(
        ContentListDensity.of(appPrefsWrapper.isContentListCondensed)
    )
    val density: StateFlow<ContentListDensity> = _density.asStateFlow()

    private val _authorFilter = MutableStateFlow(
        if (isAuthorFilterSupported) {
            appPrefsWrapper.postListAuthorSelection
        } else {
            AuthorFilterSelection.EVERYONE
        }
    )
    val authorFilter: StateFlow<AuthorFilterSelection> = _authorFilter.asStateFlow()

    init {
        if (_site == null) {
            _events.trySend(PostRsListEvent.ShowToast(R.string.blog_not_found))
            _events.trySend(PostRsListEvent.Finish)
        } else {
            @OptIn(FlowPreview::class)
            viewModelScope.launch {
                _searchQuery
                    .debounce(SEARCH_DEBOUNCE_MS)
                    .filter { it.length >= MIN_SEARCH_QUERY_LENGTH }
                    .collect {
                        clearCollections()
                        _tabStates.value = PostRsListTab.entries.associateWith {
                            RsTabUiState(isLoading = true)
                        }
                        initTab(activeSearchTab)
                    }
            }
            // Subscribe before starting the listener - its flow has no replay, so a change
            // reported in between would be dropped.
            viewModelScope.launch {
                changeListener.changes.collect { onRemoteChangeDetected() }
            }
            viewModelScope.launch {
                changeListener.uploads.collect { onPostUploaded(it) }
            }
            viewModelScope.launch {
                changeListener.localDraftChanges.collect { reloadLocalDrafts() }
            }
            changeListener.start(site, isPages = false)
        }
    }

    /** Called when the screen becomes visible, and again whenever it returns from the background. */
    @MainThread
    fun onScreenVisible() {
        isScreenVisible = true
        isOpeningLocalDraft = false
        if (hasDeferredChange) onRemoteChangeDetected()
        // The editor may have saved a new draft, and upload state lives partly in UploadService,
        // which reports some changes without an event.
        reloadLocalDrafts()
        emitPendingReveal()
    }

    @MainThread
    fun onScreenHidden() {
        isScreenVisible = false
    }

    /**
     * Refreshes the list after FluxC reported a change the rs collections can't see - a post saved
     * in the editor, for instance - or remembers to.
     *
     * Most of these arrive while the editor covers the list, and refreshing a screen nobody is
     * looking at spends a request per open tab on a result that may be superseded before it is
     * seen. A refresh while offline could only fail, and [refreshAllTabs] would then mark every
     * tab with an error the user never asked for. Either way the change is remembered, however
     * many arrive, and the list catches up with a single refresh in [onScreenVisible].
     */
    private fun onRemoteChangeDetected() {
        hasDeferredChange = true
        if (!isScreenVisible || !networkUtilsWrapper.isNetworkAvailable()) return
        hasDeferredChange = false
        refreshAllTabs()
    }

    /**
     * Remembers to point the user at a post the editor just saved: it lands on whichever tab its
     * status belongs to, not necessarily the one being looked at. Held until [onScreenVisible],
     * because the upload usually finishes while the editor still covers the list.
     */
    private fun onPostUploaded(upload: RsUploadedPost) {
        val status = upload.status.toRsPostStatus() ?: return
        pendingReveal = RsReveal(tabForStatus(status), upload.remotePostId)
        emitPendingReveal()
    }

    private fun emitPendingReveal() {
        if (!isScreenVisible) return
        val reveal = pendingReveal ?: return
        pendingReveal = null
        _revealRequests.trySend(reveal)
    }

    /**
     * Bridges the post into FluxC's database and emits an
     * [PostRsListEvent.EditPost] to open the editor.
     * If the post is trashed, shows a confirmation dialog first.
     */
    @MainThread
    fun openPost(remotePostId: Long, tab: PostRsListTab) {
        if (_isOpeningPost.value || isOpeningLocalDraft) return
        // Search lists every status inside whichever tab it was opened from, so the post's own
        // status decides; the tab only stands in when the post isn't loaded.
        val post = _tabStates.value[tab]?.items?.firstOrNull { it.remoteId == remotePostId }
        val isTrashed = post?.isTrashed ?: (tab == PostRsListTab.TRASHED)
        if (isTrashed) {
            analyticsTracker.track(
                Stat.POST_LIST_ITEM_SELECTED,
                site,
                mapOf(
                    TRACKS_ACTION to "move_to_draft",
                    TRACKS_POST_ID to remotePostId
                )
            )
            _pendingConfirmation.value =
                PostRsConfirmation.MoveToDraft(remotePostId)
            return
        }
        analyticsTracker.track(
            Stat.POST_LIST_ITEM_SELECTED,
            site,
            mapOf(
                TRACKS_ACTION to "edit",
                TRACKS_POST_ID to remotePostId
            )
        )
        bridgeAndOpen(remotePostId)
    }

    /**
     * Refreshes all currently initialized tabs. Called when
     * returning from the settings screen after saving changes.
     */
    @MainThread
    fun refreshAllTabs() {
        restClient.clearCaches()
        tagNamePrefetch.clear()
        val tabs = collections.keys.toList()
        if (!networkUtilsWrapper.isNetworkAvailable()) {
            // Every tab would report the same connection failure, so record the failure on each
            // and send one message for the whole fan-out. It has to be sent here rather than by
            // a nominated tab: a tab only offers a snackbar when it has content to keep, so
            // picking one that turned out to be empty would swallow the message entirely.
            val anyTabKeepsItsPosts = tabs.any { getTabUiState(it).items.isNotEmpty() }
            tabs.forEach { onRefreshFailed(it, e = null, showSnackbar = false) }
            if (anyTabKeepsItsPosts) {
                _snackbarMessages.sendWithRetry(friendlyErrorMessage(null), resourceProvider = resourceProvider) {
                    refreshAllTabs()
                }
            }
            return
        }
        tabs.forEach { tab ->
            refreshTab(tab)
        }
    }

    /** Tracks a tab change event when the user swipes or taps a tab. */
    @MainThread
    fun onTabChanged(tab: PostRsListTab) {
        if (tab == lastTrackedTab) return
        lastTrackedTab = tab
        analyticsTracker.track(
            Stat.POST_LIST_TAB_CHANGED,
            site,
            mapOf(TRACKS_SELECTED_TAB to tab.name.lowercase())
        )
    }

    /** Emits a [PostRsListEvent.CreatePost] for the selected site. */
    @MainThread
    fun createNewPost() {
        analyticsTracker.track(
            Stat.POST_LIST_CREATE_POST_TAPPED,
            site,
            mapOf(TRACKS_ACTION to TRACKS_CREATE_NEW_POST)
        )
        _events.trySend(PostRsListEvent.CreatePost(site))
    }

    /**
     * Clears all cached collections and tab states so the list
     * appears empty while the user types a search query.
     */
    @MainThread
    fun onSearchOpen() {
        analyticsTracker.track(Stat.POST_LIST_SEARCH_ACCESSED, site)
        _isSearchActive.value = true
        clearCollections()
    }

    /**
     * Updates the search query. Non-blank queries are debounced before triggering an API call.
     * Blank queries immediately clear results so the idle state appears without delay.
     */
    @MainThread
    fun onSearchQueryChanged(query: String, activeTab: PostRsListTab) {
        activeSearchTab = activeTab
        _searchQuery.value = query
        if (query.isBlank()) clearCollections()
    }

    /**
     * Closes search mode: clears the query, tears down all collections, and immediately
     * re-initializes [activeTab] so the normal tab content appears without debounce delay.
     */
    @MainThread
    fun onSearchClose(activeTab: PostRsListTab) {
        _isSearchActive.value = false
        _searchQuery.value = ""
        clearCollections()
        initTab(activeTab)
    }

    /**
     * Changes the author filter, persists the preference, then tears down
     * and rebuilds all collections so the new filter takes effect.
     */
    @MainThread
    fun onAuthorFilterChanged(selection: AuthorFilterSelection, activeTab: PostRsListTab) {
        if (selection == _authorFilter.value) return
        analyticsTracker.track(
            Stat.POST_LIST_AUTHOR_FILTER_CHANGED,
            site,
            mapOf(TRACKS_SELECTED_AUTHOR_FILTER to selection.toString())
        )
        appPrefsWrapper.postListAuthorSelection = selection
        _authorFilter.value = selection
        clearCollections()
        initTab(activeTab)
    }

    /** Routes a menu action tap to the appropriate event or dialog. */
    @MainThread
    @Suppress("LongMethod", "ReturnCount")
    fun onPostMenuAction(remotePostId: Long, action: PostRsMenuAction) {
        analyticsTracker.track(
            Stat.POST_LIST_BUTTON_PRESSED,
            site,
            mapOf(
                TRACKS_ACTION to action.toAnalyticsAction(),
                TRACKS_POST_ID to remotePostId
            )
        )
        val post = findPost(remotePostId)

        when (action) {
            PostRsMenuAction.SETTINGS ->
                _events.trySend(PostRsListEvent.OpenPostSettings(remotePostId))
            PostRsMenuAction.VIEW -> {
                val url = post?.link
                if (url == null) {
                    AppLog.w(AppLog.T.POSTS, "No link for post $remotePostId")
                    return
                }
                _events.trySend(PostRsListEvent.ViewPost(url))
            }
            PostRsMenuAction.READ ->
                _events.trySend(PostRsListEvent.ReadPost(site.siteId, remotePostId))
            PostRsMenuAction.SHARE -> {
                val url = post?.link
                if (url == null) {
                    AppLog.w(AppLog.T.POSTS, "No link for post $remotePostId")
                    return
                }
                _events.trySend(PostRsListEvent.SharePost(url, post.title))
            }
            PostRsMenuAction.BLAZE -> bridgeAndOpen(remotePostId, blaze = true)
            PostRsMenuAction.STATS -> _events.trySend(
                PostRsListEvent.ViewStats(
                    site = site, postId = remotePostId,
                    title = post?.title ?: "", url = post?.link ?: ""
                )
            )
            PostRsMenuAction.COMMENTS ->
                _events.trySend(PostRsListEvent.ViewComments(site.siteId, remotePostId))
            PostRsMenuAction.TRASH ->
                _pendingConfirmation.value = PostRsConfirmation.Trash(remotePostId)
            PostRsMenuAction.DELETE_PERMANENTLY ->
                _pendingConfirmation.value = PostRsConfirmation.Delete(remotePostId)
            PostRsMenuAction.PUBLISH -> publishPost(remotePostId)
            PostRsMenuAction.MOVE_TO_DRAFT -> moveToDraft(remotePostId)
            PostRsMenuAction.DUPLICATE -> duplicatePost(remotePostId)
        }
    }

    @MainThread
    fun onConfirmPendingAction() {
        when (val confirmation = _pendingConfirmation.value) {
            is PostRsConfirmation.Trash -> trashPost(confirmation.postId)
            is PostRsConfirmation.Delete -> deletePost(confirmation.postId)
            is PostRsConfirmation.MoveToDraft ->
                moveToDraftAndEdit(confirmation.postId)
            null -> Unit
        }
        _pendingConfirmation.value = null
    }

    @MainThread
    fun onDismissPendingAction() {
        _pendingConfirmation.value = null
    }

    private fun trashPost(postId: Long) = executePostMutation(
        successMessageResId = R.string.post_rs_trashed,
        errorMessageResId = R.string.post_rs_error_trash,
        logTag = "Trash"
    ) {
        postService.trashPost(PostEndpointType.Posts, postId)
    }

    private fun deletePost(postId: Long) = executePostMutation(
        successMessageResId = R.string.post_rs_deleted,
        errorMessageResId = R.string.post_rs_error_delete,
        logTag = "Delete"
    ) {
        postService.deletePostPermanently(PostEndpointType.Posts, postId)
    }

    private fun publishPost(postId: Long) = executePostMutation(
        successMessageResId = R.string.post_rs_published,
        errorMessageResId = R.string.post_rs_error_update_status,
        logTag = "Publish"
    ) {
        postService.updatePost(
            PostEndpointType.Posts, postId,
            postStatusUpdate(PostStatus.Publish)
        )
    }

    private fun moveToDraft(postId: Long) = executePostMutation(
        successMessageResId = R.string.post_rs_moved_to_draft,
        errorMessageResId = R.string.post_rs_error_update_status,
        logTag = "Move to draft"
    ) {
        postService.updatePost(
            PostEndpointType.Posts, postId,
            postStatusUpdate(PostStatus.Draft)
        )
    }

    @Suppress("TooGenericExceptionCaught")
    private fun moveToDraftAndEdit(postId: Long) {
        if (!checkNetwork()) return
        updateTabUiState(PostRsListTab.TRASHED) { copy(isRefreshing = true) }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    postService.updatePost(
                        PostEndpointType.Posts, postId,
                        postStatusUpdate(PostStatus.Draft)
                    )
                }
                val post = bridgePostOrNull(postId)
                if (post != null) {
                    _events.trySend(PostRsListEvent.EditPost(site, post))
                } else {
                    _events.trySend(
                        PostRsListEvent.ShowToast(R.string.post_rs_moved_to_draft)
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.e(AppLog.T.POSTS, "Move to draft failed", e)
                _snackbarMessages.trySend(
                    RsSnackbarMessage(
                        friendlyErrorMessage(e, R.string.post_rs_error_update_status)
                    )
                )
            } finally {
                updateTabUiState(PostRsListTab.TRASHED) {
                    copy(isRefreshing = false)
                }
            }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun bridgePostOrNull(remotePostId: Long) = try {
        val lastModified = findPost(remotePostId)?.lastModified
        withContext(Dispatchers.IO) {
            fluxCBridge.fetchAndBridgePost(remotePostId, site, lastModified)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppLog.e(AppLog.T.POSTS, "Bridge post failed", e)
        _snackbarMessages.trySend(
            RsSnackbarMessage(friendlyErrorMessage(e, R.string.post_not_found))
        )
        null
    }

    /**
     * Duplicates a post by creating a new draft with the same content.
     * Bridges the source post into FluxC first so we can read its
     * content, then creates a new local draft from it.
     */
    @Suppress("TooGenericExceptionCaught")
    private fun duplicatePost(remotePostId: Long) {
        _isOpeningPost.value = true
        openingJob = viewModelScope.launch {
            try {
                val lastModified = findPost(remotePostId)?.lastModified
                val postToCopy = withContext(Dispatchers.IO) {
                    fluxCBridge.fetchAndBridgePost(
                        remotePostId, site, lastModified
                    )
                }
                val newPost = postStore.instantiatePostModel(
                    site,
                    false,
                    postToCopy.title,
                    postToCopy.content,
                    FluxCPostStatus.DRAFT.toString(),
                    postToCopy.categoryIdList,
                    postToCopy.postFormat,
                    true
                )
                _events.trySend(PostRsListEvent.EditPost(site, newPost))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.e(AppLog.T.POSTS, "Duplicate post failed", e)
                _snackbarMessages.trySend(
                    RsSnackbarMessage(
                        friendlyErrorMessage(e, R.string.post_not_found)
                    )
                )
            } finally {
                _isOpeningPost.value = false
            }
        }
    }

    private fun checkNetwork(): Boolean =
        _snackbarMessages.checkNetwork(networkUtilsWrapper, resourceProvider)

    private fun friendlyErrorMessage(
        e: Exception? = null,
        defaultResId: Int? = null,
    ): String = RsErrorUtils.friendlyErrorMessage(
        e, defaultResId, resourceProvider, networkUtilsWrapper
    )

    /** Creates a PostUpdateParams for changing post status. */
    private fun postStatusUpdate(status: PostStatus) = PostUpdateParams(status = status, meta = null)

    /**
     * Executes a post mutation (trash, draft, etc.) with standard error handling.
     * Checks network, launches coroutine, executes operation on IO,
     * shows success/error messages.
     */
    @Suppress("TooGenericExceptionCaught")
    private fun executePostMutation(
        successMessageResId: Int,
        errorMessageResId: Int,
        logTag: String,
        operation: suspend () -> Unit
    ) {
        if (!checkNetwork()) return
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { operation() }
                _snackbarMessages.trySend(
                    RsSnackbarMessage(resourceProvider.getString(successMessageResId))
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.e(AppLog.T.POSTS, "$logTag failed", e)
                _snackbarMessages.trySend(
                    RsSnackbarMessage(friendlyErrorMessage(e, errorMessageResId))
                )
            }
        }
    }

    /** Searches all tab states for a [PostRsUiModel] matching [remotePostId]. */
    private fun findPost(remotePostId: Long): PostRsUiModel? {
        for (state in _tabStates.value.values) {
            for (post in state.items) {
                if (post.remoteId == remotePostId) return post
            }
        }
        return null
    }

    /**
     * Fetches the post via the bridge (fast path from FluxC cache
     * or slow path via wordpress-rs), then opens the editor or
     * Blaze promotion screen.
     */
    @Suppress("TooGenericExceptionCaught")
    private fun bridgeAndOpen(
        remotePostId: Long,
        blaze: Boolean = false
    ) {
        // Editing works offline from the list's cached copy; Blaze needs the network.
        if (blaze && !checkNetwork()) return
        _isOpeningPost.value = true
        openingJob = viewModelScope.launch {
            try {
                val lastModified = findPost(remotePostId)?.lastModified
                val post = withContext(Dispatchers.IO) {
                    fluxCBridge.fetchAndBridgePost(
                        remotePostId, site, lastModified
                    )
                }
                if (blaze) {
                    _events.trySend(
                        PostRsListEvent.PromoteWithBlaze(site, post)
                    )
                } else {
                    _events.trySend(
                        PostRsListEvent.EditPost(site, post)
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.e(AppLog.T.POSTS, "Bridge post failed", e)
                _snackbarMessages.trySend(
                    RsSnackbarMessage(
                        friendlyErrorMessage(e, R.string.post_not_found)
                    )
                )
            } finally {
                _isOpeningPost.value = false
            }
        }
    }

    /**
     * Opens a draft that exists only on this device. Refused while it's uploading or queued, since
     * PostUploadHandler pushes its queued copy regardless and would race the edit.
     */
    @MainThread
    fun openLocalDraft(localId: Int) {
        if (_isOpeningPost.value || isOpeningLocalDraft) return
        analyticsTracker.track(
            Stat.POST_LIST_ITEM_SELECTED,
            site,
            mapOf(TRACKS_ACTION to "edit", TRACKS_IS_LOCAL_DRAFT to true)
        )
        val uploadingStatus = localDraftsSource.uploadingStatus(site, localId)
        // Null when it was uploaded or removed since the sheet loaded.
        val post = if (uploadingStatus != null) null else localDraftsSource.open(site, localId)
        if (post != null) {
            isOpeningLocalDraft = true
            _events.trySend(PostRsListEvent.EditPost(site, post))
        } else {
            uploadingStatus?.let(::showUploading)
            reloadLocalDrafts()
        }
    }

    /**
     * Uploads a local draft whose upload failed again; the change listener reports the result. Refused
     * while it's already uploading: the row keeps its failure until the upload succeeds, so Retry stays
     * on screen, and another tap would queue the post a second time.
     *
     * Returns whether the upload was started. When it wasn't, a snackbar says why.
     */
    @MainThread
    fun retryLocalDraft(localId: Int): Boolean {
        analyticsTracker.track(
            Stat.POST_LIST_BUTTON_PRESSED,
            site,
            mapOf(TRACKS_ACTION to "retry", TRACKS_IS_LOCAL_DRAFT to true)
        )
        val uploadingStatus = localDraftsSource.uploadingStatus(site, localId)
        uploadingStatus?.let(::showUploading)
        val isStarted = uploadingStatus == null && checkNetwork()
        if (isStarted) {
            localDraftsSource.retry(site, localId)
            reloadLocalDrafts()
        }
        return isStarted
    }

    /**
     * Removes a local draft from this device, once the sheet has confirmed it.
     *
     * Returns false when it was refused, which a snackbar explains; the sheet closes so it can be seen.
     */
    @MainThread
    fun deleteLocalDraft(localId: Int): Boolean {
        analyticsTracker.track(
            Stat.POST_LIST_BUTTON_PRESSED,
            site,
            mapOf(TRACKS_ACTION to "delete", TRACKS_IS_LOCAL_DRAFT to true)
        )
        return when (val result = localDraftsSource.delete(site, localId)) {
            RsLocalDraftDeletion.Deleted -> {
                // FluxC removes it on its own thread, so drop the row now rather than reload. A reload that
                // races the removal can show it briefly; the change listener's reload after it settles the list.
                localDraftsJob?.cancel()
                _localDrafts.value = _localDrafts.value.filterNot { it.localId == localId }
                true
            }
            is RsLocalDraftDeletion.Uploading -> {
                showUploading(result.status)
                false
            }
            // The change listener reloads the drafts once an upload lands, so only the snackbar is left to do.
            RsLocalDraftDeletion.Uploaded -> {
                _snackbarMessages.trySend(
                    RsSnackbarMessage(resourceProvider.getString(R.string.post_rs_local_drafts_delete_uploaded))
                )
                false
            }
            // Removed elsewhere; its RemovePost reload drops the row too.
            RsLocalDraftDeletion.Gone -> true
        }
    }

    /** Words it as the editor's upload snackbar does: a post published or scheduled offline isn't a draft. */
    private fun showUploading(status: FluxCPostStatus) {
        val messageResId = if (status == FluxCPostStatus.DRAFT) {
            R.string.editor_uploading_draft
        } else {
            R.string.editor_uploading_post
        }
        _snackbarMessages.trySend(RsSnackbarMessage(resourceProvider.getString(messageResId)))
    }

    /** Reads the local drafts again, discarding any load still running. */
    private fun reloadLocalDrafts() {
        if (_site == null) return
        localDraftsJob?.cancel()
        localDraftsJob = viewModelScope.launch {
            @Suppress("TooGenericExceptionCaught")
            try {
                _localDrafts.value = localDraftsSource.load(
                    site,
                    nowLabel = resourceProvider.getString(R.string.rs_date_now),
                    dateFormat = resourceProvider.getString(R.string.rs_date_modified)
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.e(AppLog.T.POSTS, "Failed to load local drafts", e)
            }
        }
    }

    /** Abandons the post being opened, for when the fetch behind the spinner is slow. */
    @MainThread
    fun cancelOpeningPost() {
        openingJob?.cancel()
    }

    private fun getMenuActions(
        tab: PostRsListTab,
        hasPassword: Boolean,
        commentsOpen: Boolean
    ): List<PostRsMenuAction> = buildList {
        when (tab) {
            PostRsListTab.PUBLISHED -> {
                add(PostRsMenuAction.SETTINGS)
                add(PostRsMenuAction.VIEW)
                add(PostRsMenuAction.READ)
                add(PostRsMenuAction.MOVE_TO_DRAFT)
                add(PostRsMenuAction.DUPLICATE)
                add(PostRsMenuAction.SHARE)
                if (!hasPassword && blazeFeatureUtils.isSiteBlazeEligible(site)) {
                    add(PostRsMenuAction.BLAZE)
                }
                if (SiteUtils.isAccessedViaWPComRest(site) &&
                    site.hasCapabilityViewStats
                ) {
                    add(PostRsMenuAction.STATS)
                }
                if (commentsOpen) add(PostRsMenuAction.COMMENTS)
                add(PostRsMenuAction.TRASH)
            }
            PostRsListTab.DRAFTS -> {
                add(PostRsMenuAction.SETTINGS)
                add(PostRsMenuAction.VIEW)
                add(PostRsMenuAction.READ)
                if (site.hasCapabilityPublishPosts) {
                    add(PostRsMenuAction.PUBLISH)
                }
                add(PostRsMenuAction.DUPLICATE)
                add(PostRsMenuAction.SHARE)
                add(PostRsMenuAction.TRASH)
            }
            PostRsListTab.SCHEDULED -> {
                add(PostRsMenuAction.SETTINGS)
                add(PostRsMenuAction.VIEW)
                add(PostRsMenuAction.READ)
                add(PostRsMenuAction.SHARE)
                add(PostRsMenuAction.TRASH)
            }
            PostRsListTab.TRASHED -> {
                add(PostRsMenuAction.MOVE_TO_DRAFT)
                add(PostRsMenuAction.DELETE_PERMANENTLY)
            }
        }
    }

    /**
     * Maps a [PostStatus] to the corresponding [PostRsListTab]. Used during search when
     * posts from all statuses are shown together and menu actions must be per-post.
     */
    private fun tabForStatus(status: PostStatus?): PostRsListTab {
        if (status == null) return PostRsListTab.PUBLISHED
        return PostRsListTab.entries.firstOrNull { tab ->
            tab.statuses.any { it == status }
        } ?: PostRsListTab.PUBLISHED
    }

    private fun clearCollections() {
        // Cancel in-flight work first so nothing touches the collections closed below.
        collectionScope.reset()
        collections.values.forEach { it.close() }
        collections.clear()
        initializingTabs.clear()
        userRefreshingTabs.clear()
        refreshJobs.clear()
        fetchedTabs.clear()
        authorNames.clear()
        tagNamePrefetch.clear()
        visiblePostIds.clear()
        viewCounts.clear()
        commentCountCache.clear()
        featuredImages.clear()
        inFlightCommentCounts.clear()
        _tabStates.value = emptyMap()
    }

    /**
     * Initializes the observable collection for [tab] if it hasn't been created yet.
     * Creates the service, registers observers, then triggers the first refresh.
     */
    @MainThread
    fun initTab(tab: PostRsListTab) {
        if (collections.containsKey(tab) || initializingTabs.contains(tab) || isOutsideSearch(tab)) return

        initializingTabs.add(tab)
        // Reset to a loading state so a retry after a failed init clears the prior error UI.
        updateTabUiState(tab) { RsTabUiState(isLoading = true) }

        collectionScope.launch {
            @Suppress("TooGenericExceptionCaught")
            try {
                val collection = createCollection(site, tab)
                collections[tab] = collection
                initializingTabs.remove(tab)
                registerObservers(tab, collection)
                loadItemsForTab(tab)
                refreshTab(tab)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.e(AppLog.T.POSTS, "Failed to init RS post list tab", e)
                initializingTabs.remove(tab)
                updateTabUiState(tab) {
                    RsTabUiState(
                        error = friendlyErrorMessage(e),
                        isAuthError = RsErrorUtils.isAuthError(e)
                    )
                }
            }
        }
    }

    /** While searching, only the searched tab gets a collection, and only once the query is long enough. */
    private fun isOutsideSearch(tab: PostRsListTab): Boolean = _isSearchActive.value &&
        (tab != activeSearchTab || _searchQuery.value.length < MIN_SEARCH_QUERY_LENGTH)

    /**
     * Builds an observable post collection for the given [tab] on IO.
     * When a search query is active, the filter includes all statuses;
     * otherwise it uses only the statuses for the tab.
     */
    private suspend fun createCollection(
        site: SiteModel,
        tab: PostRsListTab
    ): ObservableMetadataCollection {
        var created: ObservableMetadataCollection? = null
        try {
            return withContext(Dispatchers.IO) {
                val service = serviceProvider.getService(site)
                val query = _searchQuery.value
                val authorIds = if (_authorFilter.value == AuthorFilterSelection.ME) {
                    accountStore.account?.userId?.let { listOf(it) } ?: emptyList()
                } else {
                    emptyList()
                }
                val filter = PostListFilter(
                    status = if (query.isNotBlank()) ALL_STATUSES else tab.statuses,
                    order = tab.order,
                    // Search mixes statuses and shows no date groups, so it stays on date.
                    orderby = if (query.isNotBlank()) WpApiParamPostsOrderBy.DATE else tab.orderBy,
                    search = query.ifBlank { null },
                    author = authorIds
                )
                service.posts().getObservablePostMetadataCollectionWithEditContext(
                    endpointType = PostEndpointType.Posts,
                    filter = filter,
                    perPage = PAGE_SIZE.toUInt()
                ).also { created = it }
            }
        } catch (e: CancellationException) {
            // The collection exists on the rs side even though nothing here holds it, so it has to
            // be closed on a context that cancellation cannot interrupt.
            withContext(NonCancellable + Dispatchers.IO) { created?.close() }
            throw e
        }
    }

    private fun registerObservers(tab: PostRsListTab, collection: ObservableMetadataCollection) {
        collection.addDataObserver {
            collectionScope.launch { loadItemsForTab(tab) }
        }
        collection.addListInfoObserver {
            collectionScope.launch { updateListInfoForTab(tab) }
        }
    }

    /**
     * Triggers a refresh for the given tab's collection. The PTR indicator is only shown
     * when [isUserRefresh] is true (i.e. the user explicitly pulled to refresh).
     */
    @MainThread
    fun refreshTab(tab: PostRsListTab, isUserRefresh: Boolean = false) {
        val collection = collections[tab] ?: run {
            // No collection yet (init failed or hasn't run), so Retry re-attempts the init.
            initTab(tab)
            return
        }

        if (isUserRefresh) {
            restClient.clearCaches()
            tagNamePrefetch.clear()
            userRefreshingTabs.add(tab)
            updateTabUiState(tab) { copy(isRefreshing = true, error = null) }
        } else {
            updateTabUiState(tab) {
                copy(
                    isLoading = RsTabLoading.onRefreshStarted(
                        hasItems = items.isNotEmpty(),
                        hasFetched = tab in fetchedTabs
                    ),
                    error = null
                )
            }
        }

        when {
            // A refresh with no connection can only fail, so report it without the round trip.
            !networkUtilsWrapper.isNetworkAvailable() ->
                onRefreshFailed(tab, e = null, showSnackbar = isUserRefresh)

            // The tab is already refreshing. Its progress state is set above either way, and
            // the request is replayed by [startRefresh] once the running one finishes.
            refreshJobs.deferIfRunning(tab, isUserRefresh) -> Unit

            else -> startRefresh(tab, collection, isUserRefresh)
        }
    }

    /** Runs the one refresh a tab is allowed at a time, then replays any request it deferred. */
    private fun startRefresh(
        tab: PostRsListTab,
        collection: ObservableMetadataCollection,
        isUserRefresh: Boolean
    ) {
        val job = collectionScope.launch {
            @Suppress("TooGenericExceptionCaught")
            try {
                withContext(Dispatchers.IO) { collection.refresh() }
                fetchedTabs.add(tab)
                // Drop only the "nothing to show" entries so a transient failure is retried,
                // while numbers already fetched stay put.
                viewCounts.invalidateUnresolved()
                commentCountCache.entries.removeAll { it.value == null }
                featuredImages.invalidateUnresolved()
                authorNames.invalidateUnresolved()
                userRefreshingTabs.remove(tab)
                // Read the fetched items and end both progress states here rather than relying
                // on the collection observers, which aren't guaranteed to fire for a refresh.
                loadItemsForTab(tab)
                updateTabUiState(tab) { copy(isLoading = false, isRefreshing = false) }
                // Clearing the cache above puts those rows back into the pending state, and the
                // list only asks for metrics when its visible rows change - which a refresh in
                // place does not do. Without this the skeletons would spin with nothing to
                // resolve them.
                retryMetricsForVisibleRows(tab)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onRefreshFailed(tab, e, showSnackbar = isUserRefresh)
            }
            refreshJobs.onFinished(tab)?.let { replayAsUser -> refreshTab(tab, replayAsUser) }
        }
        refreshJobs.onStarted(tab, job)
    }

    /**
     * A tab that already has posts on screen keeps them and offers a retry snackbar; an empty one
     * shows the full-screen error state.
     *
     * [e] is null when no request was made because the device is offline. The message is the same
     * either way - [friendlyErrorMessage] reports the network error whenever the device is offline,
     * regardless of what failed.
     *
     * [showSnackbar] is false when the user didn't ask for this refresh - [initTab] refreshes each
     * tab as the pager settles on it, and interrupting someone browsing cached posts with an error
     * they didn't provoke is noise. The full-screen error still covers a tab with nothing to show.
     * It's also false when another tab is already reporting the same failure.
     */
    private fun onRefreshFailed(tab: PostRsListTab, e: Exception?, showSnackbar: Boolean = true) {
        e?.let { AppLog.e(AppLog.T.POSTS, "Failed to refresh tab $tab", it) }
        userRefreshingTabs.remove(tab)
        val message = friendlyErrorMessage(e)
        val authError = RsErrorUtils.isAuthError(e)
        if (getTabUiState(tab).items.isNotEmpty()) {
            updateTabUiState(tab) {
                copy(isLoading = false, isRefreshing = false, error = null)
            }
            if (showSnackbar) {
                // The user asked, so a second failure has to be reported.
                _snackbarMessages.sendWithRetry(message, authError, resourceProvider) {
                    refreshTab(tab, isUserRefresh = true)
                }
            }
        } else {
            updateTabUiState(tab) {
                copy(
                    isLoading = false, isRefreshing = false,
                    error = message,
                    isAuthError = authError
                )
            }
        }
    }

    /** Loads the next page of posts for [tab] if not already loading. */
    @MainThread
    fun loadMorePosts(tab: PostRsListTab) {
        val collection = collections[tab] ?: return
        val current = getTabUiState(tab)
        if (current.isLoadingMore || current.isRefreshing || !current.canLoadMore) return

        updateTabUiState(tab) { copy(isLoadingMore = true) }

        collectionScope.launch {
            @Suppress("TooGenericExceptionCaught")
            try {
                withContext(Dispatchers.IO) { collection.loadNextPage() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: FetchException) {
                if (RsErrorUtils.isPastLastPage(e)) {
                    // The server never said how many pages there are; the refusal is the answer.
                    updateTabUiState(tab) { copy(isLoadingMore = false, canLoadMore = false) }
                } else {
                    onLoadMoreFailed(tab, e)
                }
            } catch (e: Exception) {
                onLoadMoreFailed(tab, e)
            }
        }
    }

    private fun onLoadMoreFailed(tab: PostRsListTab, e: Exception) {
        AppLog.e(AppLog.T.POSTS, "Failed to load more for tab $tab", e)
        updateTabUiState(tab) { copy(isLoadingMore = false) }
        _snackbarMessages.trySend(RsSnackbarMessage(friendlyErrorMessage(e)))
    }

    /** Reads cached items from the collection and maps them to [PostRsUiModel] instances. */
    /** The rows' models, and the tag ids of the posts they hold, whose names are stored for offline use. */
    private suspend fun readItems(
        collection: ObservableMetadataCollection,
        isSearch: Boolean,
        nowLabel: String,
        modifiedDateFormat: String?
    ): Pair<List<PostRsUiModel>, List<Long>> = withContext(Dispatchers.IO) {
        val loaded = collection.loadItems()
        val models = loaded.map { item ->
            item.state.toContentItemUiModel<PostRsMenuAction>(
                item.id,
                nowLabel,
                showStatus = isSearch,
                modifiedDateFormat = modifiedDateFormat
            )
        }
        models to loaded.flatMap { it.state.cachedPostOrNull()?.tags.orEmpty() }
    }

    private suspend fun loadItemsForTab(tab: PostRsListTab) {
        val collection = collections[tab] ?: return

        @Suppress("TooGenericExceptionCaught")
        try {
            // Snapshotted rather than read live: this function suspends for IO between the
            // three reads below, and the query can change under it.
            val isSearch = isSearching
            val nowLabel = resourceProvider.getString(R.string.rs_date_now)
            val modifiedDateFormat = tab.modifiedDateLabelResId
                .takeIf { !isSearch && it != 0 }
                ?.let(resourceProvider::getString)
            val (items, tagIds) = readItems(collection, isSearch, nowLabel, modifiedDateFormat)
            val existingPosts = getTabUiState(tab).items
            val uiModels = items.map { model ->
                val effectiveTab = if (isSearch) tabForStatus(model.status) else tab
                val existing = existingPosts
                    .firstOrNull { it.remoteId == model.remoteId }
                featuredImages.carryOver(model, existing).copy(
                    actions = getMenuActions(effectiveTab, model.hasPassword, model.commentsOpen),
                    authorDisplayName = if (
                        model.authorId != 0L &&
                        model.authorId == existing?.authorId
                    ) {
                        existing.authorDisplayName
                    } else {
                        null
                    },
                    // Read straight from the metrics cache: rebuilding from the collection would
                    // otherwise blank out numbers already fetched on every change it reports.
                    viewCount = viewCounts.countFor(model.remoteId),
                    commentCount = commentCountCache[model.remoteId],
                    // Search mixes statuses into one list, and metrics are only fetched for
                    // published posts, so skeletons there would never resolve.
                    areMetricsPending = expectsMetrics(tab) &&
                        !isSearch &&
                        isAnyMetricOutstanding(model.remoteId)

                )
            }
            updateTabUiState(tab) {
                copy(
                    items = uiModels,
                    isLoading = RsTabLoading.onItemsLoaded(
                        wasLoading = isLoading,
                        hasItems = uiModels.isNotEmpty()
                    ),
                    error = null
                )
            }
            featuredImages.resolve(tab, site, uiModels)
            authorNames.resolve(tab, site, uiModels)
            // Stored so these posts can be opened offline later.
            tagNamePrefetch.prefetch(site, tagIds)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.e(AppLog.T.POSTS, "Failed to load items for tab $tab", e)
        }
    }

    private fun applyFeaturedImages(tab: PostRsListTab, images: Map<Long, FeaturedImageUrls>) {
        updateTabUiState(tab) {
            copy(items = items.map { featuredImages.withImage(it, images) })
        }
    }

    private fun applyAuthorNames(tab: PostRsListTab, names: Map<Long, String>) {
        updateTabUiState(tab) {
            copy(items = items.map { post -> names[post.authorId]?.let { post.copy(authorDisplayName = it) } ?: post })
        }
    }

    /**
     * Flips the list between its two densities, persisting the choice for the pages list too.
     *
     * Condensed does not fetch metrics, so returning to comfortable has to ask for them: the rows on
     * screen have not changed, and the visible-row stream is what normally triggers a fetch.
     */
    @MainThread
    fun onDensityToggled(tab: PostRsListTab) {
        val next = ContentListDensity.of(!_density.value.isCondensed)
        _density.value = next
        appPrefsWrapper.isContentListCondensed = next.isCondensed
        collectionScope.launch {
            // Re-map the rows so their pending flags match the new density before anything fetches.
            loadItemsForTab(tab)
            if (!next.isCondensed) retryMetricsForVisibleRows(tab)
        }
    }

    /**
     * Whether rows on [tab] should expect metrics at all, and so whether to show a skeleton.
     *
     * Published posts only, and only at comfortable density - a condensed row shows no metrics, so
     * it does not fetch them either. Within that, comment counts work on every site while view
     * counts are an extra that only WordPress.com-connected sites add on top.
     */
    private fun expectsMetrics(tab: PostRsListTab) =
        tab == PostRsListTab.PUBLISHED && !_density.value.isCondensed

    /**
     * Search results mix statuses into one list and metrics are only fetched for published posts,
     * so anything shown while searching would wait on a fetch that never comes.
     */
    private val isSearching: Boolean get() = _searchQuery.value.isNotBlank()

    /** Whether either metric is still expected for [postId] but has not arrived. */
    private fun isAnyMetricOutstanding(postId: Long) =
        !commentCountCache.containsKey(postId) ||
            (canFetchViewCounts && viewCounts.isOutstanding(postId))

    /**
     * Fetches metrics for the rows currently on screen.
     *
     * Driven by scroll position rather than by the page load because neither source is free: view
     * counts are one request per post, and comment counts are one per visible batch.
     *
     * Published posts only - a draft has neither a view history nor comments. Skipped entirely
     * while searching, since results there mix statuses and a draft has nothing to report.
     */
    @MainThread
    fun onRowsVisible(tab: PostRsListTab, postIds: List<Long>) {
        // Recorded before the guard, not after: a list opened condensed does not fetch, but it
        // still has to know what is on screen so that switching to comfortable can ask for it.
        // Otherwise retryMetricsForVisibleRows finds an empty set and the rows shimmer for good.
        visiblePostIds.record(tab, postIds)
        if (!expectsMetrics(tab) || isSearching) return
        fetchCommentCounts(tab, postIds)
        fetchViewCounts(tab, postIds)
    }

    @MainThread
    private fun fetchViewCounts(tab: PostRsListTab, postIds: List<Long>) {
        // The counts come from WordPress.com, so there is nothing to ask for without a bearer token.
        val hasAccessToken = !accountStore.accessToken.isNullOrEmpty()
        if (!canFetchViewCounts || !hasAccessToken) return
        viewCounts.fetch(tab, site.siteId, postIds)
    }

    /**
     * Fetches comment counts for the visible rows in a single batched request.
     *
     * Unlike view counts this needs no WordPress.com account or stats capability: it reads the
     * site's own REST API through whichever transport the site already uses.
     */
    @MainThread
    private fun fetchCommentCounts(tab: PostRsListTab, postIds: List<Long>) {
        val wanted = postIds.filter {
            !commentCountCache.containsKey(it) && it !in inFlightCommentCounts
        }
        if (wanted.isEmpty()) return

        inFlightCommentCounts.addAll(wanted)
        collectionScope.launch {
            @Suppress("TooGenericExceptionCaught")
            try {
                val counts = try {
                    withContext(Dispatchers.IO) {
                        commentCountFetcher.fetchCommentCounts(site, wanted)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppLog.e(AppLog.T.POSTS, "Failed to fetch comment counts", e)
                    emptyMap()
                }
                // Every id is written, so anything the fetch could not answer for is recorded as
                // "nothing to show" and its row stops waiting; a refresh clears those and retries.
                wanted.forEach { commentCountCache[it] = counts[it] }
                applyMetrics(tab, wanted)
            } finally {
                inFlightCommentCounts.removeAll(wanted.toSet())
            }
        }
    }

    /**
     * Re-requests metrics for the rows already on screen, for when something other than scrolling
     * put them back into the pending state.
     */
    @MainThread
    private fun retryMetricsForVisibleRows(tab: PostRsListTab) {
        val visible = visiblePostIds.visible(tab)
        if (visible.isEmpty()) return
        onRowsVisible(tab, visible.toList())
    }

    /** Pushes whatever the caches now hold for [postIds] onto the tab's rows. */
    @MainThread
    private fun applyMetrics(tab: PostRsListTab, postIds: List<Long>) {
        val touched = postIds.toSet()
        updateTabUiState(tab) {
            copy(
                items = items.map { post ->
                    if (post.remoteId in touched) {
                        post.copy(
                            viewCount = viewCounts.countFor(post.remoteId),
                            commentCount = commentCountCache[post.remoteId],
                            // Mirrors the guard in loadItemsForTab: without it a late-landing
                            // fetch could raise a skeleton over a search result.
                            areMetricsPending = !isSearching &&
                                isAnyMetricOutstanding(post.remoteId)
                        )
                    } else {
                        post
                    }
                }
            )
        }
    }

    /**
     * Reads pagination and sync state from the collection's list info and updates
     * the tab's UI state accordingly.
     */
    private suspend fun updateListInfoForTab(tab: PostRsListTab) {
        val collection = collections[tab] ?: return

        // A late observer can hit a collection mid-teardown, and this scope has no handler.
        @Suppress("TooGenericExceptionCaught")
        val listInfo = try {
            withContext(Dispatchers.IO) { collection.listInfo() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.e(AppLog.T.POSTS, "Failed to read list info for tab $tab", e)
            return
        }
        val morePages = listInfo?.hasMorePages ?: false
        val fetchingFirstPage = listInfo?.state == ListState.FETCHING_FIRST_PAGE
        val isUserRefresh = userRefreshingTabs.contains(tab)

        if (!fetchingFirstPage) userRefreshingTabs.remove(tab)

        val isError = listInfo?.state == ListState.ERROR
        val hasPosts = getTabUiState(tab).items.isNotEmpty()
        val errorMessage = if (isError) friendlyErrorMessage() else null

        if (isError && hasPosts) {
            // Just sync state; the refresh or load-more that failed reports it.
            updateTabUiState(tab) {
                copy(
                    isLoading = false,
                    isRefreshing = false,
                    isLoadingMore = false,
                    canLoadMore = morePages,
                    error = null
                )
            }
        } else {
            updateTabUiState(tab) {
                copy(
                    isLoading = RsTabLoading.onListInfoChanged(
                        wasLoading = isLoading,
                        isFetchingFirstPage = fetchingFirstPage,
                        hasItems = items.isNotEmpty(),
                        hasFetched = tab in fetchedTabs
                    ),
                    isRefreshing = isUserRefresh && fetchingFirstPage,
                    isLoadingMore = listInfo?.state
                        == ListState.FETCHING_NEXT_PAGE,
                    canLoadMore = morePages,
                    error = errorMessage
                )
            }
        }
    }

    /** Returns the current UI state for [tab], or a default loading state. */
    private fun getTabUiState(tab: PostRsListTab): RsTabUiState<PostRsUiModel> {
        return _tabStates.value[tab] ?: RsTabUiState(isLoading = true)
    }

    /** Updates the UI state for [tab] by applying [update] to the current state. */
    private fun updateTabUiState(
        tab: PostRsListTab,
        update: RsTabUiState<PostRsUiModel>.() -> RsTabUiState<PostRsUiModel>
    ) {
        _tabStates.value += (tab to getTabUiState(tab).update())
    }

    public override fun onCleared() {
        changeListener.stop()
        clearCollections()
    }

    companion object {
        private const val PAGE_SIZE = 20
        private const val POST_TYPE = "post"

        private val ALL_STATUSES = PostRsListTab.entries.flatMap { it.statuses }.distinct()

        private const val TRACKS_SELECTED_TAB = "selected_tab"
        private const val TRACKS_SELECTED_AUTHOR_FILTER = "author_filter_selection"
        private const val TRACKS_ACTION = "action"
        private const val TRACKS_POST_ID = "post_id"
        private const val TRACKS_CREATE_NEW_POST = "create_new_post"
        private const val TRACKS_IS_LOCAL_DRAFT = "is_local_draft"
    }
}

private fun PostRsMenuAction.toAnalyticsAction(): String = when (this) {
    PostRsMenuAction.SETTINGS -> "settings"
    PostRsMenuAction.VIEW -> "view"
    PostRsMenuAction.READ -> "read"
    PostRsMenuAction.PUBLISH -> "publish"
    PostRsMenuAction.MOVE_TO_DRAFT -> "move_to_draft"
    PostRsMenuAction.DUPLICATE -> "copy"
    PostRsMenuAction.SHARE -> "share"
    PostRsMenuAction.BLAZE -> "promote_with_blaze"
    PostRsMenuAction.STATS -> "stats"
    PostRsMenuAction.COMMENTS -> "comments"
    PostRsMenuAction.TRASH -> "trash"
    PostRsMenuAction.DELETE_PERMANENTLY -> "delete"
}
