package org.wordpress.android.ui.reader.discover

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.junit.MockitoJUnitRunner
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
import org.wordpress.android.fluxc.Dispatcher
import org.wordpress.android.fluxc.store.AccountStore
import org.wordpress.android.fluxc.store.AccountStore.AddOrDeleteSubscriptionPayload.SubscriptionAction
import org.wordpress.android.models.ReaderPost
import org.wordpress.android.ui.pages.SnackbarMessageHolder
import org.wordpress.android.ui.prefs.AppPrefsWrapper
import org.wordpress.android.ui.reader.discover.ReaderNavigationEvents.OpenEditorForReblog
import org.wordpress.android.ui.reader.discover.ReaderNavigationEvents.SharePost
import org.wordpress.android.ui.reader.discover.ReaderNavigationEvents.ShowBlogPreview
import org.wordpress.android.ui.reader.discover.ReaderNavigationEvents.ShowBookmarkedSavedOnlyLocallyDialog
import org.wordpress.android.ui.reader.discover.ReaderNavigationEvents.ShowBookmarkedTab
import org.wordpress.android.ui.reader.discover.ReaderNavigationEvents.ShowNoSitesToReblog
import org.wordpress.android.ui.reader.discover.ReaderNavigationEvents.ShowPostDetail
import org.wordpress.android.ui.reader.discover.ReaderNavigationEvents.ShowReaderComments
import org.wordpress.android.ui.reader.discover.ReaderNavigationEvents.ShowReadingPreferences
import org.wordpress.android.ui.reader.discover.ReaderNavigationEvents.ShowReportPost
import org.wordpress.android.ui.reader.discover.ReaderNavigationEvents.ShowReportUser
import org.wordpress.android.ui.reader.discover.ReaderNavigationEvents.ShowSitePickerForResult
import org.wordpress.android.ui.reader.discover.ReaderPostCardActionType.BLOCK_SITE
import org.wordpress.android.ui.reader.discover.ReaderPostCardActionType.BLOCK_USER
import org.wordpress.android.ui.reader.discover.ReaderPostCardActionType.BOOKMARK
import org.wordpress.android.ui.reader.discover.ReaderPostCardActionType.COMMENTS
import org.wordpress.android.ui.reader.discover.ReaderPostCardActionType.FOLLOW
import org.wordpress.android.ui.reader.discover.ReaderPostCardActionType.LIKE
import org.wordpress.android.ui.reader.discover.ReaderPostCardActionType.READING_PREFERENCES
import org.wordpress.android.ui.reader.discover.ReaderPostCardActionType.REBLOG
import org.wordpress.android.ui.reader.discover.ReaderPostCardActionType.SHARE
import org.wordpress.android.ui.reader.discover.ReaderPostCardActionType.SITE_NOTIFICATIONS
import org.wordpress.android.ui.reader.discover.ReaderPostCardActionType.VISIT_SITE
import org.wordpress.android.ui.reader.reblog.ReblogState.MultipleSites
import org.wordpress.android.ui.reader.reblog.ReblogState.NoSite
import org.wordpress.android.ui.reader.reblog.ReblogState.SingleSite
import org.wordpress.android.ui.reader.reblog.ReblogState.Unknown
import org.wordpress.android.ui.reader.reblog.ReblogUseCase
import org.wordpress.android.ui.reader.repository.BlockedBlogResult
import org.wordpress.android.ui.reader.repository.BlockedUserResult
import org.wordpress.android.ui.reader.repository.ReaderBlogRepository
import org.wordpress.android.ui.reader.repository.usecases.BlockBlogUseCase
import org.wordpress.android.ui.reader.repository.usecases.BlockSiteState.Failed
import org.wordpress.android.ui.reader.repository.usecases.BlockSiteState.SiteBlockedInLocalDb
import org.wordpress.android.ui.reader.repository.usecases.PostLikeUseCase
import org.wordpress.android.ui.reader.repository.usecases.PostLikeUseCase.PostLikeState
import org.wordpress.android.ui.reader.repository.usecases.PostLikeUseCase.PostLikeState.PostLikedInLocalDb
import org.wordpress.android.ui.reader.saved.ReaderSavedPostsRepository
import org.wordpress.android.ui.reader.tracker.ReaderTracker
import org.wordpress.android.ui.reader.usecases.BookmarkPostState
import org.wordpress.android.ui.reader.usecases.BookmarkPostState.PreLoadPostContent
import org.wordpress.android.ui.reader.usecases.BookmarkPostState.Success
import org.wordpress.android.ui.reader.usecases.ReaderFetchSiteUseCase
import org.wordpress.android.ui.reader.usecases.ReaderFetchSiteUseCase.FetchSiteState
import org.wordpress.android.ui.reader.usecases.ReaderPostBookmarkUseCase
import org.wordpress.android.ui.reader.usecases.ReaderSiteFollowUseCase
import org.wordpress.android.ui.reader.usecases.ReaderSiteFollowUseCase.FollowSiteState
import org.wordpress.android.ui.reader.usecases.ReaderSiteFollowUseCase.FollowSiteState.Failed.NoNetwork
import org.wordpress.android.ui.reader.usecases.ReaderSiteFollowUseCase.FollowSiteState.Failed.RequestFailed
import org.wordpress.android.ui.reader.usecases.ReaderSiteFollowUseCase.FollowSiteState.FollowStatusChanged
import org.wordpress.android.ui.reader.usecases.ReaderSiteNotificationsUseCase
import org.wordpress.android.ui.reader.usecases.ReaderSiteNotificationsUseCase.SiteNotificationState
import org.wordpress.android.ui.utils.UiString.UiStringRes
import org.wordpress.android.ui.utils.UiString.UiStringResWithParams
import org.wordpress.android.ui.utils.UiString.UiStringText

private const val SOURCE = "source"

@Suppress("LargeClass")
@ExperimentalCoroutinesApi
@RunWith(MockitoJUnitRunner::class)
class ReaderPostCardActionsHandlerTest : BaseUnitTest() {
    private lateinit var actionHandler: ReaderPostCardActionsHandler

    @Mock
    private lateinit var readerTracker: ReaderTracker

    @Mock
    private lateinit var reblogUseCase: ReblogUseCase

    @Mock
    private lateinit var bookmarkUseCase: ReaderPostBookmarkUseCase

    @Mock
    private lateinit var followUseCase: ReaderSiteFollowUseCase

    @Mock
    private lateinit var blockBlogUseCase: BlockBlogUseCase

    @Mock
    private lateinit var likeUseCase: PostLikeUseCase

    @Mock
    private lateinit var siteNotificationsUseCase: ReaderSiteNotificationsUseCase

    @Mock
    private lateinit var readerBlogRepository: ReaderBlogRepository

    @Mock
    private lateinit var fetchSiteUseCase: ReaderFetchSiteUseCase

    @Mock
    private lateinit var appPrefsWrapper: AppPrefsWrapper

    @Mock
    private lateinit var readerBlogTableWrapper: ReaderBlogTableWrapper

    @Mock
    private lateinit var dispatcher: Dispatcher

    @Mock
    private lateinit var accountStore: AccountStore

    @Mock
    private lateinit var savedPostsRepository: ReaderSavedPostsRepository

    @Before
    fun setUp() = test {
        actionHandler = ReaderPostCardActionsHandler(
            readerTracker,
            reblogUseCase,
            bookmarkUseCase,
            followUseCase,
            blockBlogUseCase,
            likeUseCase,
            siteNotificationsUseCase,
            readerBlogRepository,
            fetchSiteUseCase,
            appPrefsWrapper,
            dispatcher,
            mock(),
            readerBlogTableWrapper,
            accountStore,
            savedPostsRepository,
            testDispatcher()
        )
        actionHandler.initScope(testScope())
        whenever(appPrefsWrapper.shouldShowBookmarksSavedLocallyDialog()).thenReturn(false)
        whenever(readerBlogTableWrapper.getReaderBlog(any(), any())).thenReturn(mock())
        whenever(accountStore.hasAccessToken()).thenReturn(true)
    }

    /** BOOKMARK ACTION begin **/
    @Test
    fun `shows dialog when bookmark action is successful and shouldShowDialog returns true`() = test {
        // Arrange
        whenever(bookmarkUseCase.toggleBookmark(any(), any(), any()))
            .thenReturn(flowOf(Success(true)))
        whenever(appPrefsWrapper.shouldShowBookmarksSavedLocallyDialog())
            .thenReturn(true)

        val observedValues = startObserving(backgroundScope)
        // Act
        actionHandler.onAction(
            dummyReaderPostModel(),
            BOOKMARK,
            false,
            SOURCE
        )

        // Assert
        assertThat(observedValues.navigation[0]).isInstanceOf(ShowBookmarkedSavedOnlyLocallyDialog::class.java)
    }

    @Test
    fun `doesn't shows when dialog bookmark action is successful and shouldShowDialog returns false`() = test {
        // Arrange
        whenever(bookmarkUseCase.toggleBookmark(any(), any(), any()))
            .thenReturn(flowOf(Success(true)))
        whenever(appPrefsWrapper.shouldShowBookmarksSavedLocallyDialog())
            .thenReturn(false)

        val observedValues = startObserving(backgroundScope)
        // Act
        actionHandler.onAction(
            dummyReaderPostModel(),
            BOOKMARK,
            false,
            SOURCE
        )

        // Assert
        assertThat(observedValues.navigation).isEmpty()
    }

    @Test
    fun `when synced, shows the sync dialog once even if the local-only one was shown`() = test {
        whenever(bookmarkUseCase.toggleBookmark(any(), any(), any())).thenReturn(flowOf(Success(true)))
        whenever(savedPostsRepository.isSyncedWithAccount).thenReturn(true)
        whenever(appPrefsWrapper.shouldShowReaderSavedPostsSyncDialog()).thenReturn(true)

        val observedValues = startObserving(backgroundScope)
        actionHandler.onAction(dummyReaderPostModel(), BOOKMARK, false, SOURCE)

        val dialog = observedValues.navigation[0] as ShowBookmarkedSavedOnlyLocallyDialog
        assertThat(dialog.message).isEqualTo(R.string.reader_save_posts_synced_dialog_message)
        dialog.okButtonAction()
        verify(appPrefsWrapper).setReaderSavedPostsSyncDialogShown()
    }

    @Test
    fun `a save past the account's limit says so and refreshes the posts`() = test {
        whenever(bookmarkUseCase.toggleBookmark(any(), any(), any())).thenReturn(flowOf(BookmarkPostState.TooManySaves))

        val observedValues = startObserving(backgroundScope)
        actionHandler.onAction(dummyReaderPostModel(), BOOKMARK, false, SOURCE)

        assertThat(observedValues.snackbarMsgs.map { it.message })
            .containsExactly(UiStringRes(R.string.reader_saved_posts_limit_reached))
        assertThat(observedValues.refreshPosts).isNotEmpty()
    }

    @Test
    fun `when synced, doesn't show the sync dialog again`() = test {
        whenever(bookmarkUseCase.toggleBookmark(any(), any(), any())).thenReturn(flowOf(Success(true)))
        whenever(savedPostsRepository.isSyncedWithAccount).thenReturn(true)
        whenever(appPrefsWrapper.shouldShowReaderSavedPostsSyncDialog()).thenReturn(false)

        val observedValues = startObserving(backgroundScope)
        actionHandler.onAction(dummyReaderPostModel(), BOOKMARK, false, SOURCE)

        assertThat(observedValues.navigation).isEmpty()
    }

    @Test
    fun `shows snackbar on successful bookmark action`() = test {
        // Arrange
        whenever(bookmarkUseCase.toggleBookmark(any(), any(), any()))
            .thenReturn(flowOf(Success(true)))

        val observedValues = startObserving(backgroundScope)
        // Act
        actionHandler.onAction(
            dummyReaderPostModel(),
            BOOKMARK,
            false,
            SOURCE
        )

        // Assert
        assertThat(observedValues.snackbarMsgs.size).isEqualTo(1)
    }

    @Test
    fun `Doesn't show snackbar on successful bookmark action when on bookmark(saved) tab`() = test {
        // Arrange
        whenever(bookmarkUseCase.toggleBookmark(any(), any(), any()))
            .thenReturn(flowOf(Success(true)))

        val observedValues = startObserving(backgroundScope)
        val isBookmarkList = true
        // Act
        actionHandler.onAction(
            dummyReaderPostModel(),
            BOOKMARK,
            isBookmarkList,
            SOURCE
        )

        // Assert
        assertThat(observedValues.snackbarMsgs).isEmpty()
    }

    @Test
    fun `Doesn't show snackbar on successful UNbookmark action`() = test {
        // Arrange
        whenever(bookmarkUseCase.toggleBookmark(any(), any(), any()))
            .thenReturn(flowOf(Success(false)))

        val observedValues = startObserving(backgroundScope)
        val isBookmarkList = true
        // Act
        actionHandler.onAction(
            dummyReaderPostModel(),
            BOOKMARK,
            isBookmarkList,
            SOURCE
        )

        // Assert
        assertThat(observedValues.snackbarMsgs).isEmpty()
    }

    @Test
    fun `navigates to bookmark tab on bookmark snackbar action clicked`() = test {
        // Arrange
        whenever(bookmarkUseCase.toggleBookmark(any(), any(), any()))
            .thenReturn(flowOf(Success(true)))

        val observedValues = startObserving(backgroundScope)
        // Act
        actionHandler.onAction(
            dummyReaderPostModel(),
            BOOKMARK,
            false,
            SOURCE
        )
        observedValues.snackbarMsgs[0].buttonAction.invoke()

        // Assert
        assertThat(observedValues.navigation[0]).isEqualTo(ShowBookmarkedTab)
    }

    /** BOOKMARK ACTION end **/
    /** FOLLOW ACTION begin **/
    @Test
    fun `Emit followStatusUpdated after follow status update`() = test {
        // Arrange
        whenever(followUseCase.toggleFollow(anyOrNull(), any()))
            .thenReturn(flowOf(mock<FollowStatusChanged>()))
        val observedValues = startObserving(backgroundScope)

        // Act
        actionHandler.onAction(
            dummyReaderPostModel(),
            FOLLOW,
            false,
            SOURCE
        )

        // Assert
        assertThat(observedValues.followStatusUpdated.size).isEqualTo(1)
    }

    @Test
    fun `Fetch subscriptions after follow status update`() = test {
        // Arrange
        whenever(followUseCase.toggleFollow(anyOrNull(), any()))
            .thenReturn(flowOf(mock<FollowStatusChanged>()))

        // Act
        actionHandler.onAction(
            dummyReaderPostModel(),
            FOLLOW,
            false,
            SOURCE
        )

        // Assert
        verify(siteNotificationsUseCase).fetchSubscriptions()
    }

    @Test
    fun `Subscribed snackbar offering notifications shown when user follows a post`() = test {
        // Arrange
        whenever(followUseCase.toggleFollow(anyOrNull(), any()))
            .thenReturn(
                flowOf(FollowSiteState.Success(following = true, canEnableNotification = true))
            )
        val observedValues = startObserving(backgroundScope)
        // Act
        actionHandler.onAction(
            dummyReaderPostModel(),
            FOLLOW,
            false,
            SOURCE
        )

        // Assert
        assertThat(observedValues.snackbarMsgs.size).isEqualTo(1)
        assertThat(observedValues.snackbarMsgs[0].message)
            .isEqualTo(UiStringResWithParams(R.string.reader_subscribed_to_blog, UiStringText("DummyName")))
        assertThat(observedValues.snackbarMsgs[0].buttonTitle)
            .isEqualTo(UiStringRes(R.string.reader_subscribed_notifications_action))
    }

    @Test
    fun `Subscribed snackbar without notifications shown when user follows an external feed`() = test {
        // Arrange
        whenever(followUseCase.toggleFollow(anyOrNull(), any()))
            .thenReturn(
                flowOf(FollowSiteState.Success(following = true, canEnableNotification = false))
            )
        val observedValues = startObserving(backgroundScope)

        // Act
        actionHandler.onAction(
            dummyReaderPostModel(),
            FOLLOW,
            false,
            SOURCE
        )

        // Assert
        assertThat(observedValues.snackbarMsgs.size).isEqualTo(1)
        assertThat(observedValues.snackbarMsgs[0].message)
            .isEqualTo(UiStringResWithParams(R.string.reader_subscribed_to_blog, UiStringText("DummyName")))
        assertThat(observedValues.snackbarMsgs[0].buttonTitle).isNull()
    }

    @Test
    fun `Unsubscribed snackbar shown when user unfollows a post`() = test {
        // Arrange
        whenever(followUseCase.toggleFollow(anyOrNull(), any()))
            .thenReturn(flowOf(FollowSiteState.Success(following = false)))
        val observedValues = startObserving(backgroundScope)

        // Act
        actionHandler.onAction(
            dummyReaderPostModel(),
            FOLLOW,
            false,
            SOURCE
        )

        // Assert
        assertThat(observedValues.snackbarMsgs.size).isEqualTo(1)
        assertThat(observedValues.snackbarMsgs[0].message)
            .isEqualTo(UiStringResWithParams(R.string.reader_unsubscribed_from_blog, UiStringText("DummyName")))
        assertThat(observedValues.snackbarMsgs[0].buttonTitle).isNull()
    }

    @Test
    fun `Post notifications are disabled when user unfollows a post`() = test {
        // Arrange
        whenever(followUseCase.toggleFollow(anyOrNull(), any()))
            .thenReturn(
                flowOf(
                    FollowStatusChanged(
                        -1,
                        -1,
                        following = false,
                        deleteNotificationSubscription = true
                    )
                )
            )

        // Act
        actionHandler.onAction(
            dummyReaderPostModel(),
            FOLLOW,
            false,
            SOURCE
        )

        // Assert
        verify(siteNotificationsUseCase).updateSubscription(any(), eq(SubscriptionAction.DELETE))
        verify(siteNotificationsUseCase).updateNotificationEnabledForBlogInDb(any(), eq(false))
    }

    @Test
    fun `Post notifications are enabled when user clicks on enable notifications snackbar action`() = test {
        // Arrange
        whenever(followUseCase.toggleFollow(anyOrNull(), any()))
            .thenReturn(flowOf(FollowSiteState.Success(following = true, canEnableNotification = true)))
        whenever(readerBlogTableWrapper.isSiteFollowed(any(), any())).thenReturn(true)
        val observedValues = startObserving(backgroundScope)

        actionHandler.onAction(
            dummyReaderPostModel(),
            FOLLOW,
            false,
            SOURCE
        )

        // Act
        observedValues.snackbarMsgs[0].buttonAction.invoke()

        // Assert
        verify(siteNotificationsUseCase).updateSubscription(any(), eq(SubscriptionAction.NEW))
        verify(siteNotificationsUseCase).updateNotificationEnabledForBlogInDb(any(), eq(true))
    }

    @Test
    fun `Post notifications are not enabled when the blog is no longer followed`() = test {
        // Arrange
        whenever(followUseCase.toggleFollow(anyOrNull(), any()))
            .thenReturn(flowOf(FollowSiteState.Success(following = true, canEnableNotification = true)))
        whenever(readerBlogTableWrapper.isSiteFollowed(any(), any())).thenReturn(false)
        val observedValues = startObserving(backgroundScope)

        actionHandler.onAction(
            dummyReaderPostModel(),
            FOLLOW,
            false,
            SOURCE
        )

        // Act
        observedValues.snackbarMsgs[0].buttonAction.invoke()

        // Assert
        verify(siteNotificationsUseCase, never()).updateSubscription(any(), eq(SubscriptionAction.NEW))
        verify(siteNotificationsUseCase, never()).updateNotificationEnabledForBlogInDb(any(), eq(true))
    }

    @Test
    fun `Error message is shown when follow action fails with NoNetwork error`() = test {
        // Arrange
        whenever(followUseCase.toggleFollow(anyOrNull(), any()))
            .thenReturn(flowOf(NoNetwork))
        val observedValues = startObserving(backgroundScope)

        // Act
        actionHandler.onAction(
            dummyReaderPostModel(),
            FOLLOW,
            false,
            SOURCE
        )

        // Assert
        assertThat(observedValues.snackbarMsgs.size).isEqualTo(1)
    }

    @Test
    fun `Error message is shown when follow action fails with RequestFailed error`() = test {
        // Arrange
        whenever(followUseCase.toggleFollow(anyOrNull(), any()))
            .thenReturn(flowOf(RequestFailed))
        val observedValues = startObserving(backgroundScope)

        // Act
        actionHandler.onAction(
            dummyReaderPostModel(),
            FOLLOW,
            false,
            SOURCE
        )

        // Assert
        assertThat(observedValues.snackbarMsgs.size).isEqualTo(1)
    }

    @Test
    fun `given site present in db, when follow action is requested, follow site is triggered`() = test {
        // Arrange
        whenever(followUseCase.toggleFollow(anyOrNull(), any()))
            .thenReturn(flowOf(FollowSiteState.Success(following = true)))

        // Act
        actionHandler.onAction(
            dummyReaderPostModel(),
            FOLLOW,
            false,
            SOURCE
        )

        // Assert
        verify(followUseCase, times(1)).toggleFollow(any(), any())
    }

    @Test
    fun `given site not present in db, when follow action is requested, fetch site is triggered`() = test {
        // Arrange
        whenever(readerBlogTableWrapper.getReaderBlog(any(), any()))
            .thenReturn(null)
        whenever(fetchSiteUseCase.fetchSite(any(), any(), anyOrNull()))
            .thenReturn(FetchSiteState.Success)
        whenever(followUseCase.toggleFollow(anyOrNull(), any()))
            .thenReturn(flowOf(FollowSiteState.Success(following = true)))

        // Act
        actionHandler.onAction(
            dummyReaderPostModel(),
            FOLLOW,
            false,
            SOURCE
        )

        // Assert
        verify(fetchSiteUseCase, times(1)).fetchSite(any(), any(), anyOrNull())
    }

    @Test
    fun `given fetch site request fails, when follow action is requested, error snackbar is shown`() = test {
        // Arrange
        whenever(readerBlogTableWrapper.getReaderBlog(any(), any()))
            .thenReturn(null)
        whenever(fetchSiteUseCase.fetchSite(any(), any(), anyOrNull()))
            .thenReturn(FetchSiteState.Failed.RequestFailed)
        val observedValues = startObserving(backgroundScope)

        // Act
        actionHandler.onAction(
            dummyReaderPostModel(),
            FOLLOW,
            false,
            SOURCE
        )

        // Assert
        assertThat(observedValues.snackbarMsgs.size).isEqualTo(1)
    }

    @Test
    fun `given fetch site request succeeds, when follow action is requested, follow site is triggered`() = test {
        // Arrange
        whenever(readerBlogTableWrapper.getReaderBlog(any(), any()))
            .thenReturn(null)
        whenever(fetchSiteUseCase.fetchSite(any(), any(), anyOrNull()))
            .thenReturn(FetchSiteState.Success)
        whenever(followUseCase.toggleFollow(anyOrNull(), any()))
            .thenReturn(flowOf(FollowSiteState.Success(following = true)))

        // Act
        actionHandler.onAction(
            dummyReaderPostModel(),
            FOLLOW,
            false,
            SOURCE
        )

        // Assert
        verify(followUseCase, times(1)).toggleFollow(any(), any())
    }
    /** FOLLOW ACTION end **/

    /** SITE NOTIFICATIONS ACTION Begin **/
    @Test
    fun `ToggleNotifications when user clicks on Notifcations button`() = test {
        // Arrange
        whenever(siteNotificationsUseCase.toggleNotification(any(), any()))
            .thenReturn(SiteNotificationState.Success)
        // Act
        actionHandler.onAction(
            mock(),
            SITE_NOTIFICATIONS,
            false,
            SOURCE
        )

        // Assert
        verify(siteNotificationsUseCase).toggleNotification(any(), any())
    }

    @Test
    fun `Show snackbar message when toggleNotification return network error`() = test {
        // Arrange
        whenever(siteNotificationsUseCase.toggleNotification(any(), any()))
            .thenReturn(SiteNotificationState.Failed.NoNetwork)
        val observedValues = startObserving(backgroundScope)

        // Act
        actionHandler.onAction(
            mock(),
            SITE_NOTIFICATIONS,
            false,
            SOURCE
        )

        // Assert
        assertThat(observedValues.snackbarMsgs.size).isEqualTo(1)
    }

    @Test
    fun `Show snackbar message when toggleNotification returns request error`() = test {
        // Arrange
        whenever(siteNotificationsUseCase.toggleNotification(any(), any()))
            .thenReturn(SiteNotificationState.Failed.RequestFailed)
        val observedValues = startObserving(backgroundScope)

        // Act
        actionHandler.onAction(
            mock(),
            SITE_NOTIFICATIONS,
            false,
            SOURCE
        )

        // Assert
        assertThat(observedValues.snackbarMsgs.size).isEqualTo(1)
    }

    @Test
    fun `Do not Show snackbar message when toggleNotification returns alreadyRunning error`() = test {
        // Arrange
        whenever(siteNotificationsUseCase.toggleNotification(any(), any()))
            .thenReturn(SiteNotificationState.Failed.AlreadyRunning)
        val observedValues = startObserving(backgroundScope)

        // Act
        actionHandler.onAction(
            mock(),
            SITE_NOTIFICATIONS,
            false,
            SOURCE
        )

        // Assert
        assertThat(observedValues.snackbarMsgs).isEmpty()
    }

    @Test
    fun `given site present in db, when site notifications action is requested, toggle notifications is triggered`() =
        test {
            // Arrange
            whenever(siteNotificationsUseCase.toggleNotification(any(), any()))
                .thenReturn(SiteNotificationState.Success)

            // Act
            actionHandler.onAction(
                dummyReaderPostModel(),
                SITE_NOTIFICATIONS,
                false,
                SOURCE
            )

            // Assert
            verify(siteNotificationsUseCase, times(1)).toggleNotification(any(), any())
        }

    @Test
    fun `given site not present in db, when site notifications action is requested, fetch site is triggered`() = test {
        // Arrange
        whenever(readerBlogTableWrapper.getReaderBlog(any(), any()))
            .thenReturn(null)
        whenever(fetchSiteUseCase.fetchSite(any(), any(), anyOrNull()))
            .thenReturn(FetchSiteState.Success)
        whenever(siteNotificationsUseCase.toggleNotification(any(), any()))
            .thenReturn(SiteNotificationState.Success)

        // Act
        actionHandler.onAction(
            dummyReaderPostModel(),
            SITE_NOTIFICATIONS,
            false,
            SOURCE
        )

        // Assert
        verify(fetchSiteUseCase, times(1)).fetchSite(any(), any(), anyOrNull())
    }

    @Test
    fun `given fetch site request fails, when site notifications action is requested, error snackbar is shown`() =
        test {
            // Arrange
            whenever(readerBlogTableWrapper.getReaderBlog(any(), any()))
                .thenReturn(null)
            whenever(fetchSiteUseCase.fetchSite(any(), any(), anyOrNull()))
                .thenReturn(FetchSiteState.Failed.RequestFailed)
            val observedValues = startObserving(backgroundScope)

            // Act
            actionHandler.onAction(
                dummyReaderPostModel(),
                SITE_NOTIFICATIONS,
                false,
                SOURCE
            )

            // Assert
            assertThat(observedValues.snackbarMsgs.size).isEqualTo(1)
        }

    @Test
    fun `given fetch site request succeeds, when site notifications is requested, toggle notifications is triggered`() =
        test {
            // Arrange
            whenever(readerBlogTableWrapper.getReaderBlog(any(), any()))
                .thenReturn(null)
            whenever(fetchSiteUseCase.fetchSite(any(), any(), anyOrNull()))
                .thenReturn(FetchSiteState.Success)
            whenever(siteNotificationsUseCase.toggleNotification(any(), any()))
                .thenReturn(SiteNotificationState.Success)

            // Act
            actionHandler.onAction(
                dummyReaderPostModel(),
                SITE_NOTIFICATIONS,
                false,
                SOURCE
            )

            // Assert
            verify(siteNotificationsUseCase, times(1)).toggleNotification(any(), any())
        }
    /** SITE NOTIFICATIONS ACTION end **/

    /** SHARE ACTION Begin **/
    @Test
    fun `Share button opens share dialog`() = test {
        // Arrange
        val observedValues = startObserving(backgroundScope)
        // Act
        actionHandler.onAction(
            mock(),
            SHARE,
            false,
            SOURCE
        )

        // Assert
        assertThat(observedValues.navigation[0]).isInstanceOf(SharePost::class.java)
    }
    /** SHARE ACTION end **/

    /** VISIT SITE ACTION begin **/
    @Test
    fun `View Site button shows blog preview`() = test {
        // Arrange
        val observedValues = startObserving(backgroundScope)
        // Act
        actionHandler.onAction(
            mock(),
            VISIT_SITE,
            false,
            SOURCE
        )

        // Assert
        assertThat(observedValues.navigation[0]).isInstanceOf(ShowBlogPreview::class.java)
    }
    /** VISIT SITE ACTION end **/

    /** BLOCK SITE ACTION begin **/
    @Test
    fun `Posts are refreshed when site blocked in local db`() = test {
        // Arrange
        whenever(blockBlogUseCase.blockBlog(any(), any()))
            .thenReturn(flowOf(SiteBlockedInLocalDb(blockedBlogResult())))
        val observedValues = startObserving(backgroundScope)
        // Act
        actionHandler.onAction(
            mock(),
            BLOCK_SITE,
            false,
            SOURCE
        )

        // Assert
        assertThat(observedValues.refreshPosts.size).isEqualTo(1)
    }

    @Test
    fun `Snackbar shown when site blocked in local db`() = test {
        // Arrange
        whenever(blockBlogUseCase.blockBlog(any(), any()))
            .thenReturn(flowOf(SiteBlockedInLocalDb(blockedBlogResult())))
        val observedValues = startObserving(backgroundScope)
        // Act
        actionHandler.onAction(
            mock(),
            BLOCK_SITE,
            false,
            SOURCE
        )

        // Assert
        assertThat(observedValues.snackbarMsgs.size).isEqualTo(1)
    }

    @Test
    fun `Snackbar shown when request to block site failes with no network error`() = test {
        // Arrange
        whenever(blockBlogUseCase.blockBlog(any(), any()))
            .thenReturn(flowOf(Failed.NoNetwork))
        val observedValues = startObserving(backgroundScope)
        // Act
        actionHandler.onAction(
            mock(),
            BLOCK_SITE,
            false,
            SOURCE
        )

        // Assert
        assertThat(observedValues.snackbarMsgs.size).isEqualTo(1)
    }

    @Test
    fun `Posts are refreshed when request to block site failes with request failed error`() = test {
        // Arrange
        whenever(blockBlogUseCase.blockBlog(any(), any()))
            .thenReturn(flowOf(Failed.RequestFailed))
        val observedValues = startObserving(backgroundScope)
        // Act
        actionHandler.onAction(
            mock(),
            BLOCK_SITE,
            false,
            SOURCE
        )

        // Assert
        assertThat(observedValues.refreshPosts.size).isEqualTo(1)
    }

    @Test
    fun `Snackbar shown when request to block site failes with request failed error`() = test {
        // Arrange
        whenever(blockBlogUseCase.blockBlog(any(), any()))
            .thenReturn(flowOf(Failed.RequestFailed))
        val observedValues = startObserving(backgroundScope)
        // Act
        actionHandler.onAction(
            mock(),
            BLOCK_SITE,
            false,
            SOURCE
        )

        // Assert
        assertThat(observedValues.snackbarMsgs.size).isEqualTo(1)
    }

    @Test
    fun `Undo action is invoked when user clicks on undo action in snackbar`() = test {
        // Arrange
        whenever(blockBlogUseCase.blockBlog(any(), any()))
            .thenReturn(flowOf(SiteBlockedInLocalDb(blockedBlogResult())))
        val observedValues = startObserving(backgroundScope)
        actionHandler.onAction(
            mock(),
            BLOCK_SITE,
            false,
            SOURCE
        )
        // Act
        observedValues.snackbarMsgs[0].buttonAction.invoke()
        // Assert
        verify(readerBlogRepository).undoBlockBlog(anyOrNull())
    }

    @Test
    fun `Post refreshed when user clicks on undo action in snackbar`() = test {
        // Arrange
        whenever(blockBlogUseCase.blockBlog(any(), any()))
            .thenReturn(flowOf(SiteBlockedInLocalDb(blockedBlogResult())))
        val observedValues = startObserving(backgroundScope)
        actionHandler.onAction(
            mock(),
            BLOCK_SITE,
            false,
            SOURCE
        )
        // Act
        observedValues.snackbarMsgs[0].buttonAction.invoke()
        // Assert
        assertThat(observedValues.refreshPosts.size).isEqualTo(2)
    }

    @Test
    fun `Scroll to site emitted when user clicks on undo action in snackbar`() = test {
        // Arrange
        val expectedBlogId = 123L
        whenever(blockBlogUseCase.blockBlog(any(), any()))
            .thenReturn(flowOf(SiteBlockedInLocalDb(blockedBlogResult(expectedBlogId))))
        val observedValues = startObserving(backgroundScope)
        actionHandler.onAction(
            mock(),
            BLOCK_SITE,
            false,
            SOURCE
        )
        // Act
        observedValues.snackbarMsgs[0].buttonAction.invoke()
        // Assert
        assertThat(observedValues.scrollToSiteId.size).isEqualTo(1)
        assertThat(observedValues.scrollToSiteId[0]).isEqualTo(expectedBlogId)
    }
    /** BLOCK SITE ACTION end **/

    /** BLOCK USER ACTION begin **/
    @Test
    fun `Posts are refreshed when user blocked in local db`() = test {
        // Arrange
        whenever(readerBlogRepository.blockUserLocal(any()))
            .thenReturn(blockedUserResult())
        val observedValues = startObserving(backgroundScope)
        // Act
        actionHandler.onAction(
            mock(),
            BLOCK_USER,
            false,
            SOURCE
        )

        // Assert
        assertThat(observedValues.refreshPosts.size).isEqualTo(1)
    }

    @Test
    fun `Snackbar shown when user blocked in local db`() = test {
        // Arrange
        whenever(readerBlogRepository.blockUserLocal(any()))
            .thenReturn(blockedUserResult())
        val observedValues = startObserving(backgroundScope)
        // Act
        actionHandler.onAction(
            mock(),
            BLOCK_USER,
            false,
            SOURCE
        )

        // Assert
        assertThat(observedValues.snackbarMsgs.size).isEqualTo(1)
    }

    @Test
    fun `Undo action is invoked when user clicks on undo block user action in snackbar`() = test {
        // Arrange
        whenever(readerBlogRepository.blockUserLocal(any()))
            .thenReturn(blockedUserResult())
        val observedValues = startObserving(backgroundScope)
        actionHandler.onAction(
            mock(),
            BLOCK_USER,
            false,
            SOURCE
        )
        // Act
        observedValues.snackbarMsgs[0].buttonAction.invoke()
        // Assert
        verify(readerBlogRepository).undoBlockUser(anyOrNull())
    }

    @Test
    fun `Post refreshed when user clicks on undo block user action in snackbar`() = test {
        // Arrange
        whenever(readerBlogRepository.blockUserLocal(any()))
            .thenReturn(blockedUserResult())
        val observedValues = startObserving(backgroundScope)
        actionHandler.onAction(
            mock(),
            BLOCK_USER,
            false,
            SOURCE
        )
        // Act
        observedValues.snackbarMsgs[0].buttonAction.invoke()
        // Assert
        assertThat(observedValues.refreshPosts.size).isEqualTo(2)
    }
    /** BLOCK USER ACTION end **/

    /** LIKE ACTION begin **/
    @Test
    fun `Like action is initiated when user clicks on like button`() = test {
        // Arrange
        whenever(likeUseCase.perform(anyOrNull(), any(), any()))
            .thenReturn(flowOf())
        // Act
        actionHandler.onAction(
            mock(),
            LIKE,
            false,
            SOURCE
        )
        // Assert
        verify(likeUseCase).perform(anyOrNull(), any(), any())
    }

    @Test
    fun `Like use cases is initiated with like action when the post is not liked by the current user`() = test {
        // Arrange
        whenever(likeUseCase.perform(anyOrNull(), any(), any()))
            .thenReturn(flowOf())
        val isLiked = false
        val post = ReaderPost().apply { isLikedByCurrentUser = isLiked }
        // Act
        actionHandler.onAction(
            post,
            LIKE,
            false,
            SOURCE
        )
        // Assert
        verify(likeUseCase).perform(anyOrNull(), eq(!isLiked), any())
    }

    @Test
    fun `Like use cases is initiated with unlike action when the post is not liked by the current user`() = test {
        // Arrange
        whenever(likeUseCase.perform(anyOrNull(), any(), any()))
            .thenReturn(flowOf())
        val isLiked = true
        val post = ReaderPost().apply { isLikedByCurrentUser = isLiked }
        // Act
        actionHandler.onAction(
            post,
            LIKE,
            false,
            SOURCE
        )
        // Assert
        verify(likeUseCase).perform(anyOrNull(), eq(!isLiked), any())
    }

    @Test
    fun `Posts are refreshed when user likes a post`() = test {
        // Arrange
        whenever(likeUseCase.perform(anyOrNull(), any(), any()))
            .thenReturn(flowOf(PostLikedInLocalDb))
        val observedValues = startObserving(backgroundScope)
        // Act
        actionHandler.onAction(
            mock(),
            LIKE,
            false,
            SOURCE
        )
        // Assert
        assertThat(observedValues.refreshPosts.size).isEqualTo(1)
    }

    @Test
    fun `Posts are refreshed when like action fails with RequestFailed error`() = test {
        // Arrange
        whenever(likeUseCase.perform(anyOrNull(), any(), any()))
            .thenReturn(flowOf(PostLikeState.Failed.RequestFailed))
        val observedValues = startObserving(backgroundScope)
        // Act
        actionHandler.onAction(
            mock(),
            LIKE,
            false,
            SOURCE
        )
        // Assert
        assertThat(observedValues.refreshPosts.size).isEqualTo(1)
    }

    @Test
    fun `Snackbar shown when like action fails with no network error`() = test {
        // Arrange
        whenever(likeUseCase.perform(anyOrNull(), any(), any()))
            .thenReturn(flowOf(PostLikeState.Failed.NoNetwork))
        val observedValues = startObserving(backgroundScope)
        // Act
        actionHandler.onAction(
            mock(),
            LIKE,
            false,
            SOURCE
        )
        // Assert
        assertThat(observedValues.snackbarMsgs.size).isEqualTo(1)
    }

    @Test
    fun `Snackbar shown when like action fails with no RequestFailed error`() = test {
        // Arrange
        whenever(likeUseCase.perform(anyOrNull(), any(), any()))
            .thenReturn(flowOf(PostLikeState.Failed.RequestFailed))
        val observedValues = startObserving(backgroundScope)
        // Act
        actionHandler.onAction(
            mock(),
            LIKE,
            false,
            SOURCE
        )
        // Assert
        assertThat(observedValues.snackbarMsgs.size).isEqualTo(1)
    }

    @Test
    fun `Nothing happens when like action succeeds`() = test {
        // Arrange
        whenever(likeUseCase.perform(anyOrNull(), any(), any()))
            .thenReturn(flowOf(PostLikeState.Success))
        val observedValues = startObserving(backgroundScope)
        // Act
        actionHandler.onAction(
            mock(),
            LIKE,
            false,
            SOURCE
        )
        // Assert
        assertThat(observedValues.snackbarMsgs).isEmpty()
        assertThat(observedValues.navigation).isEmpty()
        assertThat(observedValues.refreshPosts).isEmpty()
        assertThat(observedValues.preloadPost).isEmpty()
        assertThat(observedValues.followStatusUpdated).isEmpty()
    }

    @Test
    fun `Nothing happens when like action results in Unchanged state`() = test {
        // Arrange
        whenever(likeUseCase.perform(anyOrNull(), any(), any()))
            .thenReturn(flowOf(PostLikeState.Unchanged))
        val observedValues = startObserving(backgroundScope)
        // Act
        actionHandler.onAction(
            mock(),
            LIKE,
            false,
            SOURCE
        )
        // Assert
        assertThat(observedValues.snackbarMsgs).isEmpty()
        assertThat(observedValues.navigation).isEmpty()
        assertThat(observedValues.refreshPosts).isEmpty()
        assertThat(observedValues.preloadPost).isEmpty()
        assertThat(observedValues.followStatusUpdated).isEmpty()
    }

    @Test
    fun `Nothing happens when like action results in AlreadyRunning`() = test {
        // Arrange
        whenever(likeUseCase.perform(anyOrNull(), any(), any()))
            .thenReturn(flowOf(PostLikeState.AlreadyRunning))
        val observedValues = startObserving(backgroundScope)
        // Act
        actionHandler.onAction(
            mock(),
            LIKE,
            false,
            SOURCE
        )
        // Assert
        assertThat(observedValues.snackbarMsgs).isEmpty()
        assertThat(observedValues.navigation).isEmpty()
        assertThat(observedValues.refreshPosts).isEmpty()
        assertThat(observedValues.preloadPost).isEmpty()
        assertThat(observedValues.followStatusUpdated).isEmpty()
    }

    /** LIKE ACTION end **/

    /** REVLOG ACTION begin **/
    @Test
    fun `Reblog action is initiated when user clicks on reblog button`() = test {
        // Arrange
        whenever(reblogUseCase.onReblogButtonClicked(anyOrNull()))
            .thenReturn(mock())
        whenever(reblogUseCase.convertReblogStateToNavigationEvent(anyOrNull()))
            .thenReturn(mock())
        // Act
        actionHandler.onAction(
            mock(),
            REBLOG,
            false,
            SOURCE
        )
        // Assert
        verify(reblogUseCase).onReblogButtonClicked(anyOrNull())
    }

    @Test
    fun `Show NoSitesToReblog screen when user does not have any sites attached`() = test {
        // Arrange
        whenever(reblogUseCase.onReblogButtonClicked(anyOrNull()))
            .thenReturn(NoSite)
        whenever(reblogUseCase.convertReblogStateToNavigationEvent(anyOrNull()))
            .thenCallRealMethod()
        val observedValues = startObserving(backgroundScope)
        // Act
        actionHandler.onAction(
            mock(),
            REBLOG,
            false,
            SOURCE
        )
        // Assert
        assertThat(observedValues.navigation[0]).isInstanceOf(ShowNoSitesToReblog::class.java)
    }

    @Test
    fun `Show SitePicker when user has multiple sites attached`() = test {
        // Arrange
        whenever(reblogUseCase.onReblogButtonClicked(anyOrNull()))
            .thenReturn(MultipleSites(mock(), mock()))
        whenever(reblogUseCase.convertReblogStateToNavigationEvent(anyOrNull()))
            .thenCallRealMethod()
        val observedValues = startObserving(backgroundScope)
        // Act
        actionHandler.onAction(
            mock(),
            REBLOG,
            false,
            SOURCE
        )
        // Assert
        assertThat(observedValues.navigation[0]).isInstanceOf(ShowSitePickerForResult::class.java)
    }

    @Test
    fun `Show Editor when user has a single site attached or they selected a site they want to reblog to`() = test {
        // Arrange
        whenever(reblogUseCase.onReblogButtonClicked(anyOrNull()))
            .thenReturn(SingleSite(mock(), mock()))
        whenever(reblogUseCase.convertReblogStateToNavigationEvent(anyOrNull()))
            .thenCallRealMethod()
        val observedValues = startObserving(backgroundScope)
        // Act
        actionHandler.onAction(
            mock(),
            REBLOG,
            false,
            SOURCE
        )
        // Assert
        assertThat(observedValues.navigation[0]).isInstanceOf(OpenEditorForReblog::class.java)
    }

    @Test
    fun `Show snackbar when an error occurs`() = test {
        // Arrange
        whenever(reblogUseCase.onReblogButtonClicked(anyOrNull()))
            .thenReturn(Unknown)
        whenever(reblogUseCase.convertReblogStateToNavigationEvent(anyOrNull()))
            .thenCallRealMethod()
        val observedValues = startObserving(backgroundScope)
        // Act
        actionHandler.onAction(
            mock(),
            REBLOG,
            false,
            SOURCE
        )
        // Assert
        assertThat(observedValues.snackbarMsgs.size).isEqualTo(1)
    }
    /** REBLOG ACTION end **/

    /** COMMENTS ACTION begin **/
    @Test
    fun `Comments screen shown when the user clicks on comments button`() = test {
        // Arrange
        val observedValues = startObserving(backgroundScope)
        // Act
        actionHandler.onAction(
            mock(),
            COMMENTS,
            false,
            SOURCE
        )
        // Assert
        assertThat(observedValues.navigation[0]).isInstanceOf(ShowReaderComments::class.java)
    }

    /** COMMENTS ACTION end **/

    /** READING PREFERENCES ACTION begin **/
    @Test
    fun `Reading preferences screen shown when the user clicks on reading preferences button`() = test {
        // Arrange
        val observedValues = startObserving(backgroundScope)
        // Act
        actionHandler.onAction(
            mock(),
            READING_PREFERENCES,
            false,
            SOURCE
        )
        // Assert
        assertThat(observedValues.navigation[0]).isInstanceOf(ShowReadingPreferences::class.java)
    }

    @Test
    fun `Clicking on a post opens post detail`() = test {
        // Arrange
        val observedValues = startObserving(backgroundScope)

        // Act
        actionHandler.handleOnItemClicked(mock(), any())

        // Assert
        assertThat(observedValues.navigation[0]).isInstanceOf(ShowPostDetail::class.java)
    }

    @Test
    fun `Clicking on a header opens blog preview`() = test {
        // Arrange
        val observedValues = startObserving(backgroundScope)

        // Act
        actionHandler.handleHeaderClicked(0L, 0L, false)

        // Assert
        assertThat(observedValues.navigation[0]).isInstanceOf(ShowBlogPreview::class.java)
    }

    private fun startObserving(scope: CoroutineScope): Observers {
        val navigation = mutableListOf<ReaderNavigationEvents>()
        actionHandler.navigationEvents.observeForever {
            navigation.add(it.peekContent())
        }

        val snackbarMsgs = mutableListOf<SnackbarMessageHolder>()
        actionHandler.snackbarEvents.observeForever {
            snackbarMsgs.add(it.peekContent())
        }

        val preloadPost = mutableListOf<PreLoadPostContent>()
        actionHandler.preloadPostEvents.observeForever {
            preloadPost.add(it.peekContent())
        }

        val followStatusUpdated = mutableListOf<FollowStatusChanged>()
        actionHandler.followStatusUpdated.observeForever {
            followStatusUpdated.add(it)
        }

        val refreshPosts = mutableListOf<Unit>()
        actionHandler.refreshPosts.observeForever {
            refreshPosts.add(it.peekContent())
        }

        val scrollToSiteId = mutableListOf<Long>()
        scope.launch {
            actionHandler.scrollToSiteId.collect { scrollToSiteId.add(it) }
        }
        return Observers(navigation, snackbarMsgs, preloadPost, followStatusUpdated, refreshPosts, scrollToSiteId)
    }

    /** REPORT ACTIONS start **/
    @Test
    fun `Clicking on a report this post opens webview`() = test {
        // Arrange
        val navigation = mutableListOf<ReaderNavigationEvents>()
        actionHandler.navigationEvents.observeForever {
            navigation.add(it.peekContent())
        }
        // Act
        actionHandler.handleReportPostClicked(dummyReaderPostModel())

        // Assert
        assertThat(navigation[0]).isInstanceOf(ShowReportPost::class.java)
    }

    @Test
    fun `Clicking on report user opens webview`() = test {
        // Arrange
        val navigation = mutableListOf<ReaderNavigationEvents>()
        actionHandler.navigationEvents.observeForever {
            navigation.add(it.peekContent())
        }
        // Act
        actionHandler.handleReportUserClicked(dummyReaderPostModel())

        // Assert
        assertThat(navigation[0]).isInstanceOf(ShowReportUser::class.java)
    }

    /** REPORT ACTIONS end **/

    private fun dummyReaderPostModel(): ReaderPost {
        return ReaderPost().apply {
            postId = 1
            blogId = 1
            blogName = "DummyName"
        }
    }

    private data class Observers(
        val navigation: List<ReaderNavigationEvents>,
        val snackbarMsgs: List<SnackbarMessageHolder>,
        val preloadPost: List<PreLoadPostContent>,
        val followStatusUpdated: List<FollowStatusChanged>,
        val refreshPosts: List<Unit>,
        val scrollToSiteId: List<Long>
    )

    private fun blockedBlogResult(blogId: Long = 0L) = BlockedBlogResult(
        blogId = blogId,
        feedId = 0L,
        deletedRows = emptyMap(),
        wasFollowing = false
    )

    private fun blockedUserResult() = BlockedUserResult(authorId = 0L, deletedRows = emptyMap())
}
