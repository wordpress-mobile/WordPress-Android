package org.wordpress.android.ui.postsrs

import androidx.lifecycle.viewModelScope
import app.cash.turbine.test
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.mockito.Mock
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.never
import org.mockito.kotlin.stub
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.timeout
import org.mockito.kotlin.verifyBlocking
import org.mockito.kotlin.whenever
import org.wordpress.android.BaseUnitTest
import org.wordpress.android.R
import org.wordpress.android.analytics.AnalyticsTracker.Stat
import org.wordpress.android.fluxc.Dispatcher
import org.wordpress.android.fluxc.model.CauseOfOnPostChanged
import org.wordpress.android.fluxc.model.PostModel
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.fluxc.model.post.PostStatus as FluxCPostStatus
import org.wordpress.android.fluxc.store.AccountStore
import org.wordpress.android.fluxc.store.PostStore
import org.wordpress.android.fluxc.store.PostStore.OnPostChanged
import org.wordpress.android.fluxc.store.PostStore.OnPostUploaded
import org.wordpress.android.ui.blaze.BlazeFeatureUtils
import org.wordpress.android.ui.mysite.SelectedSiteRepository
import org.wordpress.android.ui.newstats.datasource.PostViewsDataResult
import org.wordpress.android.ui.newstats.datasource.StatsDataSource
import org.wordpress.android.ui.newstats.datasource.StatsErrorType
import org.wordpress.android.ui.posts.AuthorFilterSelection
import org.wordpress.android.ui.rs.RsFluxCBridge
import org.wordpress.android.ui.rs.RsLocalDraftDeletion
import org.wordpress.android.ui.rs.RsLocalDraftUiModel
import org.wordpress.android.ui.rs.RsLocalDrafts
import org.wordpress.android.ui.rs.RsReveal
import org.wordpress.android.ui.rs.data.RsSiteRestClient
import org.wordpress.android.ui.rs.data.WpServiceProvider
import org.wordpress.android.ui.prefs.AppPrefsWrapper
import org.wordpress.android.ui.rs.RsCommentCountFetcher
import org.wordpress.android.ui.rs.RsPostChangeListener
import org.wordpress.android.ui.rs.contentlist.ContentListDensity
import org.wordpress.android.util.NetworkUtilsWrapper
import org.wordpress.android.util.analytics.AnalyticsTrackerWrapper
import org.wordpress.android.viewmodel.ResourceProvider

@ExperimentalCoroutinesApi
@Suppress("LargeClass")
class PostRsListViewModelTest : BaseUnitTest(StandardTestDispatcher()) {
    @Mock lateinit var selectedSiteRepository: SelectedSiteRepository
    @Mock lateinit var serviceProvider: WpServiceProvider
    @Mock lateinit var restClient: RsSiteRestClient
    @Mock lateinit var resourceProvider: ResourceProvider
    @Mock lateinit var postStore: PostStore
    @Mock lateinit var fluxCBridge: RsFluxCBridge
    @Mock lateinit var blazeFeatureUtils: BlazeFeatureUtils
    @Mock lateinit var networkUtilsWrapper: NetworkUtilsWrapper
    @Mock lateinit var accountStore: AccountStore
    @Mock lateinit var appPrefsWrapper: AppPrefsWrapper
    @Mock lateinit var analyticsTracker: AnalyticsTrackerWrapper
    @Mock lateinit var statsDataSource: StatsDataSource
    @Mock lateinit var commentCountFetcher: RsCommentCountFetcher
    @Mock lateinit var dispatcher: Dispatcher
    @Mock lateinit var localDraftsSource: RsLocalDrafts

    private lateinit var site: SiteModel
    private lateinit var changeListener: RsPostChangeListener
    private var activeViewModel: PostRsListViewModel? = null

    @Before
    fun setUp() {
        site = SiteModel().apply {
            id = 1
            siteId = 123L
        }
        changeListener = RsPostChangeListener(dispatcher, postStore)
        whenever(selectedSiteRepository.getSelectedSite()).thenReturn(site)
        whenever(appPrefsWrapper.postListAuthorSelection)
            .thenReturn(AuthorFilterSelection.EVERYONE)
        whenever(resourceProvider.getString(any())).thenReturn("error")
        whenever(networkUtilsWrapper.isNetworkAvailable()).thenReturn(true)
        stubLocalDrafts(emptyList())
    }

    private fun stubLocalDrafts(drafts: List<RsLocalDraftUiModel>) {
        localDraftsSource.stub {
            on { load(any(), any(), anyOrNull()) } doReturn drafts
        }
    }

    @After
    fun tearDown() {
        activeViewModel?.viewModelScope?.cancel()
        activeViewModel = null
    }

    private fun createViewModel() = PostRsListViewModel(
        selectedSiteRepository = selectedSiteRepository,
        serviceProvider = serviceProvider,
        restClient = restClient,
        resourceProvider = resourceProvider,
        postStore = postStore,
        fluxCBridge = fluxCBridge,
        blazeFeatureUtils = blazeFeatureUtils,
        networkUtilsWrapper = networkUtilsWrapper,
        accountStore = accountStore,
        appPrefsWrapper = appPrefsWrapper,
        analyticsTracker = analyticsTracker,
        changeListener = changeListener,
        statsDataSource = statsDataSource,
        commentCountFetcher = commentCountFetcher,
        localDraftsSource = localDraftsSource,
    ).also { activeViewModel = it }

    @Test
    fun `a post changed through FluxC refreshes the list`() = test {
        val viewModel = createViewModel()
        viewModel.onScreenVisible()
        advanceUntilIdle()

        changeListener.onPostUploaded(OnPostUploaded(postUpload(), false))
        advanceUntilIdle()

        verify(restClient).clearCaches()
    }

    @Test
    fun `a post changed through FluxC does not refresh the list while offline`() = test {
        whenever(networkUtilsWrapper.isNetworkAvailable()).thenReturn(false)
        val viewModel = createViewModel()
        viewModel.onScreenVisible()
        advanceUntilIdle()

        changeListener.onPostUploaded(OnPostUploaded(postUpload(), false))
        advanceUntilIdle()

        verify(restClient, never()).clearCaches()
    }

    @Test
    fun `changes while the screen is hidden are refreshed once when it is shown`() = test {
        val viewModel = createViewModel()
        viewModel.onScreenVisible()
        viewModel.onScreenHidden()
        advanceUntilIdle()

        changeListener.onPostUploaded(OnPostUploaded(postUpload(), false))
        advanceUntilIdle()
        changeListener.onPostUploaded(OnPostUploaded(postUpload(), false))
        advanceUntilIdle()
        verify(restClient, never()).clearCaches()

        viewModel.onScreenVisible()

        verify(restClient).clearCaches()
    }

    @Test
    fun `a change that arrived offline is refreshed when the screen is next shown`() = test {
        whenever(networkUtilsWrapper.isNetworkAvailable()).thenReturn(false)
        val viewModel = createViewModel()
        viewModel.onScreenVisible()
        advanceUntilIdle()

        changeListener.onPostUploaded(OnPostUploaded(postUpload(), false))
        advanceUntilIdle()
        verify(restClient, never()).clearCaches()

        whenever(networkUtilsWrapper.isNetworkAvailable()).thenReturn(true)
        viewModel.onScreenHidden()
        viewModel.onScreenVisible()

        verify(restClient).clearCaches()
    }

    @Test
    fun `clearing the view model stops the change listener`() {
        createViewModel().onCleared()

        verify(dispatcher).unregister(changeListener)
    }

    private fun postUpload() = PostModel().apply {
        setIsPage(false)
        setLocalSiteId(site.id)
    }

    private fun postUpload(status: String, remotePostId: Long = UPLOADED_POST_ID) =
        postUpload().apply {
            setStatus(status)
            setRemotePostId(remotePostId)
        }

    @Test
    fun `a published post is revealed on the published tab`() = test {
        val viewModel = createViewModel()
        viewModel.onScreenVisible()
        advanceUntilIdle()

        changeListener.onPostUploaded(OnPostUploaded(postUpload("publish"), false))
        advanceUntilIdle()

        viewModel.revealRequests.test {
            assertThat(awaitItem())
                .isEqualTo(RsReveal(PostRsListTab.PUBLISHED, UPLOADED_POST_ID))
        }
    }

    @Test
    fun `a new draft is revealed on the drafts tab`() = test {
        val viewModel = createViewModel()
        viewModel.onScreenVisible()
        advanceUntilIdle()

        changeListener.onPostUploaded(OnPostUploaded(postUpload("draft"), false))
        advanceUntilIdle()

        viewModel.revealRequests.test {
            assertThat(awaitItem())
                .isEqualTo(RsReveal(PostRsListTab.DRAFTS, UPLOADED_POST_ID))
        }
    }

    @Test
    fun `an upload while the screen is hidden is revealed when it is shown`() = test {
        val viewModel = createViewModel()
        viewModel.onScreenVisible()
        viewModel.onScreenHidden()
        advanceUntilIdle()

        changeListener.onPostUploaded(OnPostUploaded(postUpload("publish"), false))
        advanceUntilIdle()

        viewModel.revealRequests.test {
            expectNoEvents()

            viewModel.onScreenVisible()

            assertThat(awaitItem())
                .isEqualTo(RsReveal(PostRsListTab.PUBLISHED, UPLOADED_POST_ID))
        }
    }

    @Test
    fun `an upload with an unrecognized status is not revealed`() = test {
        val viewModel = createViewModel()
        viewModel.onScreenVisible()
        advanceUntilIdle()

        changeListener.onPostUploaded(OnPostUploaded(postUpload("gibberish"), false))
        advanceUntilIdle()

        viewModel.revealRequests.test { expectNoEvents() }
    }

    @Test
    fun `when no site selected, emits ShowToast and Finish`() = test {
        whenever(selectedSiteRepository.getSelectedSite())
            .thenReturn(null)

        val viewModel = createViewModel()

        viewModel.events.test {
            val first = awaitItem()
            assertThat(first)
                .isInstanceOf(PostRsListEvent.ShowToast::class.java)
            assertThat((first as PostRsListEvent.ShowToast).messageResId)
                .isEqualTo(R.string.blog_not_found)

            val second = awaitItem()
            assertThat(second).isEqualTo(PostRsListEvent.Finish)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `tab states are empty on init`() {
        val viewModel = createViewModel()
        assertThat(viewModel.tabStates.value).isEmpty()
    }

    @Test
    fun `search is inactive on init`() {
        val viewModel = createViewModel()
        assertThat(viewModel.isSearchActive.value).isFalse()
    }

    @Test
    fun `search query is empty on init`() {
        val viewModel = createViewModel()
        assertThat(viewModel.searchQuery.value).isEmpty()
    }

    @Test
    fun `pending confirmation is null on init`() {
        val viewModel = createViewModel()
        assertThat(viewModel.pendingConfirmation.value).isNull()
    }

    @Test
    fun `onSearchOpen sets isSearchActive to true`() {
        val viewModel = createViewModel()

        viewModel.onSearchOpen()

        assertThat(viewModel.isSearchActive.value).isTrue()
    }

    @Test
    fun `onSearchClose sets isSearchActive to false`() {
        val viewModel = createViewModel()
        viewModel.onSearchOpen()

        viewModel.onSearchClose(PostRsListTab.PUBLISHED)

        assertThat(viewModel.isSearchActive.value).isFalse()
    }

    @Test
    fun `onSearchClose clears search query`() {
        val viewModel = createViewModel()
        viewModel.onSearchOpen()
        viewModel.onSearchQueryChanged(
            "test query", PostRsListTab.PUBLISHED
        )

        viewModel.onSearchClose(PostRsListTab.PUBLISHED)

        assertThat(viewModel.searchQuery.value).isEmpty()
    }

    @Test
    fun `onSearchQueryChanged updates search query`() {
        val viewModel = createViewModel()

        viewModel.onSearchQueryChanged(
            "hello", PostRsListTab.PUBLISHED
        )

        assertThat(viewModel.searchQuery.value).isEqualTo("hello")
    }

    @Test
    fun `onSearchQueryChanged with blank clears tab states`() {
        val viewModel = createViewModel()

        viewModel.onSearchQueryChanged("", PostRsListTab.PUBLISHED)

        assertThat(viewModel.tabStates.value).isEmpty()
    }

    @Test
    fun `onAuthorFilterChanged updates author filter`() {
        val viewModel = createViewModel()

        viewModel.onAuthorFilterChanged(
            AuthorFilterSelection.ME, PostRsListTab.PUBLISHED
        )

        assertThat(viewModel.authorFilter.value)
            .isEqualTo(AuthorFilterSelection.ME)
    }

    @Test
    fun `onAuthorFilterChanged persists preference`() {
        val viewModel = createViewModel()

        viewModel.onAuthorFilterChanged(
            AuthorFilterSelection.ME, PostRsListTab.PUBLISHED
        )

        verify(appPrefsWrapper).postListAuthorSelection =
            AuthorFilterSelection.ME
    }

    @Test
    fun `onAuthorFilterChanged ignores same selection`() {
        val viewModel = createViewModel()

        viewModel.onAuthorFilterChanged(
            AuthorFilterSelection.EVERYONE, PostRsListTab.PUBLISHED
        )

        verify(appPrefsWrapper, never()).postListAuthorSelection =
            any()
    }

    @Test
    fun `openPost on trashed tab sets MoveToDraft confirmation`() {
        val viewModel = createViewModel()

        viewModel.openPost(42L, PostRsListTab.TRASHED)

        assertThat(viewModel.pendingConfirmation.value)
            .isEqualTo(PostRsConfirmation.MoveToDraft(42L))
    }

    @Test
    fun `openPost emits EditPost when bridge succeeds`() = test {
        val postModel = PostModel()
        whenever(fluxCBridge.fetchAndBridgePost(42L, site))
            .thenReturn(postModel)
        val viewModel = createViewModel()

        viewModel.events.test {
            viewModel.openPost(42L, PostRsListTab.PUBLISHED)
            advanceUntilIdle()

            val event = awaitItem()
            assertThat(event)
                .isInstanceOf(PostRsListEvent.EditPost::class.java)
            val editEvent = event as PostRsListEvent.EditPost
            assertThat(editEvent.post).isEqualTo(postModel)
            assertThat(editEvent.site).isEqualTo(site)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `openPost shows snackbar when bridge fails`() = test {
        whenever(fluxCBridge.fetchAndBridgePost(42L, site))
            .thenAnswer { throw IllegalStateException("not found") }
        val viewModel = createViewModel()

        viewModel.snackbarMessages.test {
            viewModel.openPost(42L, PostRsListTab.PUBLISHED)
            advanceUntilIdle()

            val message = awaitItem()
            assertThat(message.message).isNotEmpty()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `isOpeningPost is false on init`() {
        val viewModel = createViewModel()
        assertThat(viewModel.isOpeningPost.value).isFalse()
    }

    @Test
    fun `createNewPost emits CreatePost event`() = test {
        val viewModel = createViewModel()

        viewModel.events.test {
            viewModel.createNewPost()

            val event = awaitItem()
            assertThat(event)
                .isInstanceOf(PostRsListEvent.CreatePost::class.java)
            assertThat((event as PostRsListEvent.CreatePost).site)
                .isEqualTo(site)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `onPostMenuAction TRASH sets Trash confirmation`() {
        val viewModel = createViewModel()

        viewModel.onPostMenuAction(42L, PostRsMenuAction.TRASH)

        assertThat(viewModel.pendingConfirmation.value)
            .isEqualTo(PostRsConfirmation.Trash(42L))
    }

    @Test
    fun `onPostMenuAction DELETE sets Delete confirmation`() {
        val viewModel = createViewModel()

        viewModel.onPostMenuAction(
            42L, PostRsMenuAction.DELETE_PERMANENTLY
        )

        assertThat(viewModel.pendingConfirmation.value)
            .isEqualTo(PostRsConfirmation.Delete(42L))
    }

    @Test
    fun `onPostMenuAction READ emits ReadPost event`() = test {
        val viewModel = createViewModel()

        viewModel.events.test {
            viewModel.onPostMenuAction(42L, PostRsMenuAction.READ)

            val event = awaitItem()
            assertThat(event)
                .isInstanceOf(PostRsListEvent.ReadPost::class.java)
            val readEvent = event as PostRsListEvent.ReadPost
            assertThat(readEvent.blogId).isEqualTo(site.siteId)
            assertThat(readEvent.postId).isEqualTo(42L)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `onPostMenuAction COMMENTS emits ViewComments`() = test {
        val viewModel = createViewModel()

        viewModel.events.test {
            viewModel.onPostMenuAction(
                42L, PostRsMenuAction.COMMENTS
            )

            val event = awaitItem()
            assertThat(event).isInstanceOf(
                PostRsListEvent.ViewComments::class.java
            )
            val commentsEvent =
                event as PostRsListEvent.ViewComments
            assertThat(commentsEvent.blogId).isEqualTo(site.siteId)
            assertThat(commentsEvent.postId).isEqualTo(42L)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `onPostMenuAction STATS emits ViewStats`() = test {
        val viewModel = createViewModel()

        viewModel.events.test {
            viewModel.onPostMenuAction(42L, PostRsMenuAction.STATS)

            val event = awaitItem()
            assertThat(event).isInstanceOf(
                PostRsListEvent.ViewStats::class.java
            )
            val statsEvent = event as PostRsListEvent.ViewStats
            assertThat(statsEvent.site).isEqualTo(site)
            assertThat(statsEvent.postId).isEqualTo(42L)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `onPostMenuAction VIEW does not crash when post unknown`() {
        val viewModel = createViewModel()

        viewModel.onPostMenuAction(42L, PostRsMenuAction.VIEW)

        // No event emitted and no crash — post link is null
        assertThat(viewModel.pendingConfirmation.value).isNull()
    }

    @Test
    fun `onDismissPendingAction clears pending confirmation`() {
        val viewModel = createViewModel()
        viewModel.onPostMenuAction(42L, PostRsMenuAction.TRASH)
        assertThat(viewModel.pendingConfirmation.value).isNotNull()

        viewModel.onDismissPendingAction()

        assertThat(viewModel.pendingConfirmation.value).isNull()
    }

    @Test
    fun `onConfirmPendingAction with null pending does nothing`() {
        val viewModel = createViewModel()
        assertThat(viewModel.pendingConfirmation.value).isNull()

        viewModel.onConfirmPendingAction()

        assertThat(viewModel.pendingConfirmation.value).isNull()
    }

    @Test
    fun `onConfirmPendingAction clears pending confirmation`() {
        val viewModel = createViewModel()
        viewModel.onPostMenuAction(42L, PostRsMenuAction.TRASH)

        viewModel.onConfirmPendingAction()

        assertThat(viewModel.pendingConfirmation.value).isNull()
    }

    @Test
    fun `isAuthorFilterSupported is false for non-WPCom sites`() {
        site.setIsWPCom(false)
        val viewModel = createViewModel()

        assertThat(viewModel.isAuthorFilterSupported).isFalse()
    }

    @Test
    fun `isAuthorFilterSupported is false for single user sites`() {
        site.setIsWPCom(true)
        site.hasCapabilityEditOthersPosts = true
        site.setIsSingleUserSite(true)
        val viewModel = createViewModel()

        assertThat(viewModel.isAuthorFilterSupported).isFalse()
    }

    @Test
    fun `isAuthorFilterSupported is false without edit others`() {
        site.setIsWPCom(true)
        site.hasCapabilityEditOthersPosts = false
        site.setIsSingleUserSite(false)
        val viewModel = createViewModel()

        assertThat(viewModel.isAuthorFilterSupported).isFalse()
    }

    @Test
    fun `isAuthorFilterSupported is true when all conditions met`() {
        site.setIsWPCom(true)
        site.hasCapabilityEditOthersPosts = true
        site.setIsSingleUserSite(false)
        val viewModel = createViewModel()

        assertThat(viewModel.isAuthorFilterSupported).isTrue()
    }

    @Test
    fun `onConfirmPendingAction shows snackbar when offline`() =
        test {
            whenever(networkUtilsWrapper.isNetworkAvailable())
                .thenReturn(false)
            val viewModel = createViewModel()
            viewModel.onPostMenuAction(42L, PostRsMenuAction.TRASH)

            viewModel.snackbarMessages.test {
                viewModel.onConfirmPendingAction()

                val message = awaitItem()
                assertThat(message.message).isNotEmpty()
                cancelAndIgnoreRemainingEvents()
            }
        }
    // region density

    @Test
    fun `density starts from the stored preference`() = test {
        whenever(appPrefsWrapper.isContentListCondensed).thenReturn(true)

        val viewModel = createViewModel()

        assertThat(viewModel.density.value).isEqualTo(ContentListDensity.CONDENSED)
    }

    @Test
    fun `density defaults to comfortable`() = test {
        whenever(appPrefsWrapper.isContentListCondensed).thenReturn(false)

        val viewModel = createViewModel()

        assertThat(viewModel.density.value).isEqualTo(ContentListDensity.COMFORTABLE)
    }

    @Test
    fun `toggling density persists the new value`() = test {
        whenever(appPrefsWrapper.isContentListCondensed).thenReturn(false)
        val viewModel = createViewModel()

        viewModel.onDensityToggled(PostRsListTab.PUBLISHED)
        advanceUntilIdle()

        assertThat(viewModel.density.value).isEqualTo(ContentListDensity.CONDENSED)
        verify(appPrefsWrapper).isContentListCondensed = true
    }

    @Test
    fun `a condensed list fetches no metrics for its visible rows`() = test {
        // The point of condensing: the rows show no views or comments, so nothing is requested.
        whenever(appPrefsWrapper.isContentListCondensed).thenReturn(true)
        val viewModel = createViewModel()

        viewModel.onRowsVisible(PostRsListTab.PUBLISHED, listOf(1L, 2L))
        advanceUntilIdle()

        verify(commentCountFetcher, never()).fetchCommentCounts(any(), any())
        verify(statsDataSource, never()).fetchPostViews(any(), any())
    }


    @Test
    fun `rows seen while condensed are fetched once the list becomes comfortable`() = test {
        // A condensed list fetches nothing, but it must still remember what is on screen: the
        // density toggle re-requests for those rows, and nothing else will if the same rows stay
        // visible after the switch.
        whenever(appPrefsWrapper.isContentListCondensed).thenReturn(true)
        whenever(commentCountFetcher.fetchCommentCounts(any(), any())).thenReturn(emptyMap())
        val viewModel = createViewModel()
        viewModel.onRowsVisible(PostRsListTab.PUBLISHED, listOf(1L, 2L))
        advanceUntilIdle()
        verify(commentCountFetcher, never()).fetchCommentCounts(any(), any())

        viewModel.onDensityToggled(PostRsListTab.PUBLISHED)
        advanceUntilIdle()

        // The fetch hops to Dispatchers.IO, which the test scheduler does not drive, so poll for
        // the interaction rather than asserting it has already happened.
        verifyBlocking(commentCountFetcher, timeout(FETCH_TIMEOUT_MS)) {
            fetchCommentCounts(any(), any())
        }
    }

    @Test
    fun `refreshTab triggers init when collection not initialized`() {
        val viewModel = createViewModel()

        viewModel.refreshTab(PostRsListTab.PUBLISHED, isUserRefresh = true)

        // No collection exists, so refreshTab falls back to initTab rather than returning. Without
        // that fallback the tab keeps whatever state the failed init left and a Retry tap is a
        // no-op, so the loading state is the observable evidence init was re-attempted.
        val state = viewModel.tabStates.value[PostRsListTab.PUBLISHED]
        assertThat(state).isNotNull
        assertThat(state?.isLoading).isTrue
        assertThat(state?.error).isNull()
    }

    @Test
    fun `a neighbouring tab's visible rows do not strand the published tab's fetches`() = test {
        // The pager composes the next tab mid-drag and its visible-row stream reports against that
        // tab. Held as one set, those ids would replace the published tab's, and the retry below
        // would then ask for posts that were never on screen.
        whenever(appPrefsWrapper.isContentListCondensed).thenReturn(true)
        whenever(accountStore.accessToken).thenReturn("token")
        whenever(commentCountFetcher.fetchCommentCounts(any(), any())).thenReturn(emptyMap())
        whenever(statsDataSource.fetchPostViews(any(), any()))
            .thenReturn(PostViewsDataResult.Error(StatsErrorType.NOT_AVAILABLE))
        site.origin = SiteModel.ORIGIN_WPCOM_REST
        site.hasCapabilityViewStats = true
        val viewModel = createViewModel()

        viewModel.onRowsVisible(PostRsListTab.PUBLISHED, listOf(PUBLISHED_ROW_ID))
        viewModel.onRowsVisible(PostRsListTab.DRAFTS, listOf(DRAFT_ROW_ID))
        advanceUntilIdle()

        viewModel.onDensityToggled(PostRsListTab.PUBLISHED)
        advanceUntilIdle()

        verifyBlocking(statsDataSource, timeout(FETCH_TIMEOUT_MS)) {
            fetchPostViews(any(), eq(PUBLISHED_ROW_ID))
        }
        verify(statsDataSource, never()).fetchPostViews(any(), eq(DRAFT_ROW_ID))
    }

    // endregion

    // region Local drafts

    @Test
    fun `local drafts are loaded when the screen becomes visible`() = test {
        stubLocalDrafts(listOf(localDraft()))
        val viewModel = createViewModel()

        viewModel.onScreenVisible()
        advanceUntilIdle()

        assertThat(viewModel.localDrafts.value).containsExactly(localDraft())
    }

    @Test
    fun `a failed upload reloads local drafts without refreshing the server list`() = test {
        val viewModel = createViewModel()
        viewModel.onScreenVisible()
        advanceUntilIdle()

        changeListener.onPostUploaded(OnPostUploaded(postUpload(), false).apply { error = genericPostError() })
        advanceUntilIdle()

        verifyBlocking(localDraftsSource, times(2)) { load(any(), any(), anyOrNull()) }
        verify(restClient, never()).clearCaches()
    }

    @Test
    fun `a successful upload reloads local drafts`() = test {
        val viewModel = createViewModel()
        viewModel.onScreenVisible()
        advanceUntilIdle()

        changeListener.onPostUploaded(OnPostUploaded(postUpload(), false))
        advanceUntilIdle()

        verifyBlocking(localDraftsSource, times(2)) { load(any(), any(), anyOrNull()) }
    }

    @Test
    fun `a local draft opens in the editor`() = test {
        val post = postUpload()
        whenever(localDraftsSource.open(site, LOCAL_DRAFT_ID)).thenReturn(post)
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.events.test {
            viewModel.openLocalDraft(LOCAL_DRAFT_ID)

            assertThat(awaitItem()).isEqualTo(PostRsListEvent.EditPost(site, post))
        }
        verify(analyticsTracker).track(
            Stat.POST_LIST_ITEM_SELECTED,
            site,
            mapOf("action" to "edit", "is_local_draft" to true)
        )
    }

    @Test
    fun `a second tap on a local draft opens nothing until the screen is back`() = test {
        val post = postUpload()
        whenever(localDraftsSource.open(site, LOCAL_DRAFT_ID)).thenReturn(post)
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.events.test {
            viewModel.openLocalDraft(LOCAL_DRAFT_ID)
            viewModel.openLocalDraft(LOCAL_DRAFT_ID)
            assertThat(awaitItem()).isEqualTo(PostRsListEvent.EditPost(site, post))
            expectNoEvents()

            viewModel.onScreenVisible()
            viewModel.openLocalDraft(LOCAL_DRAFT_ID)
            assertThat(awaitItem()).isEqualTo(PostRsListEvent.EditPost(site, post))
        }
    }

    @Test
    fun `a local draft that is uploading or queued is not opened`() = test {
        whenever(localDraftsSource.uploadingStatus(site, LOCAL_DRAFT_ID)).thenReturn(FluxCPostStatus.DRAFT)
        whenever(resourceProvider.getString(R.string.editor_uploading_draft)).thenReturn("Uploading")
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.snackbarMessages.test {
            viewModel.openLocalDraft(LOCAL_DRAFT_ID)

            assertThat(awaitItem().message).isEqualTo("Uploading")
        }
        advanceUntilIdle()
        verify(localDraftsSource, never()).open(any(), any())
        verifyBlocking(localDraftsSource) { load(any(), any(), anyOrNull()) }
    }

    @Test
    fun `a local draft that is gone is not opened, and the drafts are reloaded`() = test {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.events.test {
            viewModel.openLocalDraft(LOCAL_DRAFT_ID)
            advanceUntilIdle()

            expectNoEvents()
        }
        verifyBlocking(localDraftsSource) { load(any(), any(), anyOrNull()) }
    }

    @Test
    fun `retry restarts the upload and reloads the drafts`() = test {
        val viewModel = createViewModel()

        val isStarted = viewModel.retryLocalDraft(LOCAL_DRAFT_ID)
        advanceUntilIdle()

        assertThat(isStarted).isTrue
        verify(localDraftsSource).retry(site, LOCAL_DRAFT_ID)
        verifyBlocking(localDraftsSource) { load(any(), any(), anyOrNull()) }
        verify(analyticsTracker).track(
            Stat.POST_LIST_BUTTON_PRESSED,
            site,
            mapOf("action" to "retry", "is_local_draft" to true)
        )
    }

    @Test
    fun `retry offline does not start an upload`() = test {
        whenever(networkUtilsWrapper.isNetworkAvailable()).thenReturn(false)
        val viewModel = createViewModel()

        val isStarted = viewModel.retryLocalDraft(LOCAL_DRAFT_ID)

        assertThat(isStarted).isFalse
        verify(localDraftsSource, never()).retry(any(), any())
    }

    @Test
    fun `retry while the draft is already uploading is refused`() = test {
        whenever(localDraftsSource.uploadingStatus(site, LOCAL_DRAFT_ID)).thenReturn(FluxCPostStatus.DRAFT)
        whenever(resourceProvider.getString(R.string.editor_uploading_draft)).thenReturn("Uploading")
        val viewModel = createViewModel()

        viewModel.snackbarMessages.test {
            assertThat(viewModel.retryLocalDraft(LOCAL_DRAFT_ID)).isFalse

            assertThat(awaitItem().message).isEqualTo("Uploading")
        }
        verify(localDraftsSource, never()).retry(any(), any())
    }

    @Test
    fun `a post published offline that is uploading is called a post, not a draft`() = test {
        whenever(localDraftsSource.uploadingStatus(site, LOCAL_DRAFT_ID)).thenReturn(FluxCPostStatus.PUBLISHED)
        whenever(resourceProvider.getString(R.string.editor_uploading_post)).thenReturn("Post uploading")
        val viewModel = createViewModel()

        viewModel.snackbarMessages.test {
            viewModel.retryLocalDraft(LOCAL_DRAFT_ID)

            assertThat(awaitItem().message).isEqualTo("Post uploading")
        }
    }

    @Test
    fun `delete removes the draft and drops its row without waiting for the removal`() = test {
        stubLocalDrafts(listOf(localDraft()))
        whenever(localDraftsSource.delete(site, LOCAL_DRAFT_ID)).thenReturn(RsLocalDraftDeletion.Deleted)
        val viewModel = createViewModel()
        viewModel.onScreenVisible()
        advanceUntilIdle()
        // FluxC hasn't removed it yet, so a reload would still find it.

        val isDeleted = viewModel.deleteLocalDraft(LOCAL_DRAFT_ID)
        advanceUntilIdle()

        assertThat(isDeleted).isTrue
        assertThat(viewModel.localDrafts.value).isEmpty()
        verify(localDraftsSource).delete(site, LOCAL_DRAFT_ID)
        verify(analyticsTracker).track(
            Stat.POST_LIST_BUTTON_PRESSED,
            site,
            mapOf("action" to "delete", "is_local_draft" to true)
        )
    }

    @Test
    fun `a removed post reloads local drafts without refreshing the server list`() = test {
        val viewModel = createViewModel()
        viewModel.onScreenVisible()
        advanceUntilIdle()

        changeListener.onPostChanged(OnPostChanged(CauseOfOnPostChanged.RemovePost(LOCAL_DRAFT_ID, 0L), 1))
        advanceUntilIdle()

        verifyBlocking(localDraftsSource, times(2)) { load(any(), any(), anyOrNull()) }
        verify(restClient, never()).clearCaches()
    }

    @Test
    fun `deleting a draft that was uploaded meanwhile says so`() = test {
        whenever(localDraftsSource.delete(site, LOCAL_DRAFT_ID)).thenReturn(RsLocalDraftDeletion.Uploaded)
        whenever(resourceProvider.getString(R.string.post_rs_local_drafts_delete_uploaded)).thenReturn("Uploaded")
        val viewModel = createViewModel()

        viewModel.snackbarMessages.test {
            assertThat(viewModel.deleteLocalDraft(LOCAL_DRAFT_ID)).isFalse

            assertThat(awaitItem().message).isEqualTo("Uploaded")
        }
    }

    @Test
    fun `delete while the draft is uploading is refused`() = test {
        whenever(localDraftsSource.delete(site, LOCAL_DRAFT_ID))
            .thenReturn(RsLocalDraftDeletion.Uploading(FluxCPostStatus.DRAFT))
        whenever(resourceProvider.getString(R.string.editor_uploading_draft)).thenReturn("Uploading")
        val viewModel = createViewModel()

        viewModel.snackbarMessages.test {
            assertThat(viewModel.deleteLocalDraft(LOCAL_DRAFT_ID)).isFalse

            assertThat(awaitItem().message).isEqualTo("Uploading")
        }
    }

    @Test
    fun `deleting a draft removed elsewhere succeeds quietly`() = test {
        whenever(localDraftsSource.delete(site, LOCAL_DRAFT_ID)).thenReturn(RsLocalDraftDeletion.Gone)
        val viewModel = createViewModel()

        viewModel.snackbarMessages.test {
            assertThat(viewModel.deleteLocalDraft(LOCAL_DRAFT_ID)).isTrue

            expectNoEvents()
        }
    }

    @Test
    fun `a server post tapped while a local draft is opening is not opened`() = test {
        whenever(localDraftsSource.open(site, LOCAL_DRAFT_ID)).thenReturn(postUpload())
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.openLocalDraft(LOCAL_DRAFT_ID)
        viewModel.openPost(42L, PostRsListTab.PUBLISHED)
        advanceUntilIdle()

        verifyBlocking(fluxCBridge, never()) { fetchAndBridgePost(any(), any(), anyOrNull()) }
    }

    private fun localDraft() = RsLocalDraftUiModel(
        localId = LOCAL_DRAFT_ID,
        title = "Title",
        excerpt = "",
        isEmpty = false,
        dateLabel = "Modified: Jan 1, 2024",
        isUploadFailed = false,
    )

    private fun genericPostError() = PostStore.PostError(PostStore.PostErrorType.GENERIC_ERROR)

    // endregion
}

private const val UPLOADED_POST_ID = 4242L
private const val LOCAL_DRAFT_ID = 11
private const val PUBLISHED_ROW_ID = 1L
private const val DRAFT_ROW_ID = 99L
private const val FETCH_TIMEOUT_MS = 2_000L
