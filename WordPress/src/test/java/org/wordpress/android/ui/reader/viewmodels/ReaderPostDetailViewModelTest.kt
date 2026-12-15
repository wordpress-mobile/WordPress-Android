package org.wordpress.android.ui.reader.viewmodels

import androidx.lifecycle.MutableLiveData
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyList
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mock
import org.mockito.Mockito.lenient
import org.mockito.kotlin.KArgumentCaptor
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.doSuspendableAnswer
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.wordpress.android.BaseUnitTest
import org.wordpress.android.R
import org.wordpress.android.analytics.AnalyticsTracker
import org.wordpress.android.datasets.ReaderBlogTableWrapper
import org.wordpress.android.datasets.wrappers.ReaderCommentTableWrapper
import org.wordpress.android.datasets.wrappers.ReaderPostTableWrapper
import org.wordpress.android.fluxc.model.AccountModel
import org.wordpress.android.fluxc.model.LikeModel
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.fluxc.store.AccountStore
import org.wordpress.android.fluxc.store.SiteStore
import org.wordpress.android.models.ReaderComment
import org.wordpress.android.models.ReaderCommentList
import org.wordpress.android.models.ReaderPost
import org.wordpress.android.models.ReaderTag
import org.wordpress.android.ui.avatars.TrainOfAvatarsItem
import org.wordpress.android.ui.avatars.TrainOfAvatarsItem.AvatarItem
import org.wordpress.android.ui.avatars.TrainOfAvatarsItem.TrailingLabelTextItem
import org.wordpress.android.ui.engagement.EngagementUtils
import org.wordpress.android.ui.engagement.GetLikesHandler
import org.wordpress.android.ui.engagement.GetLikesUseCase.GetLikesState
import org.wordpress.android.ui.engagement.GetLikesUseCase.GetLikesState.Failure
import org.wordpress.android.ui.engagement.GetLikesUseCase.GetLikesState.LikesData
import org.wordpress.android.ui.engagement.utils.GetLikesTestConfig.TEST_CONFIG_1
import org.wordpress.android.ui.engagement.utils.GetLikesTestConfig.TEST_CONFIG_5
import org.wordpress.android.ui.engagement.utils.getGetLikesState
import org.wordpress.android.ui.pages.SnackbarMessageHolder
import org.wordpress.android.ui.reader.ReaderAvailability
import org.wordpress.android.ui.reader.ReaderPostDetailUiStateBuilder
import org.wordpress.android.ui.reader.actions.ReaderActions.UpdateResult
import org.wordpress.android.ui.reader.discover.ReaderNavigationEvents
import org.wordpress.android.ui.reader.discover.ReaderNavigationEvents.OpenEditorForReblog
import org.wordpress.android.ui.reader.discover.ReaderNavigationEvents.OpenUrl
import org.wordpress.android.ui.reader.discover.ReaderNavigationEvents.ReplaceRelatedPostDetailsWithHistory
import org.wordpress.android.ui.reader.discover.ReaderNavigationEvents.ShowEngagedPeopleList
import org.wordpress.android.ui.reader.discover.ReaderNavigationEvents.ShowMediaPreview
import org.wordpress.android.ui.reader.discover.ReaderNavigationEvents.ShowPostInWebView
import org.wordpress.android.ui.reader.discover.ReaderNavigationEvents.ShowPostsByTag
import org.wordpress.android.ui.reader.discover.ReaderNavigationEvents.ShowRelatedPostDetails
import org.wordpress.android.ui.reader.discover.ReaderNavigationEvents.ShowSitePickerForResult
import org.wordpress.android.ui.reader.discover.ReaderPostActions
import org.wordpress.android.ui.reader.discover.ReaderPostCardAction.PrimaryAction
import org.wordpress.android.ui.reader.discover.ReaderPostCardActionType
import org.wordpress.android.ui.reader.discover.ReaderPostCardActionType.BOOKMARK
import org.wordpress.android.ui.reader.discover.ReaderPostCardActionType.COMMENTS
import org.wordpress.android.ui.reader.discover.ReaderPostCardActionType.FOLLOW
import org.wordpress.android.ui.reader.discover.ReaderPostCardActionType.LIKE
import org.wordpress.android.ui.reader.discover.ReaderPostCardActionType.REBLOG
import org.wordpress.android.ui.reader.discover.ReaderPostCardActionsHandler
import org.wordpress.android.ui.reader.discover.ReaderPostMoreButtonUiStateBuilder
import org.wordpress.android.ui.reader.discover.interests.TagUiState
import org.wordpress.android.ui.reader.models.ReaderSimplePost
import org.wordpress.android.ui.reader.models.ReaderSimplePostList
import org.wordpress.android.ui.reader.reblog.ReblogUseCase
import org.wordpress.android.ui.reader.repository.ReaderCommentRepository
import org.wordpress.android.ui.reader.repository.ReaderPostRepository
import org.wordpress.android.ui.reader.tracker.ReaderTracker
import org.wordpress.android.ui.reader.usecases.ReaderFetchPostUseCase
import org.wordpress.android.ui.reader.usecases.ReaderFetchPostUseCase.FetchReaderPostState
import org.wordpress.android.ui.reader.usecases.ReaderFetchPostUseCase.FetchReaderPostState.AlreadyRunning
import org.wordpress.android.ui.reader.usecases.ReaderFetchPostUseCase.FetchReaderPostState.Failed
import org.wordpress.android.ui.reader.usecases.ReaderFetchRelatedPostsUseCase
import org.wordpress.android.ui.reader.usecases.ReaderFetchRelatedPostsUseCase.FetchRelatedPostsState
import org.wordpress.android.ui.reader.usecases.ReaderGetPostUseCase
import org.wordpress.android.ui.reader.usecases.ReaderMarkPostAsSeenUseCase
import org.wordpress.android.ui.reader.usecases.ReaderSiteFollowUseCase.FollowSiteState.FollowStatusChanged
import org.wordpress.android.ui.reader.utils.ReaderUtilsWrapper
import org.wordpress.android.ui.reader.viewmodels.ReaderPostDetailViewModel.CommentSnippetUiState
import org.wordpress.android.ui.reader.viewmodels.ReaderPostDetailViewModel.PostRefreshed
import org.wordpress.android.ui.reader.viewmodels.ReaderPostDetailViewModel.TrainOfFacesUiState
import org.wordpress.android.ui.reader.viewmodels.ReaderPostDetailViewModel.UiState
import org.wordpress.android.ui.reader.viewmodels.ReaderPostDetailViewModel.UiState.ErrorUiState
import org.wordpress.android.ui.reader.viewmodels.ReaderPostDetailViewModel.UiState.LoadingUiState
import org.wordpress.android.ui.reader.viewmodels.ReaderPostDetailViewModel.UiState.ReaderPostDetailsUiState
import org.wordpress.android.ui.reader.viewmodels.ReaderPostDetailViewModel.UiState.ReaderPostDetailsUiState.RelatedPostsUiState
import org.wordpress.android.ui.reader.viewmodels.ReaderPostDetailViewModel.UiState.ReaderPostDetailsUiState.RelatedPostsUiState.ReaderRelatedPostUiState
import org.wordpress.android.ui.reader.views.uistates.FollowButtonUiState
import org.wordpress.android.ui.reader.views.uistates.ReaderBlogSectionUiState
import org.wordpress.android.ui.reader.views.uistates.ReaderBlogSectionUiState.ReaderBlogSectionClickData
import org.wordpress.android.ui.reader.views.uistates.ReaderPostDetailsHeaderAction
import org.wordpress.android.ui.reader.views.uistates.ReaderPostDetailsHeaderUiState
import org.wordpress.android.ui.utils.HtmlMessageUtils
import org.wordpress.android.ui.utils.UiDimen.UIDimenRes
import org.wordpress.android.ui.utils.UiString.UiStringRes
import org.wordpress.android.ui.utils.UiString.UiStringText
import org.wordpress.android.util.NetworkUtilsWrapper
import org.wordpress.android.util.WpUrlUtilsWrapper
import org.wordpress.android.util.config.CommentsSnippetFeatureConfig
import org.wordpress.android.util.config.LikesEnhancementsFeatureConfig
import org.wordpress.android.util.config.ReaderReadingPreferencesFeatureConfig
import org.wordpress.android.util.image.ImageType.BLAVATAR_CIRCULAR
import org.wordpress.android.viewmodel.Event

private const val POST_PARAM_POSITION = 0
private const val ON_BUTTON_CLICKED_PARAM_POSITION = 2
private const val ON_HEADER_ACTION_PARAM_POSITION = 3

private const val IS_GLOBAL_RELATED_POSTS_PARAM_POSITION = 2
private const val ON_RELATED_POST_ITEM_CLICKED_PARAM_POSITION = 3

private const val INTERCEPTED_URI = "intercepted uri"

@Suppress("LargeClass")
@ExperimentalCoroutinesApi
class ReaderPostDetailViewModelTest : BaseUnitTest() {
    private lateinit var viewModel: ReaderPostDetailViewModel

    @Mock
    private lateinit var readerPostCardActionsHandler: ReaderPostCardActionsHandler

    @Mock
    private lateinit var readerUtilsWrapper: ReaderUtilsWrapper

    @Mock
    private lateinit var postDetailsUiStateBuilder: ReaderPostDetailUiStateBuilder

    @Mock
    private lateinit var readerPostTableWrapper: ReaderPostTableWrapper

    @Mock
    private lateinit var readerBlogTableWrapper: ReaderBlogTableWrapper

    @Mock
    private lateinit var menuUiStateBuilder: ReaderPostMoreButtonUiStateBuilder

    @Mock
    private lateinit var reblogUseCase: ReblogUseCase

    @Mock
    private lateinit var readerFetchRelatedPostsUseCase: ReaderFetchRelatedPostsUseCase

    @Mock
    private lateinit var readerGetPostUseCase: ReaderGetPostUseCase

    @Mock
    private lateinit var readerFetchPostUseCase: ReaderFetchPostUseCase

    @Mock
    private lateinit var readerPostRepository: ReaderPostRepository

    @Mock
    private lateinit var readerSimplePost: ReaderSimplePost

    @Mock
    private lateinit var readerTracker: ReaderTracker

    @Mock
    private lateinit var siteStore: SiteStore

    @Mock
    private lateinit var accountStore: AccountStore

    @Mock
    private lateinit var wpUrlUtilsWrapper: WpUrlUtilsWrapper

    @Mock
    private lateinit var getLikesHandler: GetLikesHandler

    @Mock
    private lateinit var likesEnhancementsFeatureConfig: LikesEnhancementsFeatureConfig

    @Mock
    private lateinit var engagementUtils: EngagementUtils

    @Mock
    private lateinit var htmlMessageUtils: HtmlMessageUtils

    @Mock
    private lateinit var networkUtilsWrapper: NetworkUtilsWrapper

    @Mock
    private lateinit var commentsSnippetFeatureConfig: CommentsSnippetFeatureConfig

    @Mock
    private lateinit var readerCommentTableWrapper: ReaderCommentTableWrapper

    @Mock
    private lateinit var readerCommentRepository: ReaderCommentRepository

    @Mock
    private lateinit var readingPreferencesFeatureConfig: ReaderReadingPreferencesFeatureConfig

    @Mock
    private lateinit var readerAvailability: ReaderAvailability

    @Mock
    private lateinit var markPostAsSeenUseCase: ReaderMarkPostAsSeenUseCase

    private val fakePostFollowStatusChangedFeed = MutableLiveData<FollowStatusChanged>()
    private val fakeRefreshPostFeed = MutableLiveData<Event<Unit>>()
    private val fakeNavigationFeed = MutableLiveData<Event<ReaderNavigationEvents>>()
    private val fakeSnackBarFeed = MutableLiveData<Event<SnackbarMessageHolder>>()
    private val getLikesState = MutableLiveData<GetLikesState>()

    private lateinit var likesCaptor: KArgumentCaptor<List<LikeModel>>

    private val snackbarEvents = MutableLiveData<Event<SnackbarMessageHolder>>()

    private val readerPost = createDummyReaderPost(2)
    private val readerCommentSnippetList = createDummyReaderPostCommentSnippetList()
    private val site = SiteModel().apply { siteId = readerPost.blogId }

    private lateinit var relatedPosts: ReaderSimplePostList

    private lateinit var capturedOnHeaderAction: (ReaderPostDetailsHeaderAction) -> Unit

    @Before
    @Suppress("LongMethod")
    fun setUp() = test {
        viewModel = ReaderPostDetailViewModel(
            readerPostCardActionsHandler,
            readerUtilsWrapper,
            readerPostTableWrapper,
            readerBlogTableWrapper,
            menuUiStateBuilder,
            postDetailsUiStateBuilder,
            reblogUseCase,
            readerFetchRelatedPostsUseCase,
            readerGetPostUseCase,
            readerFetchPostUseCase,
            siteStore,
            accountStore,
            readerTracker,
            wpUrlUtilsWrapper,
            testDispatcher(),
            testDispatcher(),
            testDispatcher(),
            getLikesHandler,
            likesEnhancementsFeatureConfig,
            engagementUtils,
            htmlMessageUtils,
            networkUtilsWrapper,
            commentsSnippetFeatureConfig,
            readerCommentTableWrapper,
            readerCommentRepository,
            readerPostRepository,
            readingPreferencesFeatureConfig,
            readerAvailability,
            markPostAsSeenUseCase,
        )
        whenever(readerGetPostUseCase.get(any(), any(), any())).thenReturn(Pair(readerPost, false))
        whenever(readerPostCardActionsHandler.followStatusUpdated).thenReturn(fakePostFollowStatusChangedFeed)
        whenever(readerPostCardActionsHandler.refreshPosts).thenReturn(fakeRefreshPostFeed)
        whenever(readerPostCardActionsHandler.navigationEvents).thenReturn(fakeNavigationFeed)
        whenever(readerPostCardActionsHandler.snackbarEvents).thenReturn(fakeSnackBarFeed)
        whenever(siteStore.getSiteBySiteId(readerPost.blogId)).thenReturn(site)

        whenever(readerUtilsWrapper.getTagFromTagName(anyOrNull(), anyOrNull())).doAnswer<ReaderTag> {
            val tagSlug = it.getArgument<String>(0)
            mock { on { it.tagSlug } doReturn tagSlug }
        }

        whenever(
            readerPostTableWrapper.getBlogPost(
                anyOrNull(),
                anyOrNull(),
                anyOrNull()
            )
        ).thenReturn(readerPost)

        whenever(
            readerCommentTableWrapper.getCommentsForPostSnippet(
                anyOrNull(),
                anyOrNull()
            )
        ).thenReturn(readerCommentSnippetList)

        whenever(
            postDetailsUiStateBuilder.mapPostToUiState(
                anyOrNull(),
                anyOrNull(),
                anyOrNull(),
                anyOrNull(),
            )
        ).thenAnswer {
            val post = it.getArgument<ReaderPost>(POST_PARAM_POSITION)
            capturedOnHeaderAction = it.getArgument(ON_HEADER_ACTION_PARAM_POSITION)
            // propagate some of the arguments
            createDummyReaderPostDetailsUiState(
                post,
                onButtonClicked = it.getArgument(ON_BUTTON_CLICKED_PARAM_POSITION),
            )
        }

        relatedPosts = ReaderSimplePostList().apply { add(readerSimplePost) }

        whenever(
            postDetailsUiStateBuilder.mapRelatedPostsToUiState(
                anyOrNull(),
                anyOrNull(),
                anyOrNull(),
                anyOrNull()
            )
        ).thenAnswer {
            // propagate some of the arguments
            createDummyRelatedPostsUiState(
                it.getArgument(IS_GLOBAL_RELATED_POSTS_PARAM_POSITION),
                it.getArgument(ON_RELATED_POST_ITEM_CLICKED_PARAM_POSITION)
            )
        }

        whenever(
            postDetailsUiStateBuilder.buildCommentSnippetUiState(
                anyOrNull(),
                anyOrNull(),
                anyOrNull()
            )
        ).thenAnswer {
            createDummyCommentSnippetUiState()
        }

        whenever(reblogUseCase.onReblogSiteSelected(ArgumentMatchers.anyInt(), anyOrNull())).thenReturn(mock())
        whenever(reblogUseCase.convertReblogStateToNavigationEvent(anyOrNull())).thenReturn(mock<OpenEditorForReblog>())

        whenever(likesEnhancementsFeatureConfig.isEnabled()).thenReturn(true)
        whenever(getLikesHandler.snackbarEvents).thenReturn(snackbarEvents)
        whenever(getLikesHandler.likesStatusUpdate).thenReturn(getLikesState)

        whenever(commentsSnippetFeatureConfig.isEnabled()).thenReturn(true)
        lenient().whenever(readerCommentRepository.fetchCommentsForSnippet(any(), any()))
            .thenReturn(UpdateResult.UNCHANGED)

        likesCaptor = argumentCaptor()

        // Default mock for fetch post - returns Success
        whenever(readerFetchPostUseCase.fetchPost(anyLong(), anyLong(), anyBoolean()))
            .thenReturn(FetchReaderPostState.Success)
    }

    /* SHOW POST - LOADING */
    @Test
    fun `given local post not found, when show post is triggered, then loading state is shown`() =
        testWithoutLocalPost {
            val observers = init(showPost = false)
            whenever(readerFetchPostUseCase.fetchPost(anyLong(), anyLong(), anyBoolean()))
                .thenReturn(FetchReaderPostState.Success)

            viewModel.onShowPost(blogId = readerPost.blogId, postId = readerPost.postId)

            assertThat(observers.uiStates.first()).isEqualTo(LoadingUiState)
        }

    @Test
    fun `given local post found, when show post is triggered, then loading state is not shown`() = test {
        val observers = init(showPost = false)
        whenever(readerGetPostUseCase.get(anyLong(), anyLong(), anyBoolean())).thenReturn(Pair(readerPost, false))

        viewModel.onShowPost(blogId = readerPost.blogId, postId = readerPost.postId)

        assertThat(observers.uiStates.first()).isNotInstanceOf(LoadingUiState::class.java)
    }

    /* MARK POST AS SEEN */
    @Test
    fun `given post on screen, when it loads and is refetched, then it's marked seen once`() = test {
        givenPostCanBeMarkedSeen()
        viewModel.onScreenVisibilityChanged(isVisible = true)

        viewModel.onShowPost(blogId = readerPost.blogId, postId = readerPost.postId)
        viewModel.onScreenVisibilityChanged(isVisible = false)
        viewModel.onScreenVisibilityChanged(isVisible = true)

        verify(markPostAsSeenUseCase, times(1)).markPostAsSeenInBackground(readerPost)
    }

    @Test
    fun `given post fetched off screen, when it comes on screen, then it's marked seen`() = test {
        givenPostCanBeMarkedSeen()
        viewModel.onShowPost(blogId = readerPost.blogId, postId = readerPost.postId)
        verify(markPostAsSeenUseCase, never()).markPostAsSeenInBackground(any())

        viewModel.onScreenVisibilityChanged(isVisible = true)

        verify(markPostAsSeenUseCase).markPostAsSeenInBackground(readerPost)
    }

    @Test
    fun `given post on screen, when its fetch hasn't finished, then it isn't marked seen yet`() = test {
        init(showPost = false)
        whenever(readerFetchPostUseCase.fetchPost(anyLong(), anyLong(), anyBoolean()))
            .doSuspendableAnswer { awaitCancellation() }
        viewModel.onScreenVisibilityChanged(isVisible = true)

        viewModel.onShowPost(blogId = readerPost.blogId, postId = readerPost.postId)

        verify(markPostAsSeenUseCase, never()).markPostAsSeenInBackground(any())
    }

    @Test
    fun `given post on screen, when it's left before its fetch finishes, then it's marked seen`() = test {
        init(showPost = false)
        whenever(readerFetchPostUseCase.fetchPost(anyLong(), anyLong(), anyBoolean()))
            .doSuspendableAnswer { awaitCancellation() }
        whenever(markPostAsSeenUseCase.markPostAsSeenInBackground(readerPost)).thenReturn(true)
        viewModel.onScreenVisibilityChanged(isVisible = true)
        viewModel.onShowPost(blogId = readerPost.blogId, postId = readerPost.postId)

        viewModel.onScreenVisibilityChanged(isVisible = false)

        verify(markPostAsSeenUseCase).markPostAsSeenInBackground(readerPost)
    }

    @Test
    fun `given post left the screen, when it loads, then it isn't marked seen`() = test {
        givenPostCanBeMarkedSeen()
        viewModel.onScreenVisibilityChanged(isVisible = true)
        viewModel.onScreenVisibilityChanged(isVisible = false)

        viewModel.onShowPost(blogId = readerPost.blogId, postId = readerPost.postId)

        verify(markPostAsSeenUseCase, never()).markPostAsSeenInBackground(any())
    }

    @Test
    fun `given marking couldn't start, when the post comes on screen again, then it's tried again`() = test {
        givenPostCanBeMarkedSeen()
        whenever(markPostAsSeenUseCase.markPostAsSeenInBackground(readerPost)).thenReturn(false, true)
        viewModel.onScreenVisibilityChanged(isVisible = true)
        viewModel.onShowPost(blogId = readerPost.blogId, postId = readerPost.postId)

        viewModel.onScreenVisibilityChanged(isVisible = false)
        viewModel.onScreenVisibilityChanged(isVisible = true)

        verify(markPostAsSeenUseCase, times(2)).markPostAsSeenInBackground(readerPost)
    }

    @Test
    fun `given post marked seen, when returning to it through post history, then it isn't marked again`() = test {
        givenPostCanBeMarkedSeen()
        viewModel.onScreenVisibilityChanged(isVisible = true)
        val otherPost = createDummyReaderPost(3)
        whenever(readerGetPostUseCase.get(eq(otherPost.blogId), eq(otherPost.postId), anyBoolean()))
            .thenReturn(Pair(otherPost, false))

        viewModel.onShowPost(blogId = readerPost.blogId, postId = readerPost.postId)
        viewModel.onShowPost(blogId = otherPost.blogId, postId = otherPost.postId)
        viewModel.onShowPost(blogId = readerPost.blogId, postId = readerPost.postId)

        verify(markPostAsSeenUseCase, times(1)).markPostAsSeenInBackground(readerPost)
        verify(markPostAsSeenUseCase, times(1)).markPostAsSeenInBackground(otherPost)
    }

    private suspend fun givenPostCanBeMarkedSeen() {
        init(showPost = false)
        whenever(readerFetchPostUseCase.fetchPost(anyLong(), anyLong(), anyBoolean()))
            .thenReturn(FetchReaderPostState.Success)
        lenient().whenever(markPostAsSeenUseCase.markPostAsSeenInBackground(any())).thenReturn(true)
    }

    /* SHOW POST - GET LOCAL POST */
    @Test
    fun `given local post is found, when show post is triggered, then ui is updated`() = test {
        val observers = init(showPost = false)
        whenever(readerGetPostUseCase.get(anyLong(), anyLong(), anyBoolean())).thenReturn(Pair(readerPost, false))

        viewModel.onShowPost(blogId = readerPost.blogId, postId = readerPost.postId)

        assertThat(observers.uiStates.last()).isInstanceOf(ReaderPostDetailsUiState::class.java)
    }

    @Test
    fun `given local post is found, when show post is triggered, then post is updated in webview`() = test {
        val observers = init(showPost = false)
        whenever(readerGetPostUseCase.get(anyLong(), anyLong(), anyBoolean())).thenReturn(Pair(readerPost, false))

        viewModel.onShowPost(blogId = readerPost.blogId, postId = readerPost.postId)

        assertThat(observers.navigation.last().peekContent()).isInstanceOf(ShowPostInWebView::class.java)
    }

    @Test
    fun `given local post not found, when show post is triggered, then post is fetched from remote server`() =
        testWithoutLocalPost {
            init(showPost = false)
            whenever(readerFetchPostUseCase.fetchPost(anyLong(), anyLong(), anyBoolean()))
                .thenReturn(FetchReaderPostState.Success)

            viewModel.onShowPost(blogId = readerPost.blogId, postId = readerPost.postId)

            verify(readerFetchPostUseCase).fetchPost(readerPost.blogId, readerPost.postId, false)
        }

    /* SHOW POST - FETCH SUCCESS HANDLING */
    @Test
    fun `given request succeeded, when post is fetched, then post details ui is updated`() = test {
        val observers = init()
        whenever(readerGetPostUseCase.get(any(), any(), any()))
            .thenReturn(Pair(null, false))
            .thenReturn(Pair(readerPost, false))
        whenever(readerFetchPostUseCase.fetchPost(anyLong(), anyLong(), anyBoolean()))
            .thenReturn(FetchReaderPostState.Success)

        viewModel.onShowPost(blogId = readerPost.blogId, postId = readerPost.postId)

        val postDetailsUiStates = observers.uiStates.filterIsInstance<ReaderPostDetailsUiState>()
        assertThat(postDetailsUiStates.size).isEqualTo(2)
    }

    @Test
    fun `given request succeeded, when post is fetched, then post is shown in web view`() = test {
        val observers = init()
        whenever(readerGetPostUseCase.get(any(), any(), any()))
            .thenReturn(Pair(null, false))
            .thenReturn(Pair(readerPost, false))
        whenever(readerFetchPostUseCase.fetchPost(anyLong(), anyLong(), anyBoolean()))
            .thenReturn(FetchReaderPostState.Success)

        viewModel.onShowPost(blogId = readerPost.blogId, postId = readerPost.postId)

        assertThat(observers.navigation.last().peekContent()).isInstanceOf(ShowPostInWebView::class.java)
    }

    /* SHOW POST - FETCH ERROR HANDLING */
    @Test
    fun `given no network, when post is fetched, then no network message is shown`() = testWithoutLocalPost {
        whenever(readerFetchPostUseCase.fetchPost(readerPost.blogId, readerPost.postId, viewModel.isFeed))
            .thenReturn(FetchReaderPostState.Success)
        val observers = init()
        whenever(readerFetchPostUseCase.fetchPost(anyLong(), anyLong(), anyBoolean()))
            .thenReturn(Failed.NoNetwork)

        viewModel.onShowPost(blogId = readerPost.blogId, postId = readerPost.postId)

        assertThat(observers.uiStates.last()).isEqualTo(ErrorUiState(UiStringRes(R.string.no_network_message)))
    }

    @Test
    fun `given request failed, when post is fetched, then request failed message is shown`() = testWithoutLocalPost {
        whenever(readerFetchPostUseCase.fetchPost(readerPost.blogId, readerPost.postId, viewModel.isFeed))
            .thenReturn(FetchReaderPostState.Success)
        val observers = init()
        whenever(readerFetchPostUseCase.fetchPost(anyLong(), anyLong(), anyBoolean()))
            .thenReturn(Failed.RequestFailed)

        viewModel.onShowPost(blogId = readerPost.blogId, postId = readerPost.postId)

        assertThat(observers.uiStates.last()).isEqualTo(ErrorUiState(UiStringRes(R.string.reader_err_get_post_generic)))
    }

    @Test
    fun `given request already running, when post is fetched, then loading is kept and no error is shown`() =
        testWithoutLocalPost {
            whenever(readerFetchPostUseCase.fetchPost(readerPost.blogId, readerPost.postId, viewModel.isFeed))
                .thenReturn(FetchReaderPostState.Success)
            val observers = init()
            whenever(readerFetchPostUseCase.fetchPost(anyLong(), anyLong(), anyBoolean()))
                .thenReturn(AlreadyRunning)

            viewModel.onShowPost(blogId = readerPost.blogId, postId = readerPost.postId)

            // A sibling fetch is still in flight, so we stay on loading rather than showing
            // a (message-less) error that would blank the screen mid-load.
            assertThat(observers.uiStates.last()).isEqualTo(LoadingUiState)
        }

    @Test
    fun `given post not found, when post is fetched, then post not found message is shown`() = testWithoutLocalPost {
        whenever(readerFetchPostUseCase.fetchPost(readerPost.blogId, readerPost.postId, viewModel.isFeed))
            .thenReturn(FetchReaderPostState.Success)
        val observers = init()
        whenever(readerFetchPostUseCase.fetchPost(anyLong(), anyLong(), anyBoolean()))
            .thenReturn(Failed.PostNotFound)

        viewModel.onShowPost(blogId = readerPost.blogId, postId = readerPost.postId)

        assertThat(observers.uiStates.last())
            .isEqualTo(ErrorUiState(UiStringRes(R.string.reader_err_get_post_not_found)))
    }

    /* SHOW POST - LOAD ALWAYS TERMINATES (CMM-2254) */
    @Test
    fun `given cached post has no body, when show post is triggered, then loading state is shown`() = test {
        val bodylessPost = createDummyReaderPost(readerPost.postId).apply { text = null }
        whenever(readerGetPostUseCase.get(anyLong(), anyLong(), anyBoolean())).thenReturn(Pair(bodylessPost, false))
        val observers = init(showPost = false)

        viewModel.onShowPost(blogId = bodylessPost.blogId, postId = bodylessPost.postId)

        assertThat(observers.uiStates.first()).isEqualTo(LoadingUiState)
    }

    @Test
    fun `given cached post has no body and fetch fails, when show post is triggered, then error is shown`() = test {
        val bodylessPost = createDummyReaderPost(readerPost.postId).apply { text = null }
        whenever(readerGetPostUseCase.get(anyLong(), anyLong(), anyBoolean())).thenReturn(Pair(bodylessPost, false))
        whenever(readerFetchPostUseCase.fetchPost(anyLong(), anyLong(), anyBoolean()))
            .thenReturn(Failed.RequestFailed)
        val observers = init(showPost = false)

        viewModel.onShowPost(blogId = bodylessPost.blogId, postId = bodylessPost.postId)

        assertThat(observers.uiStates.last())
            .isEqualTo(ErrorUiState(UiStringRes(R.string.reader_err_get_post_generic)))
    }

    @Test
    fun `given fetch succeeds but post is still missing, when show post is triggered, then error is shown`() =
        testWithoutLocalPost {
            whenever(readerFetchPostUseCase.fetchPost(anyLong(), anyLong(), anyBoolean()))
                .thenReturn(FetchReaderPostState.Success)
            val observers = init(showPost = false)

            viewModel.onShowPost(blogId = readerPost.blogId, postId = readerPost.postId)

            assertThat(observers.uiStates.last())
                .isEqualTo(ErrorUiState(UiStringRes(R.string.reader_err_get_post_generic)))
        }

    @Test
    fun `given fetch succeeds but body is empty, when show post is triggered, then post is rendered`() = test {
        // A post can't be published without a title, and usually has a featured image too, so an
        // empty body still has a header, image and actions worth showing - not an error.
        val bodylessPost = createDummyReaderPost(readerPost.postId).apply { text = null }
        whenever(readerGetPostUseCase.get(anyLong(), anyLong(), anyBoolean())).thenReturn(Pair(bodylessPost, false))
        whenever(readerFetchPostUseCase.fetchPost(anyLong(), anyLong(), anyBoolean()))
            .thenReturn(FetchReaderPostState.Success)
        val observers = init(showPost = false)

        viewModel.onShowPost(blogId = bodylessPost.blogId, postId = bodylessPost.postId)

        assertThat(observers.uiStates.last()).isInstanceOf(ReaderPostDetailsUiState::class.java)
        assertThat(observers.uiStates.none { it is ErrorUiState }).isTrue
    }

    @Test
    fun `given excerpt-only post, when show post is triggered, then excerpt is rendered not an error`() = test {
        // A Jetpack site with "Show excerpt" on: ReaderPostRenderer renders the excerpt in place
        // of the body for these, so an empty body is normal and the post is still renderable.
        val excerptOnlyPost = createDummyReaderPost(readerPost.postId).apply {
            text = null
            isJetpack = true
            useExcerpt = true
            setExcerpt("<p>Dummy post excerpt</p>")
        }
        whenever(readerGetPostUseCase.get(anyLong(), anyLong(), anyBoolean()))
            .thenReturn(Pair(excerptOnlyPost, false))
        whenever(readerFetchPostUseCase.fetchPost(anyLong(), anyLong(), anyBoolean()))
            .thenReturn(FetchReaderPostState.Success)
        val observers = init(showPost = false)

        viewModel.onShowPost(blogId = excerptOnlyPost.blogId, postId = excerptOnlyPost.postId)

        assertThat(observers.uiStates.none { it is ErrorUiState }).isTrue
    }

    @Test
    fun `given rendered post and empty refetch, when show post is triggered, then content is kept`() = test {
        val bodylessPost = createDummyReaderPost(readerPost.postId).apply { text = null }
        whenever(readerGetPostUseCase.get(anyLong(), anyLong(), anyBoolean()))
            .thenReturn(Pair(readerPost, false))
            .thenReturn(Pair(bodylessPost, false))
        whenever(readerFetchPostUseCase.fetchPost(anyLong(), anyLong(), anyBoolean()))
            .thenReturn(FetchReaderPostState.Success)
        val observers = init(showPost = false)

        viewModel.onShowPost(blogId = readerPost.blogId, postId = readerPost.postId)

        assertThat(observers.uiStates.last()).isInstanceOf(ReaderPostDetailsUiState::class.java)
        assertThat(observers.uiStates.none { it is ErrorUiState }).isTrue
    }

    @Test
    fun `given the screen moved to another post, when a stale fetch fails, then no error is shown`() = test {
        // This screen is reused when navigating to a related post or back through the post
        // history, so a fetch can resolve long after its post left the screen - it waits up to
        // the fetch timeout. Its outcome must not be applied to the post now being shown.
        val stalePost = createDummyReaderPost(99).apply { text = null }
        val staleFetch = CompletableDeferred<FetchReaderPostState>()
        whenever(readerGetPostUseCase.get(anyLong(), anyLong(), anyBoolean()))
            .thenReturn(Pair(stalePost, false))
            .thenReturn(Pair(readerPost, false))
        whenever(readerFetchPostUseCase.fetchPost(eq(stalePost.blogId), eq(stalePost.postId), anyBoolean()))
            .doSuspendableAnswer { staleFetch.await() }
        whenever(readerFetchPostUseCase.fetchPost(eq(readerPost.blogId), eq(readerPost.postId), anyBoolean()))
            .thenReturn(FetchReaderPostState.Success)
        val observers = init(showPost = false)

        viewModel.onShowPost(blogId = stalePost.blogId, postId = stalePost.postId)
        viewModel.onShowPost(blogId = readerPost.blogId, postId = readerPost.postId)
        staleFetch.complete(FetchReaderPostState.Failed.RequestFailed)

        assertThat(observers.uiStates.none { it is ErrorUiState }).isTrue
        assertThat(observers.uiStates.last()).isInstanceOf(ReaderPostDetailsUiState::class.java)
    }

    @Test
    fun `given unauthorised, when post is fetched, then error ui is shown`() = testWithoutLocalPost {
        whenever(readerFetchPostUseCase.fetchPost(readerPost.blogId, readerPost.postId, viewModel.isFeed))
            .thenReturn(FetchReaderPostState.Success)
        val observers = init()
        whenever(readerFetchPostUseCase.fetchPost(anyLong(), anyLong(), anyBoolean()))
            .thenReturn(Failed.PostNotFound)

        viewModel.onShowPost(blogId = readerPost.blogId, postId = readerPost.postId)

        assertThat(observers.uiStates.last()).isInstanceOf(ErrorUiState::class.java)
    }

    @Test
    fun `given unauthorised with signin offer, when error ui shown, then sign in button is visible`() =
        testWithoutLocalPost {
            whenever(readerFetchPostUseCase.fetchPost(readerPost.blogId, readerPost.postId, viewModel.isFeed))
                .thenReturn(FetchReaderPostState.Success)
            val observers = init(offerSignIn = true)
            whenever(readerFetchPostUseCase.fetchPost(anyLong(), anyLong(), anyBoolean()))
                .thenReturn(Failed.NotAuthorised)

            viewModel.onShowPost(blogId = readerPost.blogId, postId = readerPost.postId)

            assertThat((observers.uiStates.last() as ErrorUiState).signInButtonVisibility).isEqualTo(true)
        }

    @Test
    fun `given unauthorised without signin offer, when error ui shown, then sign in button is not visible`() =
        testWithoutLocalPost {
            whenever(readerFetchPostUseCase.fetchPost(readerPost.blogId, readerPost.postId, viewModel.isFeed))
                .thenReturn(FetchReaderPostState.Success)
            val observers = init(offerSignIn = false)
            whenever(readerFetchPostUseCase.fetchPost(anyLong(), anyLong(), anyBoolean()))
                .thenReturn(Failed.NotAuthorised)

            viewModel.onShowPost(blogId = readerPost.blogId, postId = readerPost.postId)

            assertThat((observers.uiStates.last() as ErrorUiState).signInButtonVisibility).isEqualTo(false)
        }

    @Test
    fun `given unauthorised with no signin offer and no intercept uri, when error ui shown, then correct msg exists`() =
        testWithoutLocalPost {
            whenever(readerFetchPostUseCase.fetchPost(readerPost.blogId, readerPost.postId, viewModel.isFeed))
                .thenReturn(FetchReaderPostState.Success)
            val observers = init(offerSignIn = false, interceptedUrPresent = false)
            whenever(readerFetchPostUseCase.fetchPost(anyLong(), anyLong(), anyBoolean()))
                .thenReturn(Failed.NotAuthorised)

            viewModel.onShowPost(blogId = readerPost.blogId, postId = readerPost.postId)

            assertThat((observers.uiStates.last() as ErrorUiState).message)
                .isEqualTo(UiStringRes(R.string.reader_err_get_post_not_authorized))
        }

    @Test
    fun `given unauthorised with no signin offer and intercept uri, when error ui shown, then correct msg exists`() =
        testWithoutLocalPost {
            whenever(readerFetchPostUseCase.fetchPost(readerPost.blogId, readerPost.postId, viewModel.isFeed))
                .thenReturn(FetchReaderPostState.Success)
            val observers = init(offerSignIn = false, interceptedUrPresent = true)
            whenever(readerFetchPostUseCase.fetchPost(anyLong(), anyLong(), anyBoolean()))
                .thenReturn(Failed.NotAuthorised)

            viewModel.onShowPost(blogId = readerPost.blogId, postId = readerPost.postId)

            assertThat((observers.uiStates.last() as ErrorUiState).message)
                .isEqualTo(UiStringRes(R.string.reader_err_get_post_not_authorized_fallback))
        }

    @Test
    fun `given unauthorised with signin offer and no intercept uri, when error ui shown, then correct msg exists`() =
        testWithoutLocalPost {
            whenever(readerFetchPostUseCase.fetchPost(readerPost.blogId, readerPost.postId, viewModel.isFeed))
                .thenReturn(FetchReaderPostState.Success)
            val observers = init(offerSignIn = true, interceptedUrPresent = false)
            whenever(readerFetchPostUseCase.fetchPost(anyLong(), anyLong(), anyBoolean()))
                .thenReturn(Failed.NotAuthorised)

            viewModel.onShowPost(blogId = readerPost.blogId, postId = readerPost.postId)

            assertThat((observers.uiStates.last() as ErrorUiState).message)
                .isEqualTo(UiStringRes(R.string.reader_err_get_post_not_authorized_signin))
        }

    @Test
    fun `given unauthorised with signin offer and intercept uri, when error ui shown, then correct msg exists`() =
        testWithoutLocalPost {
            whenever(readerFetchPostUseCase.fetchPost(readerPost.blogId, readerPost.postId, viewModel.isFeed))
                .thenReturn(FetchReaderPostState.Success)
            val observers = init(offerSignIn = true, interceptedUrPresent = true)
            whenever(readerFetchPostUseCase.fetchPost(anyLong(), anyLong(), anyBoolean()))
                .thenReturn(Failed.NotAuthorised)

            viewModel.onShowPost(blogId = readerPost.blogId, postId = readerPost.postId)

            assertThat((observers.uiStates.last() as ErrorUiState).message)
                .isEqualTo(UiStringRes(R.string.reader_err_get_post_not_authorized_signin_fallback))
        }

    @Test
    fun `given unauthorised with intercept uri, when error ui shown, then open in browser button is visible`() =
        testWithoutLocalPost {
            whenever(readerFetchPostUseCase.fetchPost(readerPost.blogId, readerPost.postId, viewModel.isFeed))
                .thenReturn(FetchReaderPostState.Success)
            val observers = init(offerSignIn = false, interceptedUrPresent = true)
            whenever(readerFetchPostUseCase.fetchPost(anyLong(), anyLong(), anyBoolean()))
                .thenReturn(Failed.NotAuthorised)

            viewModel.onShowPost(blogId = readerPost.blogId, postId = readerPost.postId)

            assertThat((observers.uiStates.last() as ErrorUiState).openInBrowserButtonVisibility).isTrue
        }

    @Test
    fun `given unauthorised without intercept uri, when error ui shown, then open in browser button is not visible`() =
        testWithoutLocalPost {
            whenever(readerFetchPostUseCase.fetchPost(readerPost.blogId, readerPost.postId, viewModel.isFeed))
                .thenReturn(FetchReaderPostState.Success)
            val observers = init(offerSignIn = false, interceptedUrPresent = false)
            whenever(readerFetchPostUseCase.fetchPost(anyLong(), anyLong(), anyBoolean()))
                .thenReturn(Failed.NotAuthorised)

            viewModel.onShowPost(blogId = readerPost.blogId, postId = readerPost.postId)

            assertThat((observers.uiStates.last() as ErrorUiState).openInBrowserButtonVisibility).isFalse
        }

    /* UPDATE POST */
    @Test
    fun `when post is updated, then ui is updated`() = test {
        val uiStates = init().uiStates

        viewModel.onUpdatePost(readerPost)

        assertThat(uiStates.filterIsInstance<ReaderPostDetailsUiState>().size).isEqualTo(2)
    }

    /* TAG CLICKED */
    @Test
    fun `when tag item is clicked, then tag navigation event is emitted`() = test {
        val observers = init()

        viewModel.onTagItemClicked("tag")

        val navigationEvent = observers.navigation.last().peekContent()
        assertThat(navigationEvent).isInstanceOf(ShowPostsByTag::class.java)
        assertThat((navigationEvent as ShowPostsByTag).tag.tagSlug).isEqualTo("tag")
    }

    /* READER POST FEATURED IMAGE */
    @Test
    fun `when featured image is clicked, then media preview is shown`() = test {
        val observers = init()

        viewModel.onFeaturedImageClicked(blogId = readerPost.blogId, featuredImageUrl = readerPost.featuredImage)

        assertThat(observers.navigation.last().peekContent()).isInstanceOf(ShowMediaPreview::class.java)
    }

    @Test
    fun `when media preview is requested, then correct media from selected post's site is previewed`() = test {
        val observers = init()

        viewModel.onFeaturedImageClicked(blogId = readerPost.blogId, featuredImageUrl = readerPost.featuredImage)

        assertThat(observers.navigation.last().peekContent() as ShowMediaPreview).isEqualTo(
            ShowMediaPreview(site = site, featuredImage = readerPost.featuredImage)
        )
    }

    /* MORE MENU */
    @Test
    fun `when more button is clicked, then more menu is shown`() = test {
        val uiState = (init().uiStates.last() as ReaderPostDetailsUiState)

        viewModel.onMoreButtonClicked()

        assertThat(uiState.moreMenuItems).isNotNull
    }

    @Test
    fun `when user dismisses the menu, then more menu is not shown`() = test {
        val uiStates = init().uiStates

        viewModel.onMoreMenuDismissed()

        assertThat((uiStates.last() as ReaderPostDetailsUiState).moreMenuItems).isNull()
    }

    @Test
    fun `when more menu list item is clicked, then corresponding action is invoked`() = test {
        init().uiStates

        viewModel.onMoreMenuItemClicked(FOLLOW)

        verify(readerPostCardActionsHandler).onAction(
            eq(readerPost),
            eq(FOLLOW),
            eq(false),
            anyString()
        )
    }

    /* HEADER */
    @Test
    fun `when tag is clicked, then posts for tag are shown`() = test {
        val observers = init()
        // trigger mapping and header action callback capture
        val _ = observers.uiStates.last() as ReaderPostDetailsUiState

        capturedOnHeaderAction.invoke(ReaderPostDetailsHeaderAction.TagItemClicked("t"))

        assertThat(observers.navigation.last().peekContent()).isInstanceOf(ShowPostsByTag::class.java)
    }

    @Test
    fun `when header blog section is clicked, then selected blog's header click action is invoked`() = test {
        // trigger mapping and header action callback capture
        val _ = init().uiStates.last() as ReaderPostDetailsUiState

        capturedOnHeaderAction.invoke(ReaderPostDetailsHeaderAction.BlogSectionClicked)

        verify(readerPostCardActionsHandler).handleHeaderClicked(
            eq(readerPost.blogId),
            eq(readerPost.feedId),
            eq(readerPost.isFollowedByCurrentUser)
        )
    }

    @Test
    fun `when header follow button is clicked, then follow action is invoked`() = test {
        // trigger mapping and header action callback capture
        val _ = init().uiStates.last() as ReaderPostDetailsUiState

        capturedOnHeaderAction.invoke(ReaderPostDetailsHeaderAction.FollowClicked)

        verify(readerPostCardActionsHandler).onAction(
            eq(readerPost),
            eq(FOLLOW),
            eq(false),
            anyString()
        )
    }

    /* EXCERPT FOOTER */
    @Test
    fun `when visit excerpt link is clicked, then post blog url is opened`() = test {
        val observers = init()

        viewModel.onVisitPostExcerptFooterClicked(postLink = readerPost.url)

        assertThat(observers.navigation.last().peekContent()).isEqualTo(OpenUrl(url = readerPost.url))
    }

    /* RELATED POSTS */
    @Test
    fun `given local related posts fetch succeeds, when related posts are requested, then local related posts shown`() =
        test {
            val localRelatedPostsUiState = createDummyRelatedPostsUiState(isGlobal = false)
            whenever(
                postDetailsUiStateBuilder.mapRelatedPostsToUiState(
                    sourcePost = eq(readerPost),
                    relatedPosts = eq(relatedPosts),
                    isGlobal = eq(false),
                    onItemClicked = any()
                )
            ).thenReturn(localRelatedPostsUiState)
            whenever(readerFetchRelatedPostsUseCase.fetchRelatedPosts(readerPost))
                .thenReturn(
                    FetchRelatedPostsState.Success(
                        localRelatedPosts = relatedPosts,
                        globalRelatedPosts = ReaderSimplePostList()
                    )
                )
            val uiStates = init().uiStates

            viewModel.onRelatedPostsRequested(readerPost)

            val uiState = (uiStates.last() as ReaderPostDetailsUiState)
            assertThat(uiState.localRelatedPosts).isEqualTo(localRelatedPostsUiState)
        }

    @Test
    fun `given related posts are shown, when the same post is re-rendered, then its related posts are kept`() =
        test {
            whenever(readerFetchRelatedPostsUseCase.fetchRelatedPosts(readerPost))
                .thenReturn(
                    FetchRelatedPostsState.Success(
                        localRelatedPosts = relatedPosts,
                        globalRelatedPosts = relatedPosts
                    )
                )
            val uiStates = init().uiStates
            viewModel.onRelatedPostsRequested(readerPost)
            val shownState = uiStates.last() as ReaderPostDetailsUiState

            viewModel.onUpdatePost(readerPost)

            val uiState = uiStates.last() as ReaderPostDetailsUiState
            assertThat(uiState.localRelatedPosts).isEqualTo(shownState.localRelatedPosts).isNotNull
            assertThat(uiState.globalRelatedPosts).isEqualTo(shownState.globalRelatedPosts).isNotNull
        }

    @Test
    fun `given global related posts fetch succeeds, when related posts requested, then global related posts shown`() =
        test {
            val globalRelatedPostsUiState = createDummyRelatedPostsUiState(isGlobal = false)
            whenever(
                postDetailsUiStateBuilder.mapRelatedPostsToUiState(
                    sourcePost = eq(readerPost),
                    relatedPosts = eq(relatedPosts),
                    isGlobal = eq(true),
                    onItemClicked = any()
                )
            ).thenReturn(globalRelatedPostsUiState)
            whenever(readerFetchRelatedPostsUseCase.fetchRelatedPosts(readerPost))
                .thenReturn(
                    FetchRelatedPostsState.Success(
                        localRelatedPosts = ReaderSimplePostList(),
                        globalRelatedPosts = relatedPosts
                    )
                )
            val uiStates = init().uiStates

            viewModel.onRelatedPostsRequested(readerPost)

            val uiState = (uiStates.last() as ReaderPostDetailsUiState)
            assertThat(uiState.globalRelatedPosts).isEqualTo(globalRelatedPostsUiState)
        }

    @Test
    fun `given related posts fetch fails, when related posts are requested, then related posts are not shown`() =
        test {
            whenever(readerFetchRelatedPostsUseCase.fetchRelatedPosts(readerPost))
                .thenReturn(FetchRelatedPostsState.Failed.RequestFailed)
            val uiStates = init().uiStates

            viewModel.onRelatedPostsRequested(readerPost)

            val uiState = (uiStates.last() as ReaderPostDetailsUiState)
            with(uiState) {
                assertThat(localRelatedPosts).isNull()
                assertThat(globalRelatedPosts).isNull()
            }
        }

    @Test
    fun `given no network, when related posts are requested, then related posts are not shown`() =
        test {
            whenever(readerFetchRelatedPostsUseCase.fetchRelatedPosts(readerPost))
                .thenReturn(FetchRelatedPostsState.Failed.NoNetwork)
            val uiStates = init().uiStates

            viewModel.onRelatedPostsRequested(readerPost)

            val uiState = (uiStates.last() as ReaderPostDetailsUiState)
            with(uiState) {
                assertThat(localRelatedPosts).isNull()
                assertThat(globalRelatedPosts).isNull()
            }
        }

    @Test
    fun `given related posts fetch in progress, when related posts are requested, then related posts are not shown`() =
        test {
            whenever(readerFetchRelatedPostsUseCase.fetchRelatedPosts(readerPost))
                .thenReturn(FetchRelatedPostsState.AlreadyRunning)
            val uiStates = init().uiStates

            viewModel.onRelatedPostsRequested(readerPost)

            val uiState = (uiStates.last() as ReaderPostDetailsUiState)
            with(uiState) {
                assertThat(localRelatedPosts).isNull()
                assertThat(globalRelatedPosts).isNull()
            }
        }

    @Test
    fun `given wp com post, when related posts are requested, then related posts are fetched`() =
        test {
            whenever(readerFetchRelatedPostsUseCase.fetchRelatedPosts(readerPost))
                .thenReturn(FetchRelatedPostsState.Success(ReaderSimplePostList(), ReaderSimplePostList()))

            viewModel.onRelatedPostsRequested(readerPost)

            verify(readerFetchRelatedPostsUseCase).fetchRelatedPosts(readerPost)
        }

    @Test
    fun `given non wp com post, when related posts are requested, then related posts are not fetched`() =
        test {
            val nonWpComPost = createDummyReaderPost(id = 1, isWpComPost = false)

            viewModel.onRelatedPostsRequested(nonWpComPost)

            verify(readerFetchRelatedPostsUseCase, times(0)).fetchRelatedPosts(readerPost)
        }

    @Test
    fun `when related post is clicked from non related post details screen, then related post details screen shown`() =
        test {
            whenever(readerFetchRelatedPostsUseCase.fetchRelatedPosts(readerPost))
                .thenReturn(
                    FetchRelatedPostsState.Success(
                        localRelatedPosts = ReaderSimplePostList(),
                        globalRelatedPosts = relatedPosts
                    )
                )
            val observers = init(isRelatedPost = false)

            viewModel.onRelatedPostsRequested(readerPost)
            val uiState = (observers.uiStates.last() as ReaderPostDetailsUiState)
            val relatedPost = uiState.globalRelatedPosts?.cards?.first()
            relatedPost?.onItemClicked?.invoke(relatedPost.postId, relatedPost.blogId, relatedPost.isGlobal)

            assertThat(observers.navigation.last().peekContent()).isInstanceOf(ShowRelatedPostDetails::class.java)
        }

    @Test
    fun `when related post is clicked from related post screen, then related post replaced with history`() =
        test {
            whenever(readerFetchRelatedPostsUseCase.fetchRelatedPosts(readerPost))
                .thenReturn(
                    FetchRelatedPostsState.Success(
                        localRelatedPosts = ReaderSimplePostList(),
                        globalRelatedPosts = relatedPosts
                    )
                )
            val observers = init(isRelatedPost = true)

            viewModel.onRelatedPostsRequested(readerPost)
            val uiState = (observers.uiStates.last() as ReaderPostDetailsUiState)
            val relatedPost = uiState.globalRelatedPosts?.cards?.first()
            relatedPost?.onItemClicked?.invoke(relatedPost.postId, relatedPost.blogId, relatedPost.isGlobal)

            assertThat(observers.navigation.last().peekContent())
                .isInstanceOf(ReplaceRelatedPostDetailsWithHistory::class.java)
        }

    /* FOOTER */
    @Test
    fun `when like button is clicked, then like action is invoked`() = test {
        val uiState = (init().uiStates.last() as ReaderPostDetailsUiState)

        uiState.actions.likeAction.onClicked!!.invoke(readerPost.postId, 200, LIKE)

        verify(readerPostCardActionsHandler).onAction(
            eq(readerPost),
            eq(LIKE),
            eq(false),
            anyString()
        )
    }

    @Test
    fun `when comments button is clicked, then comments action is invoked`() = test {
        val uiState = (init().uiStates.last() as ReaderPostDetailsUiState)

        uiState.actions.commentsAction.onClicked!!.invoke(readerPost.postId, 200, COMMENTS)

        verify(readerPostCardActionsHandler).onAction(
            eq(readerPost),
            eq(COMMENTS),
            eq(false),
            anyString()
        )
    }

    @Test
    fun `when reblog button is clicked, then reblog action is invoked`() = test {
        val uiState = (init().uiStates.last() as ReaderPostDetailsUiState)

        uiState.actions.commentsAction.onClicked!!.invoke(readerPost.postId, 200, REBLOG)

        verify(readerPostCardActionsHandler).onAction(
            eq(readerPost),
            eq(REBLOG),
            eq(false),
            anyString()
        )
    }

    @Test
    fun `when site is picked for reblog action, then editor is opened for reblog`() {
        val navigaitonObserver = init().navigation
        fakeNavigationFeed.value = Event(ShowSitePickerForResult(mock(), mock(), mock()))

        viewModel.onReblogSiteSelected(1)

        assertThat(navigaitonObserver.last().peekContent()).isInstanceOf(OpenEditorForReblog::class.java)
    }

    @Test
    fun `when bookmark button is clicked, then bookmark action is invoked`() = test {
        val uiState = (init().uiStates.last() as ReaderPostDetailsUiState)

        uiState.actions.commentsAction.onClicked!!.invoke(readerPost.postId, 200, BOOKMARK)

        verify(readerPostCardActionsHandler).onAction(
            eq(readerPost),
            eq(BOOKMARK),
            eq(false),
            anyString()
        )
    }

    @Test
    fun `likes for post are refreshed on request`() = test {
        val likesState = getGetLikesState(TEST_CONFIG_1) as LikesData
        whenever(accountStore.account).thenReturn(AccountModel().apply { userId = -1 })

        getLikesState.value = likesState
        init()

        viewModel.onRefreshLikersData(viewModel.post!!)
        verify(
            getLikesHandler,
            times(1)
        ).handleGetLikesForPost(anyOrNull(), anyBoolean(), anyInt())
    }

    @Test
    fun `user avatar is added as last on like action`() = test {
        val likesState = (getGetLikesState(TEST_CONFIG_1) as LikesData)
        whenever(accountStore.account).thenReturn(AccountModel().apply {
            userId = -1
            avatarUrl = "https://avatar.url.example/image.jpg"
        })
        whenever(engagementUtils.likesToTrainOfFaces(likesCaptor.capture())).thenReturn(listOf())

        getLikesState.value = likesState
        val post = ReaderPost().apply {
            isExternal = false
            isLikedByCurrentUser = true
        }
        viewModel.post = post
        init(showPost = false)

        viewModel.onRefreshLikersData(post, true)

        verify(
            getLikesHandler,
            times(0)
        ).handleGetLikesForPost(anyOrNull(), anyBoolean(), anyInt())

        val listOfFaces = likesCaptor.lastValue
        assertThat(listOfFaces.size).isEqualTo(ReaderPostDetailViewModel.MAX_NUM_LIKES_FACES_WITH_SELF)
        assertThat(listOfFaces.last().likerAvatarUrl).isEqualTo(accountStore.account.avatarUrl)
    }

    @Test
    fun `ui state show likers faces when data available`() {
        val likesState = getGetLikesState(TEST_CONFIG_1) as LikesData
        val likers = MutableList(5) { mock<AvatarItem>() }
        val testTextString = "10 likes"

        getLikesState.value = likesState
        whenever(accountStore.account).thenReturn(AccountModel().apply { userId = -1 })
        whenever(engagementUtils.likesToTrainOfFaces(anyList())).thenReturn(likers)
        whenever(htmlMessageUtils.getHtmlMessageFromStringFormatResId(anyInt(), anyInt())).thenReturn(testTextString)
        val post = mock<ReaderPost>()
        whenever(post.isWP).thenReturn(true)
        viewModel.post = post
        val likeObserver = init().likesUiState

        getLikesState.value = likesState

        assertThat(likeObserver).isNotEmpty
        with(likeObserver.first()) {
            assertThat(engageItemsList).isEqualTo(
                likers + TrailingLabelTextItem(
                    UiStringText(
                        testTextString
                    ),
                    R.attr.wpColorOnSurfaceMedium
                )
            )
            assertThat(showEmptyState).isFalse
            assertThat(emptyStateTitle).isNull()
        }
    }

    @Test
    fun `ui state shows empty state on failure and no cached data`() {
        val likesState = getGetLikesState(TEST_CONFIG_5) as Failure
        val likers = listOf<TrainOfAvatarsItem>()

        getLikesState.value = likesState
        val post = mock<ReaderPost>()
        whenever(post.isWP).thenReturn(true)
        viewModel.post = post
        val likeObserver = init().likesUiState

        getLikesState.value = likesState

        assertThat(likeObserver).isNotEmpty
        with(likeObserver.first()) {
            assertThat(engageItemsList).isEqualTo(likers)
            assertThat(showEmptyState).isTrue
            assertThat(emptyStateTitle is UiStringRes).isTrue
        }
    }

    @Test
    fun `likers list is shown when like faces are clicked`() {
        val post = mock<ReaderPost>()
        viewModel.post = post

        val navigation = init().navigation

        viewModel.onLikesClicked()

        assertThat(navigation.last().peekContent()).isInstanceOf(ShowEngagedPeopleList::class.java)
    }

    @Test
    fun `navigating back from comments updates data in snippet and bottom bar`() {
        val commentSnippetUiStates = init().commentSnippetUiState

        val modifiedPost = createDummyReaderPost(readerPost.postId)
        modifiedPost.numReplies = 10
        whenever(
            readerPostTableWrapper.getBlogPost(
                anyOrNull(),
                anyOrNull(),
                anyOrNull()
            )
        ).thenReturn(modifiedPost)

        whenever(
            postDetailsUiStateBuilder.buildCommentSnippetUiState(
                anyOrNull(),
                anyOrNull(),
                anyOrNull()
            )
        ).thenAnswer {
            createDummyCommentSnippetUiState(10)
        }

        viewModel.onUserNavigateFromComments()

        assertThat(viewModel.post?.numReplies).isEqualTo(10)

        assertThat(commentSnippetUiStates).isNotEmpty
        with(commentSnippetUiStates.last()) {
            assertThat(commentsNumber).isEqualTo(10)
        }
    }

    @Test
    fun `onRefreshCommentsData does not fetch the comment snippet for external posts`() = test {
        val externalPost = createDummyReaderPost(1, isWpComPost = false)
        whenever(
            readerPostTableWrapper.getBlogPost(
                anyOrNull(),
                anyOrNull(),
                anyOrNull()
            )
        ).thenReturn(externalPost)

        viewModel.onRefreshCommentsData(1, 1)

        verify(readerCommentRepository, never()).fetchCommentsForSnippet(any(), any())
    }

    /* REFRESH POST */
    @Test
    fun `given no post, when the post is refreshed, then nothing is fetched`() = test {
        val refreshed = mutableListOf<PostRefreshed>()
        viewModel.postRefreshed.observeForever { refreshed.add(it.peekContent()) }

        viewModel.onRefreshPost()

        verify(readerPostRepository, never()).refreshPost(any())
        assertThat(refreshed).containsExactly(PostRefreshed(post = null, hasNewBody = false))
    }

    @Test
    fun `given the server has a new body, when the post is refreshed, then the stored post replaces it`() = test {
        val post = createDummyReaderPost(1)
        val storedPost = createDummyReaderPost(1).apply { text = "<p>Edited</p>" }
        viewModel.post = post
        whenever(readerPostRepository.refreshPost(post)).thenReturn(UpdateResult.CHANGED)
        whenever(readerPostTableWrapper.getBlogPost(post.blogId, post.postId, false)).thenReturn(storedPost)
        val refreshed = mutableListOf<PostRefreshed>()
        viewModel.postRefreshed.observeForever { refreshed.add(it.peekContent()) }

        viewModel.onRefreshPost()

        assertThat(viewModel.post).isSameAs(storedPost)
        assertThat(refreshed).containsExactly(PostRefreshed(post = storedPost, hasNewBody = true))
    }

    @Test
    fun `given another post is shown by the time a refresh returns, when it returns, then it's dropped`() = test {
        val post = createDummyReaderPost(1)
        val relatedPost = createDummyReaderPost(2)
        viewModel.post = post
        whenever(readerPostRepository.refreshPost(post)).doSuspendableAnswer {
            viewModel.post = relatedPost
            UpdateResult.CHANGED
        }
        val refreshed = mutableListOf<PostRefreshed>()
        viewModel.postRefreshed.observeForever { refreshed.add(it.peekContent()) }

        viewModel.onRefreshPost()

        assertThat(viewModel.post).isSameAs(relatedPost)
        assertThat(refreshed).containsExactly(PostRefreshed(post = null, hasNewBody = false))
    }

    @Test
    fun `given the post is unchanged, when the post is refreshed, then the post stays and has no new body`() = test {
        val post = createDummyReaderPost(1)
        viewModel.post = post
        whenever(readerPostRepository.refreshPost(post)).thenReturn(UpdateResult.UNCHANGED)
        val refreshed = mutableListOf<PostRefreshed>()
        viewModel.postRefreshed.observeForever { refreshed.add(it.peekContent()) }

        viewModel.onRefreshPost()

        assertThat(viewModel.post).isSameAs(post)
        assertThat(refreshed).containsExactly(PostRefreshed(post = post, hasNewBody = false))
    }

    @Test
    fun `given a refresh is running, when another starts, then only the newer one reports back`() = test {
        val post = createDummyReaderPost(1)
        val relatedPost = createDummyReaderPost(2)
        viewModel.post = post
        whenever(readerPostRepository.refreshPost(post)).doSuspendableAnswer { awaitCancellation() }
        whenever(readerPostRepository.refreshPost(relatedPost)).thenReturn(UpdateResult.UNCHANGED)
        val refreshed = mutableListOf<PostRefreshed>()
        viewModel.postRefreshed.observeForever { refreshed.add(it.peekContent()) }

        viewModel.onRefreshPost()
        viewModel.post = relatedPost
        viewModel.onRefreshPost()

        assertThat(refreshed).containsExactly(PostRefreshed(post = relatedPost))
    }

    @Test
    fun `onArticleTextCopied tracks the reader_article_text_copied event`() {
        viewModel.onArticleTextCopied()
        verify(readerTracker).track(AnalyticsTracker.Stat.READER_ARTICLE_TEXT_COPIED)
    }

    @Test
    fun `onArticleTextHighlighted tracks the reader_article_text_highlighted event`() {
        viewModel.onArticleTextHighlighted()
        verify(readerTracker).track(AnalyticsTracker.Stat.READER_ARTICLE_TEXT_HIGHLIGHTED)
    }

    /* FOLLOW BUTTON LOADING STATE */
    @Test
    fun `when follow status changes and is not final, isFollowActionRunning is true`() = test {
        // Arrange
        val observers = init()

        // Act
        fakePostFollowStatusChangedFeed.value = FollowStatusChanged(
            blogId = readerPost.blogId,
            feedId = readerPost.feedId,
            following = true,
            isChangeFinal = false
        )

        // Assert
        val uiState = observers.uiStates.last() as ReaderPostDetailsUiState
        assertThat(uiState.headerUiState.followButtonUiState.isFollowActionRunning).isTrue
    }

    @Test
    fun `when follow status changes and is final, isFollowActionRunning is false`() = test {
        // Arrange
        val observers = init()

        // Act
        fakePostFollowStatusChangedFeed.value = FollowStatusChanged(
            blogId = readerPost.blogId,
            feedId = readerPost.feedId,
            following = true,
            isChangeFinal = true
        )

        // Assert
        val uiState = observers.uiStates.last() as ReaderPostDetailsUiState
        assertThat(uiState.headerUiState.followButtonUiState.isFollowActionRunning).isFalse
    }

    @Test
    fun `when post updates during follow action, isFollowActionRunning state is preserved`() = test {
        // Arrange
        val observers = init()

        // Simulate follow action starting (not final)
        fakePostFollowStatusChangedFeed.value = FollowStatusChanged(
            blogId = readerPost.blogId,
            feedId = readerPost.feedId,
            following = true,
            isChangeFinal = false
        )

        // Act - simulate post update while follow action is running
        viewModel.onUpdatePost(readerPost)

        // Assert - the running state should be preserved
        val uiState = observers.uiStates.last() as ReaderPostDetailsUiState
        assertThat(uiState.headerUiState.followButtonUiState.isFollowActionRunning).isTrue
    }

    @Test
    fun `when follow action completes, isFollowActionRunning becomes false`() = test {
        // Arrange
        val observers = init()

        // Simulate follow action starting (not final)
        fakePostFollowStatusChangedFeed.value = FollowStatusChanged(
            blogId = readerPost.blogId,
            feedId = readerPost.feedId,
            following = true,
            isChangeFinal = false
        )

        // Act - complete the follow action
        fakePostFollowStatusChangedFeed.value = FollowStatusChanged(
            blogId = readerPost.blogId,
            feedId = readerPost.feedId,
            following = true,
            isChangeFinal = true
        )

        // Assert
        val uiState = observers.uiStates.last() as ReaderPostDetailsUiState
        assertThat(uiState.headerUiState.followButtonUiState.isFollowActionRunning).isFalse
    }

    /* FOLLOW STATE REFRESH */
    @Test
    fun `refreshFollowState moves the follow button to the stored subscription`() = test {
        // Arrange - the subscription was made elsewhere, so the button still shows the state it was built with
        val observers = init()
        stubStoredSubscription(isFollowed = true)

        // Act
        viewModel.refreshFollowState()

        // Assert
        val uiState = observers.uiStates.last() as ReaderPostDetailsUiState
        assertThat(uiState.headerUiState.followButtonUiState.isFollowed).isTrue
        assertThat(uiState.headerUiState.followButtonUiState.isFollowActionRunning).isFalse
    }

    @Test
    fun `refreshFollowState moves the follow button off a subscription that was removed`() = test {
        // Arrange - the header shows a subscription, which has since been removed somewhere else
        val observers = init()
        fakePostFollowStatusChangedFeed.value = FollowStatusChanged(
            blogId = readerPost.blogId,
            feedId = readerPost.feedId,
            following = true,
            isChangeFinal = true
        )
        stubStoredSubscription(isFollowed = false)

        // Act
        viewModel.refreshFollowState()

        // Assert
        val uiState = observers.uiStates.last() as ReaderPostDetailsUiState
        assertThat(uiState.headerUiState.followButtonUiState.isFollowed).isFalse
        assertThat(uiState.headerUiState.followButtonUiState.isFollowActionRunning).isFalse
    }

    @Test
    fun `refreshFollowState does not emit when the stored subscription is already shown`() = test {
        // Arrange - the stored post agrees with the button the header was built with
        val observers = init()
        stubStoredSubscription(isFollowed = false)
        val emittedStates = observers.uiStates.size

        // Act
        viewModel.refreshFollowState()

        // Assert
        assertThat(observers.uiStates).hasSize(emittedStates)
    }

    @Test
    fun `refreshFollowState leaves a running follow action alone`() = test {
        // Arrange - a subscribe of this screen's own is in flight, and the Reader does not hold it yet
        val observers = init()
        fakePostFollowStatusChangedFeed.value = FollowStatusChanged(
            blogId = readerPost.blogId,
            feedId = readerPost.feedId,
            following = true,
            isChangeFinal = false
        )

        // Act
        viewModel.refreshFollowState()

        // Assert - the stored subscription is not even read, so the in-flight state stands
        verify(readerBlogTableWrapper, never()).isSiteFollowed(any(), any())
        val uiState = observers.uiStates.last() as ReaderPostDetailsUiState
        assertThat(uiState.headerUiState.followButtonUiState.isFollowed).isTrue
        assertThat(uiState.headerUiState.followButtonUiState.isFollowActionRunning).isTrue
    }

    /**
     * Stubs the subscription [ReaderPostDetailViewModel.refreshFollowState] reads. The blog and feed are the
     * post's own and are given exactly, so asking for any other pair -- the one the tap would not read -- answers
     * false and fails a test that expects a subscription, rather than passing on a wildcard.
     */
    private fun stubStoredSubscription(isFollowed: Boolean) {
        whenever(readerBlogTableWrapper.isSiteFollowed(readerPost.blogId, readerPost.feedId))
            .thenReturn(isFollowed)
    }

    private fun testWithoutLocalPost(block: suspend CoroutineScope.() -> Unit) {
        test {
            whenever(readerGetPostUseCase.get(any(), any(), any())).thenReturn(Pair(null, false))
            block()
        }
    }

    private fun createDummyReaderPost(id: Long, isWpComPost: Boolean = true): ReaderPost =
        ReaderPost().apply {
            this.postId = id
            this.blogId = id * 100
            this.feedId = id * 1000
            this.title = "DummyPost"
            this.text = "<p>Dummy post content</p>"
            this.featuredImage = "/featured_image/$id/url"
            this.isExternal = !isWpComPost
            this.numReplies = 1
        }

    private fun createDummyReaderPostCommentSnippetList(): ReaderCommentList =
        ReaderCommentList().apply {
            val comment = ReaderComment()
            comment.commentId = 3

            add(comment)
        }

    @Suppress("LongParameterList")
    private fun createDummyReaderPostDetailsUiState(
        post: ReaderPost,
        onButtonClicked: (Long, Long, ReaderPostCardActionType) -> Unit,
    ): ReaderPostDetailsUiState {
        return ReaderPostDetailsUiState(
            postId = post.postId,
            blogId = post.blogId,
            headerUiState = ReaderPostDetailsHeaderUiState(
                title = UiStringText(post.title),
                authorName = post.authorName,
                tagItems = listOf(TagUiState("", "", false, mock())),
                blogSectionUiState = ReaderBlogSectionUiState(
                    postId = post.postId,
                    blogId = post.blogId,
                    dateLine = "",
                    blogName = mock(),
                    blogUrl = "",
                    avatarOrBlavatarUrl = "",
                    authorAvatarUrl = "",
                    isAuthorAvatarVisible = false,
                    blavatarType = BLAVATAR_CIRCULAR,
                    blogSectionClickData = ReaderBlogSectionClickData(mock(), 0)
                ),
                followButtonUiState = FollowButtonUiState(
                    onFollowButtonClicked = mock(),
                    isFollowed = false,
                    isVisible = true
                ),
            ),
            excerptFooterUiState = mock(),
            moreMenuItems = mock(),
            actions = ReaderPostActions(
                bookmarkAction = PrimaryAction(true, onClicked = onButtonClicked, type = BOOKMARK),
                likeAction = PrimaryAction(true, onClicked = onButtonClicked, type = LIKE),
                reblogAction = PrimaryAction(true, onClicked = onButtonClicked, type = REBLOG),
                commentsAction = PrimaryAction(true, onClicked = onButtonClicked, type = COMMENTS)
            )
        )
    }

    private fun createDummyRelatedPostsUiState(
        isGlobal: Boolean,
        onRelatedPostItemClicked: ((Long, Long, Boolean) -> Unit)? = null
    ) = RelatedPostsUiState(
        cards = relatedPosts.map {
            ReaderRelatedPostUiState(
                postId = it.postId,
                blogId = it.siteId,
                isGlobal = isGlobal,
                title = UiStringText(""),
                excerpt = UiStringText(""),
                featuredImageUrl = "",
                featuredImageVisibility = false,
                featuredImageCornerRadius = UIDimenRes(R.dimen.reader_featured_image_corner_radius),
                onItemClicked = onRelatedPostItemClicked ?: mock()
            )
        },
        isGlobal = isGlobal,
        headerLabel = UiStringText(""),
        railcarJsonStrings = emptyList()
    )

    private fun createDummyCommentSnippetUiState(numberOfComments: Int = 1) = CommentSnippetUiState(
        commentsNumber = numberOfComments,
        showFollowConversation = true,
        emptyList()
    )

    private fun init(
        showPost: Boolean = true,
        isRelatedPost: Boolean = false,
        isFeed: Boolean = false,
        offerSignIn: Boolean = false,
        interceptedUrPresent: Boolean = false
    ): Observers {
        val uiStates = mutableListOf<UiState>()
        viewModel.uiState.observeForever {
            uiStates.add(it)
        }
        val navigation = mutableListOf<Event<ReaderNavigationEvents>>()
        viewModel.navigationEvents.observeForever {
            navigation.add(it)
        }
        val msgs = mutableListOf<Event<SnackbarMessageHolder>>()
        viewModel.snackbarEvents.observeForever {
            msgs.add(it)
        }
        val likesUiStates = mutableListOf<TrainOfFacesUiState>()
        viewModel.likesUiState.observeForever {
            likesUiStates.add(it)
        }

        val commentSnippetUiStates = mutableListOf<CommentSnippetUiState>()
        viewModel.commentSnippetState.observeForever {
            commentSnippetUiStates.add(it)
        }

        val interceptedUri = INTERCEPTED_URI.takeIf { interceptedUrPresent }

        if (offerSignIn) {
            whenever(wpUrlUtilsWrapper.isWordPressCom(interceptedUri)).thenReturn(true)
            whenever(accountStore.hasAccessToken()).thenReturn(false)
        } else {
            whenever(wpUrlUtilsWrapper.isWordPressCom(interceptedUri)).thenReturn(false)
        }

        viewModel.start(isRelatedPost = isRelatedPost, isFeed = isFeed, interceptedUri = interceptedUri)

        if (showPost) {
            viewModel.onShowPost(blogId = readerPost.blogId, postId = readerPost.postId)
        }

        return Observers(
            uiStates,
            navigation,
            msgs,
            likesUiStates,
            commentSnippetUiStates
        )
    }

    private data class Observers(
        val uiStates: List<UiState>,
        val navigation: List<Event<ReaderNavigationEvents>>,
        val snackbarMsgs: List<Event<SnackbarMessageHolder>>,
        val likesUiState: List<TrainOfFacesUiState>,
        val commentSnippetUiState: List<CommentSnippetUiState>
    )
}
