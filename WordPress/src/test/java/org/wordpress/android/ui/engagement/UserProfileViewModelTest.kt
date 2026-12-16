package org.wordpress.android.ui.engagement

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mock
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.wordpress.android.BaseUnitTest
import org.wordpress.android.R
import org.wordpress.android.datasets.ReaderBlogTableWrapper
import org.wordpress.android.fluxc.model.AccountModel
import org.wordpress.android.fluxc.store.AccountStore
import org.wordpress.android.ui.engagement.BottomSheetAction.HideBottomSheet
import org.wordpress.android.ui.engagement.BottomSheetAction.ShowBottomSheet
import org.wordpress.android.ui.engagement.BottomSheetUiState.UserProfileUiState
import org.wordpress.android.ui.engagement.EngagedListNavigationEvent.OpenUserProfileBottomSheet.UserProfile
import org.wordpress.android.ui.engagement.EngagementNavigationSource.LIKE_NOTIFICATION_LIST
import org.wordpress.android.models.ReaderBlog
import org.wordpress.android.ui.pages.SnackbarMessageHolder
import org.wordpress.android.ui.reader.repository.ReaderBlogRepository
import org.wordpress.android.ui.reader.tracker.ReaderTracker
import org.wordpress.android.ui.reader.usecases.ReaderSiteFollowUseCase
import org.wordpress.android.ui.reader.usecases.ReaderSiteFollowUseCase.FollowSiteState
import org.wordpress.android.ui.reader.usecases.ReaderSiteFollowUseCase.FollowSiteState.Failed.NoNetwork
import org.wordpress.android.ui.reader.usecases.ReaderSiteFollowUseCase.FollowSiteState.Failed.RequestFailed
import org.wordpress.android.ui.reader.usecases.ReaderSiteFollowUseCase.FollowSiteState.FollowStatusChanged
import org.wordpress.android.ui.reader.usecases.ReaderSiteFollowUseCase.FollowSiteState.Success
import org.wordpress.android.ui.utils.UiString.UiStringRes
import org.wordpress.android.util.analytics.AnalyticsUtilsWrapper
import org.wordpress.android.viewmodel.ResourceProvider

private const val BLOG_ID = 100L
private const val NO_FEED_ID = 0L
private const val LIKER_USER_ID = 200L
private const val CURRENT_USER_ID = 300L

@ExperimentalCoroutinesApi
class UserProfileViewModelTest : BaseUnitTest() {
    @Mock
    lateinit var resourceProvider: ResourceProvider

    @Mock
    lateinit var analyticsUtilsWrapper: AnalyticsUtilsWrapper

    @Mock
    lateinit var accountStore: AccountStore

    @Mock
    lateinit var readerBlogTableWrapper: ReaderBlogTableWrapper

    @Mock
    lateinit var readerBlogRepository: ReaderBlogRepository

    @Mock
    lateinit var readerSiteFollowUseCase: ReaderSiteFollowUseCase

    private lateinit var viewModel: UserProfileViewModel

    private var sheetAction: BottomSheetAction? = null
    private var sheetUiState: BottomSheetUiState? = null
    private var snackbarMessage: SnackbarMessageHolder? = null

    @Before
    fun setup() {
        whenever(accountStore.account).thenReturn(AccountModel().apply { userId = CURRENT_USER_ID })

        viewModel = UserProfileViewModel(
            resourceProvider,
            analyticsUtilsWrapper,
            accountStore,
            readerBlogTableWrapper,
            readerBlogRepository,
            readerSiteFollowUseCase,
            testScope()
        )

        setupObservers()
    }

    @Test
    fun `bottom sheet ui state is updated when user clicks on a liker`() {
        val userProfile = getDefaultUserProfile()
        viewModel.onBottomSheetOpen(userProfile, mock(), LIKE_NOTIFICATION_LIST)

        requireNotNull(sheetUiState).let {
            assertThat(it is UserProfileUiState).isTrue
            with(it as UserProfileUiState) {
                assertThat(userAvatarUrl).isEqualTo(userProfile.userAvatarUrl)
                assertThat(blavatarUrl).isEqualTo(userProfile.blavatarUrl)
                assertThat(userName).isEqualTo(userProfile.userName)
                assertThat(userLogin).isEqualTo(userProfile.userLogin)
                assertThat(userBio).isEqualTo(userProfile.userBio)
                assertThat(siteTitle).isEqualTo(userProfile.siteTitle)
                assertThat(siteUrl).isEqualTo(userProfile.siteUrl)
                assertThat(siteId).isEqualTo(userProfile.siteId)
                assertThat(blogPreviewSource).isEqualTo(ReaderTracker.SOURCE_NOTIF_LIKE_LIST_USER_PROFILE)
            }
        }
    }

    @Test
    fun `bottom sheet is opened when user clicks on a liker`() {
        val userProfile = getDefaultUserProfile()
        viewModel.onBottomSheetOpen(userProfile, mock(), LIKE_NOTIFICATION_LIST)

        requireNotNull(sheetAction).let {
            assertThat(it is ShowBottomSheet).isTrue
        }
    }

    @Test
    fun `bottom sheet opening is tracked`() {
        val userProfile = getDefaultUserProfile()
        viewModel.onBottomSheetOpen(userProfile, mock(), LIKE_NOTIFICATION_LIST)

        verify(analyticsUtilsWrapper, times(1)).trackUserProfileShown(anyString())
    }

    @Test
    fun `bottom sheet is closed on cancel`() {
        viewModel.onBottomSheetCancelled()

        requireNotNull(sheetAction).let {
            assertThat(it is HideBottomSheet).isTrue
        }
    }

    @Test
    fun `subscribe button shows the liker's blog as not subscribed`() {
        whenever(readerBlogTableWrapper.isSiteFollowed(BLOG_ID, NO_FEED_ID)).thenReturn(false)

        viewModel.onBottomSheetOpen(getDefaultUserProfile(), mock(), LIKE_NOTIFICATION_LIST)

        assertThat(subscription()).isEqualTo(SubscriptionUiState(isSubscribed = false, isEnabled = true))
    }

    @Test
    fun `subscribe button shows the liker's blog as subscribed`() {
        whenever(readerBlogTableWrapper.isSiteFollowed(BLOG_ID, NO_FEED_ID)).thenReturn(true)

        viewModel.onBottomSheetOpen(getDefaultUserProfile(), mock(), LIKE_NOTIFICATION_LIST)

        assertThat(subscription()).isEqualTo(SubscriptionUiState(isSubscribed = true, isEnabled = true))
    }

    @Test
    fun `liker with no blog gets no subscribe button`() {
        viewModel.onBottomSheetOpen(getDefaultUserProfile(siteId = 0L), mock(), LIKE_NOTIFICATION_LIST)

        assertThat(subscription()).isNull()
        verify(readerBlogTableWrapper, never()).isSiteFollowed(any(), any())
    }

    @Test
    fun `your own profile gets no subscribe button`() {
        viewModel.onBottomSheetOpen(
            getDefaultUserProfile(userId = CURRENT_USER_ID),
            mock(),
            LIKE_NOTIFICATION_LIST
        )

        assertThat(subscription()).isNull()
        verify(readerBlogTableWrapper, never()).isSiteFollowed(any(), any())
    }

    @Test
    fun `a liker with no user id is not read as the current user`() {
        whenever(accountStore.account).thenReturn(AccountModel().apply { userId = 0L })
        whenever(readerBlogTableWrapper.isSiteFollowed(BLOG_ID, NO_FEED_ID)).thenReturn(false)

        viewModel.onBottomSheetOpen(getDefaultUserProfile(userId = 0L), mock(), LIKE_NOTIFICATION_LIST)

        assertThat(subscription()).isEqualTo(SubscriptionUiState(isSubscribed = false, isEnabled = true))
    }

    @Test
    fun `tapping subscribe toggles the follow for the liker's blog`() = test {
        openProfileWith(Success(following = true))

        viewModel.onSubscribeClick()

        verify(readerSiteFollowUseCase).toggleFollow(
            eq(ReaderSiteFollowUseCase.Param(BLOG_ID, NO_FEED_ID, "siteTitle")),
            eq(ReaderTracker.SOURCE_NOTIF_LIKE_LIST_USER_PROFILE)
        )
    }

    @Test
    fun `button is disabled while the subscribe request is in flight`() = test {
        openProfileWithPending(followStatusChanged(following = true, isChangeFinal = false))

        viewModel.onSubscribeClick()

        assertThat(subscription()).isEqualTo(SubscriptionUiState(isSubscribed = true, isEnabled = false))
    }

    @Test
    fun `button settles on the new state once the subscribe request succeeds`() = test {
        openProfileWith(
            followStatusChanged(following = true, isChangeFinal = false),
            followStatusChanged(following = true, isChangeFinal = true),
            Success(following = true)
        )

        viewModel.onSubscribeClick()

        assertThat(subscription()).isEqualTo(SubscriptionUiState(isSubscribed = true, isEnabled = true))
        assertThat(snackbarMessage).isNull()
    }

    @Test
    fun `button reverts and an error is shown when the subscribe request fails`() = test {
        openProfileWith(
            followStatusChanged(following = true, isChangeFinal = false),
            followStatusChanged(following = false, isChangeFinal = true),
            RequestFailed
        )

        viewModel.onSubscribeClick()

        assertThat(subscription()).isEqualTo(SubscriptionUiState(isSubscribed = false, isEnabled = true))
        assertThat(snackbarMessage?.message).isEqualTo(UiStringRes(R.string.reader_error_request_failed_title))
    }

    @Test
    fun `button is left alone and an error is shown when there is no network`() = test {
        openProfileWith(NoNetwork)

        viewModel.onSubscribeClick()

        assertThat(subscription()).isEqualTo(SubscriptionUiState(isSubscribed = false, isEnabled = true))
        assertThat(snackbarMessage?.message).isEqualTo(UiStringRes(R.string.error_network_connection))
    }

    @Test
    fun `a report for another liker's blog is ignored`() = test {
        openProfileWith(followStatusChanged(blogId = BLOG_ID + 1, following = true, isChangeFinal = true))

        viewModel.onSubscribeClick()

        assertThat(subscription()).isEqualTo(SubscriptionUiState(isSubscribed = false, isEnabled = true))
    }

    @Test
    fun `tapping subscribe does nothing for a liker with no blog`() = test {
        viewModel.onBottomSheetOpen(getDefaultUserProfile(siteId = 0L), mock(), LIKE_NOTIFICATION_LIST)

        viewModel.onSubscribeClick()

        verify(readerSiteFollowUseCase, never()).toggleFollow(any(), any())
    }

    @Test
    fun `a blog the reader does not hold is fetched once the subscribe succeeds`() = test {
        openProfileWith(followStatusChanged(following = true, isChangeFinal = true), Success(following = true))
        whenever(readerBlogTableWrapper.getBlogInfo(BLOG_ID)).thenReturn(null)

        viewModel.onSubscribeClick()

        verify(readerBlogRepository).fetchSiteInfo(BLOG_ID, NO_FEED_ID, "siteUrl")
    }

    /**
     * The fetch has to outlive the likes list, so it belongs to the scope passed in rather than the view model's.
     * A cancelled scope runs nothing, which is what tells the two apart: the view model's own scope is alive here.
     *
     * The scope carries the test dispatcher because the view model waits for the job it launches in it: without
     * one the wait would resume on whichever thread completed that job -- a [kotlinx.coroutines.Dispatchers.Default]
     * worker -- and the ui state written right after would reach LiveData off the main thread, which fails outside
     * a test only as an exception the next test is handed.
     */
    @Test
    fun `the blog is fetched in the scope it was given, not the view model's`() = test {
        viewModel = UserProfileViewModel(
            resourceProvider,
            analyticsUtilsWrapper,
            accountStore,
            readerBlogTableWrapper,
            readerBlogRepository,
            readerSiteFollowUseCase,
            CoroutineScope(testDispatcher() + Job().apply { cancel() })
        )
        setupObservers()
        openProfileWith(followStatusChanged(following = true, isChangeFinal = true), Success(following = true))

        viewModel.onSubscribeClick()

        verify(readerBlogRepository, never()).fetchSiteInfo(any(), any(), anyOrNull())
    }

    @Test
    fun `a blog the reader already holds is not fetched again`() = test {
        openProfileWith(followStatusChanged(following = true, isChangeFinal = true), Success(following = true))
        whenever(readerBlogTableWrapper.getBlogInfo(BLOG_ID)).thenReturn(mock<ReaderBlog>())

        viewModel.onSubscribeClick()

        verify(readerBlogRepository, never()).fetchSiteInfo(any(), any(), anyOrNull())
    }

    private suspend fun openProfileWith(vararg states: FollowSiteState) =
        openProfileWithFollowFlow(flowOf(*states))

    /**
     * The same, but the request never settles: the flow reports the states and then stays open, as the real one
     * does while it waits on the network. The button is only re-enabled once the flow closes, so a stub that
     * closes straight away cannot show it disabled.
     */
    private suspend fun openProfileWithPending(vararg states: FollowSiteState) =
        openProfileWithFollowFlow(flow {
            states.forEach { emit(it) }
            awaitCancellation()
        })

    private suspend fun openProfileWithFollowFlow(followFlow: Flow<FollowSiteState>) {
        whenever(readerBlogTableWrapper.isSiteFollowed(BLOG_ID, NO_FEED_ID)).thenReturn(false)
        whenever(readerSiteFollowUseCase.toggleFollow(any(), any())).thenReturn(followFlow)
        viewModel.onBottomSheetOpen(getDefaultUserProfile(), mock(), LIKE_NOTIFICATION_LIST)
    }

    private fun followStatusChanged(
        blogId: Long = BLOG_ID,
        following: Boolean,
        isChangeFinal: Boolean
    ) = FollowStatusChanged(
        blogId = blogId,
        feedId = NO_FEED_ID,
        following = following,
        isChangeFinal = isChangeFinal
    )

    private fun subscription() = (sheetUiState as? UserProfileUiState)?.subscription

    private fun getDefaultUserProfile(siteId: Long = BLOG_ID, userId: Long = LIKER_USER_ID): UserProfile {
        return UserProfile(
            userId = userId,
            userAvatarUrl = "userAvatarUrl",
            blavatarUrl = "blavatarUrl",
            userName = "userName",
            userLogin = "userLogin",
            userBio = "userBio",
            siteTitle = "siteTitle",
            siteUrl = "siteUrl",
            siteId = siteId
        )
    }

    private fun setupObservers() {
        sheetUiState = null
        sheetAction = null
        snackbarMessage = null

        viewModel.bottomSheetUiState.observeForever {
            sheetUiState = it
        }

        viewModel.onBottomSheetAction.observeForever {
            it.applyIfNotHandled {
                sheetAction = this
            }
        }

        viewModel.snackbarEvents.observeForever {
            it.applyIfNotHandled {
                snackbarMessage = this
            }
        }
    }
}
