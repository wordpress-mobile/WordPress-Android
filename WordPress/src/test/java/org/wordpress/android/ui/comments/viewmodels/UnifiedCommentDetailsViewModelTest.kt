package org.wordpress.android.ui.comments.viewmodels

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Test
import org.mockito.Mock
import org.mockito.kotlin.any
import org.mockito.kotlin.atLeastOnce
import org.mockito.kotlin.check
import org.mockito.kotlin.doSuspendableAnswer
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever
import org.wordpress.android.BaseUnitTest
import org.wordpress.android.analytics.AnalyticsTracker.Stat
import org.wordpress.android.datasets.wrappers.NotificationsTableWrapper
import org.wordpress.android.fluxc.model.CommentStatus
import org.wordpress.android.fluxc.model.CommentStatus.APPROVED
import org.wordpress.android.fluxc.model.CommentStatus.SPAM
import org.wordpress.android.fluxc.model.CommentStatus.TRASH
import org.wordpress.android.fluxc.model.CommentStatus.UNAPPROVED
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.fluxc.persistence.comments.CommentsDao.CommentEntity
import org.wordpress.android.fluxc.store.CommentsStore
import org.wordpress.android.models.Note
import org.wordpress.android.models.usecases.LocalCommentCacheUpdateHandler
import org.wordpress.android.ui.comments.unified.CommentDetailsActionEvent
import org.wordpress.android.ui.comments.unified.CommentDetailsActionEvent.Close
import org.wordpress.android.ui.comments.unified.CommentDetailsActionEvent.LaunchEditComment
import org.wordpress.android.ui.comments.unified.CommentDetailsActionEvent.OpenPostInReader
import org.wordpress.android.ui.comments.unified.CommentDetailsActionEvent.ReplySent
import org.wordpress.android.ui.comments.unified.CommentIdentifier.NotificationCommentIdentifier
import org.wordpress.android.ui.comments.unified.CommentIdentifier.SiteCommentIdentifier
import org.wordpress.android.ui.comments.unified.CommentModerationAction
import org.wordpress.android.ui.comments.unified.CommentsRsDataSource
import org.wordpress.android.ui.comments.unified.CommentsRsDataSource.RsComment
import org.wordpress.android.ui.comments.unified.CommentsRsDataSource.RsRestoreResult
import org.wordpress.android.ui.comments.unified.CommentsRsDataSource.RsResult
import org.wordpress.android.ui.comments.unified.UnifiedCommentDetailsViewModel
import org.wordpress.android.ui.comments.unified.UnifiedCommentDetailsViewModel.CommentDetailsUiState
import org.wordpress.android.ui.mysite.items.listitem.SiteCapabilityChecker
import org.wordpress.android.ui.notifications.utils.NotificationsActionsWrapper
import org.wordpress.android.ui.pages.SnackbarMessageHolder
import org.wordpress.android.ui.utils.UiString.UiStringText
import org.wordpress.android.util.NetworkUtilsWrapper
import org.wordpress.android.util.analytics.AnalyticsUtils.AnalyticsCommentActionSource
import org.wordpress.android.util.analytics.AnalyticsUtilsWrapper
import org.wordpress.android.viewmodel.ResourceProvider
import java.util.Date

@Suppress("LargeClass")
@ExperimentalCoroutinesApi
class UnifiedCommentDetailsViewModelTest : BaseUnitTest() {
    @Mock
    lateinit var commentsRsDataSource: CommentsRsDataSource

    @Mock
    lateinit var commentsStore: CommentsStore

    @Mock
    lateinit var siteCapabilityChecker: SiteCapabilityChecker

    @Mock
    lateinit var localCommentCacheUpdateHandler: LocalCommentCacheUpdateHandler

    @Mock
    lateinit var networkUtilsWrapper: NetworkUtilsWrapper

    @Mock
    lateinit var resourceProvider: ResourceProvider

    @Mock
    lateinit var notificationsActionsWrapper: NotificationsActionsWrapper

    @Mock
    lateinit var notificationsTableWrapper: NotificationsTableWrapper

    @Mock
    lateinit var analyticsUtilsWrapper: AnalyticsUtilsWrapper

    private lateinit var viewModel: UnifiedCommentDetailsViewModel

    private val uiStates = mutableListOf<CommentDetailsUiState>()
    private val uiActionEvents = mutableListOf<CommentDetailsActionEvent>()
    private val snackbarMessages = mutableListOf<SnackbarMessageHolder>()
    private val moderatedStatuses = mutableListOf<CommentStatus>()

    private val site = SiteModel().apply {
        id = LOCAL_SITE_ID
        siteId = REMOTE_SITE_ID
        // Comment likes are WP.com-only, and the screen keys the control off the site's origin.
        origin = SiteModel.ORIGIN_WPCOM_REST
    }

    @Before
    fun setup() = test {
        whenever(networkUtilsWrapper.isNetworkAvailable()).thenReturn(true)
        whenever(commentsRsDataSource.getComment(eq(site), eq(REMOTE_COMMENT_ID), any())).thenReturn(RS_COMMENT)
        whenever(commentsStore.getCommentByLocalSiteAndRemoteId(LOCAL_SITE_ID, REMOTE_COMMENT_ID))
            .thenReturn(listOf(CACHED_COMMENT))
        whenever(commentsRsDataSource.updateStatus(eq(site), eq(REMOTE_COMMENT_ID), any())).thenReturn(RsResult.Success)
        whenever(commentsRsDataSource.delete(site, REMOTE_COMMENT_ID)).thenReturn(RsResult.Success)
        // Restoring reports the status the server decided on; approved is the common case.
        whenever(commentsRsDataSource.restore(site, REMOTE_COMMENT_ID))
            .thenReturn(RsRestoreResult.Success(APPROVED))
        whenever(commentsRsDataSource.createReply(eq(site), any(), any(), any())).thenReturn(RsResult.Success)
        whenever(commentsRsDataSource.fetchLikeState(site, REMOTE_COMMENT_ID)).thenReturn(false)
        whenever(commentsRsDataSource.setCommentLiked(eq(site), eq(REMOTE_COMMENT_ID), any()))
            .thenReturn(RsResult.Success)
        whenever(resourceProvider.getString(any())).thenReturn("Now")
        whenever(notificationsActionsWrapper.downloadNoteAndUpdateDB(any())).thenReturn(true)
        // Default to allowed for any site; the restricted-capability tests override for [site].
        whenever(siteCapabilityChecker.canModerateComments(any())).thenReturn(true)

        viewModel = createViewModel()

        setupObservers()
    }

    @Test
    fun `start loads comment via rs and populates ui state`() = test {
        viewModel.start(site, REMOTE_COMMENT_ID)

        val state = uiStates.last()
        assertThat(state.contentVisible).isTrue
        assertThat(state.authorName).isEqualTo("authorName")
        assertThat(state.commentText).isEqualTo("content")
        assertThat(state.status).isEqualTo(APPROVED)
    }

    @Test
    fun `start shows error snackbar when comment cannot be loaded`() = test {
        whenever(commentsRsDataSource.getComment(eq(site), eq(REMOTE_COMMENT_ID), any())).thenReturn(null)

        viewModel.start(site, REMOTE_COMMENT_ID)

        assertThat(snackbarMessages.firstOrNull()).isNotNull
    }

    @Test
    fun `refresh failure keeps the loaded comment and does not close the screen`() = test {
        viewModel.start(site, REMOTE_COMMENT_ID)
        whenever(commentsRsDataSource.getComment(eq(site), eq(REMOTE_COMMENT_ID), any())).thenReturn(null)

        viewModel.onCommentEdited()

        assertThat(uiStates.last().contentVisible).isTrue
        assertThat(uiStates.last().status).isEqualTo(APPROVED)
        assertThat(uiActionEvents).doesNotContain(Close)
        assertThat(snackbarMessages).isNotEmpty
    }

    @Test
    fun `moderation during a refresh uses the previously loaded status`() = test {
        viewModel.start(site, REMOTE_COMMENT_ID)
        whenever(commentsRsDataSource.getComment(eq(site), eq(REMOTE_COMMENT_ID), any())).doSuspendableAnswer {
            delay(LOAD_DELAY_MS)
            RS_COMMENT
        }
        viewModel.onCommentEdited()

        viewModel.onApproveClicked()
        advanceUntilIdle()

        verify(commentsRsDataSource).updateStatus(site, REMOTE_COMMENT_ID, UNAPPROVED)
    }

    @Test
    fun `onApproveClicked toggles approved comment to unapproved via rs and syncs cache`() = test {
        viewModel.start(site, REMOTE_COMMENT_ID)

        viewModel.onApproveClicked()

        verify(commentsRsDataSource).updateStatus(site, REMOTE_COMMENT_ID, UNAPPROVED)
        verify(commentsStore).moderateCommentLocally(site, REMOTE_COMMENT_ID, UNAPPROVED)
        verify(localCommentCacheUpdateHandler, atLeastOnce()).requestCommentsUpdate()
        assertThat(uiStates.last().status).isEqualTo(UNAPPROVED)
    }

    @Test
    fun `onSpamClicked marks comment as spam via rs and keeps the screen open`() = test {
        // The comment still exists, so it stays on screen with its status updated in place;
        // only a permanent delete closes the detail.
        viewModel.start(site, REMOTE_COMMENT_ID)

        viewModel.onSpamClicked()

        verify(commentsRsDataSource).updateStatus(site, REMOTE_COMMENT_ID, SPAM)
        assertThat(uiActionEvents).doesNotContain(Close)
        assertThat(uiStates.last().status).isEqualTo(SPAM)
    }

    @Test
    fun `onTrashClicked trashes comment via the update endpoint and keeps the screen open`() = test {
        viewModel.start(site, REMOTE_COMMENT_ID)

        viewModel.onTrashClicked()

        verify(commentsRsDataSource).updateStatus(site, REMOTE_COMMENT_ID, TRASH)
        assertThat(uiActionEvents).doesNotContain(Close)
        assertThat(uiStates.last().status).isEqualTo(TRASH)
    }

    @Test
    fun `onDeletePermanentlyClicked deletes comment via rs and closes screen`() = test {
        viewModel.start(site, REMOTE_COMMENT_ID)

        viewModel.onDeletePermanentlyClicked()

        verify(commentsRsDataSource).delete(site, REMOTE_COMMENT_ID)
        verify(commentsStore).removeCommentByRemoteId(site, REMOTE_COMMENT_ID)
        assertThat(uiActionEvents).contains(Close)
    }

    @Test
    fun `ui state exposes canModerate from the capability checker`() = test {
        viewModel.start(site, REMOTE_COMMENT_ID)

        assertThat(uiStates.last().canModerate).isTrue
    }

    @Test
    fun `canModerate is false and moderation is a no-op without the capability`() = test {
        whenever(siteCapabilityChecker.canModerateComments(site)).thenReturn(false)
        val restrictedViewModel = createViewModel()
        val restrictedStates = mutableListOf<CommentDetailsUiState>()
        restrictedViewModel.uiState.observeForever { restrictedStates.add(it) }

        restrictedViewModel.start(site, REMOTE_COMMENT_ID)
        restrictedViewModel.onApproveClicked()
        restrictedViewModel.onSpamClicked()
        restrictedViewModel.onTrashClicked()
        restrictedViewModel.onDeletePermanentlyClicked()

        assertThat(restrictedStates.last().canModerate).isFalse
        verify(commentsRsDataSource, times(0)).updateStatus(eq(site), eq(REMOTE_COMMENT_ID), any())
        verify(commentsRsDataSource, times(0)).delete(site, REMOTE_COMMENT_ID)
    }

    @Test
    fun `edit is a no-op without the moderate capability`() = test {
        whenever(siteCapabilityChecker.canModerateComments(site)).thenReturn(false)
        val restrictedViewModel = createViewModel()
        val restrictedEvents = mutableListOf<CommentDetailsActionEvent>()
        restrictedViewModel.uiActionEvent.observeForever { it.applyIfNotHandled { restrictedEvents.add(this) } }

        restrictedViewModel.start(site, REMOTE_COMMENT_ID)
        restrictedViewModel.onEditClicked()

        assertThat(restrictedEvents.filterIsInstance<LaunchEditComment>()).isEmpty()
    }

    @Test
    fun `moderation reverts status and surfaces the server error message`() = test {
        whenever(commentsRsDataSource.updateStatus(eq(site), eq(REMOTE_COMMENT_ID), any()))
            .thenReturn(RsResult.Error("Sorry, you are not allowed to edit this comment."))
        viewModel.start(site, REMOTE_COMMENT_ID)

        viewModel.onApproveClicked()

        assertThat(snackbarMessages.last().message)
            .isEqualTo(UiStringText("Sorry, you are not allowed to edit this comment."))
        assertThat(uiStates.last().status).isEqualTo(APPROVED)
    }

    @Test
    fun `moderation is ignored while the comment is still loading`() = test {
        whenever(commentsRsDataSource.getComment(eq(site), eq(REMOTE_COMMENT_ID), any())).doSuspendableAnswer {
            delay(LOAD_DELAY_MS)
            RS_COMMENT
        }
        viewModel.start(site, REMOTE_COMMENT_ID)

        viewModel.onApproveClicked()
        advanceUntilIdle()

        verify(commentsRsDataSource, times(0)).updateStatus(eq(site), eq(REMOTE_COMMENT_ID), any())
    }

    @Test
    fun `moderation shows snackbar and does not call rs when offline`() = test {
        whenever(networkUtilsWrapper.isNetworkAvailable()).thenReturn(false)
        viewModel.start(site, REMOTE_COMMENT_ID)

        viewModel.onApproveClicked()

        verify(commentsRsDataSource, times(0)).updateStatus(eq(site), eq(REMOTE_COMMENT_ID), any())
        assertThat(snackbarMessages).isNotEmpty
    }

    @Test
    fun `onLikeClicked likes the comment via wordpress-rs and updates state`() = test {
        viewModel.start(site, REMOTE_COMMENT_ID)

        viewModel.onLikeClicked()

        verify(commentsRsDataSource).setCommentLiked(site, REMOTE_COMMENT_ID, true)
        // A like leaves the FluxC comment cache alone: nothing there holds like state any more.
        verifyNoInteractions(localCommentCacheUpdateHandler)
        assertThat(uiStates.last().isLiked).isTrue
    }

    @Test
    fun `a failed like reverts the control and surfaces the server message`() = test {
        whenever(commentsRsDataSource.setCommentLiked(eq(site), eq(REMOTE_COMMENT_ID), any()))
            .thenReturn(RsResult.Error("Comment likes are disabled"))
        viewModel.start(site, REMOTE_COMMENT_ID)

        viewModel.onLikeClicked()

        assertThat(uiStates.last().isLiked).isFalse
        assertThat(snackbarMessages.last().message).isEqualTo(UiStringText("Comment likes are disabled"))
    }

    @Test
    fun `onLikeClicked is ignored while the comment is still loading`() = test {
        whenever(commentsRsDataSource.getComment(eq(site), eq(REMOTE_COMMENT_ID), any())).doSuspendableAnswer {
            delay(LOAD_DELAY_MS)
            RS_COMMENT
        }
        viewModel.start(site, REMOTE_COMMENT_ID)

        viewModel.onLikeClicked()
        advanceUntilIdle()

        verify(commentsRsDataSource, times(0)).setCommentLiked(eq(site), eq(REMOTE_COMMENT_ID), any())
    }

    @Test
    fun `onLikeClicked ignores a second tap while a like is in flight`() = test {
        whenever(commentsRsDataSource.setCommentLiked(eq(site), eq(REMOTE_COMMENT_ID), any()))
            .doSuspendableAnswer {
                delay(LOAD_DELAY_MS)
                RsResult.Success
            }
        viewModel.start(site, REMOTE_COMMENT_ID)

        viewModel.onLikeClicked()
        viewModel.onLikeClicked()
        advanceUntilIdle()

        verify(commentsRsDataSource, times(1)).setCommentLiked(site, REMOTE_COMMENT_ID, true)
        verify(commentsRsDataSource, times(0)).setCommentLiked(site, REMOTE_COMMENT_ID, false)
    }

    @Test
    fun `onApproveClicked ignores a second tap while a moderation is in flight`() = test {
        whenever(commentsRsDataSource.updateStatus(eq(site), eq(REMOTE_COMMENT_ID), any()))
            .doSuspendableAnswer {
                delay(LOAD_DELAY_MS)
                RsResult.Success
            }
        viewModel.start(site, REMOTE_COMMENT_ID)

        viewModel.onApproveClicked()
        viewModel.onApproveClicked()
        advanceUntilIdle()

        verify(commentsRsDataSource, times(1)).updateStatus(site, REMOTE_COMMENT_ID, UNAPPROVED)
        verify(commentsRsDataSource, times(0)).updateStatus(site, REMOTE_COMMENT_ID, APPROVED)
    }

    @Test
    fun `a moderation tapped during the auto-approve after a reply is ignored`() = test {
        // Replying to an unapproved comment fires an implicit moderate(APPROVED). A moderation
        // tapped while that (suspended) approve is in flight must not race a second write.
        whenever(commentsRsDataSource.getComment(eq(site), eq(REMOTE_COMMENT_ID), any()))
            .thenReturn(UNAPPROVED_RS_COMMENT)
        whenever(commentsRsDataSource.updateStatus(eq(site), eq(REMOTE_COMMENT_ID), any()))
            .doSuspendableAnswer {
                delay(LOAD_DELAY_MS)
                RsResult.Success
            }
        viewModel.start(site, REMOTE_COMMENT_ID)

        viewModel.onReplyClicked("nice post")
        // The reply has completed and the auto-approve's moderate(APPROVED) is now suspended.
        viewModel.onApproveClicked()
        advanceUntilIdle()

        verify(commentsRsDataSource, times(1)).updateStatus(site, REMOTE_COMMENT_ID, APPROVED)
        verify(commentsRsDataSource, times(0)).updateStatus(site, REMOTE_COMMENT_ID, UNAPPROVED)
    }

    @Test
    fun `a second moderation is allowed once the first has completed`() = test {
        // Guards against the in-flight flag getting stuck true (e.g. a dropped finally reset), which
        // would silently ignore every later moderation. The first call completes before the second.
        viewModel.start(site, REMOTE_COMMENT_ID)

        viewModel.onApproveClicked()
        advanceUntilIdle()
        viewModel.onApproveClicked()
        advanceUntilIdle()

        verify(commentsRsDataSource).updateStatus(site, REMOTE_COMMENT_ID, UNAPPROVED)
        verify(commentsRsDataSource).updateStatus(site, REMOTE_COMMENT_ID, APPROVED)
    }

    @Test
    fun `onEditClicked emits launch edit event with site comment identifier`() = test {
        viewModel.start(site, REMOTE_COMMENT_ID)

        viewModel.onEditClicked()

        val event = uiActionEvents.last()
        assertThat(event).isInstanceOf(LaunchEditComment::class.java)
        assertThat((event as LaunchEditComment).commentIdentifier)
            .isEqualTo(SiteCommentIdentifier(REMOTE_COMMENT_ID))
    }

    @Test
    fun `onEditClicked shows snackbar and does not open the editor when offline`() = test {
        viewModel.start(site, REMOTE_COMMENT_ID)
        whenever(networkUtilsWrapper.isNetworkAvailable()).thenReturn(false)

        viewModel.onEditClicked()

        assertThat(uiActionEvents.filterIsInstance<LaunchEditComment>()).isEmpty()
        assertThat(snackbarMessages).isNotEmpty
    }

    @Test
    fun `onPostTitleClicked emits open post in reader event`() = test {
        viewModel.start(site, REMOTE_COMMENT_ID)

        viewModel.onPostTitleClicked()

        val event = uiActionEvents.last()
        assertThat(event).isInstanceOf(OpenPostInReader::class.java)
        assertThat((event as OpenPostInReader).blogId).isEqualTo(REMOTE_SITE_ID)
        assertThat(event.postId).isEqualTo(REMOTE_POST_ID)
    }

    @Test
    fun `onPostTitleClicked does nothing on a site without a wpcom blog id`() = test {
        val selfHostedSite = SiteModel().apply { id = LOCAL_SITE_ID }
        whenever(commentsRsDataSource.getComment(eq(selfHostedSite), eq(REMOTE_COMMENT_ID), any()))
            .thenReturn(RS_COMMENT)
        viewModel.start(selfHostedSite, REMOTE_COMMENT_ID)

        viewModel.onPostTitleClicked()

        assertThat(uiActionEvents).isEmpty()
    }

    @Test
    fun `onReplyClicked creates reply via rs and emits reply sent event`() = test {
        viewModel.start(site, REMOTE_COMMENT_ID)

        viewModel.onReplyClicked("nice post")

        verify(commentsRsDataSource).createReply(site, REMOTE_POST_ID, REMOTE_COMMENT_ID, "nice post")
        verify(localCommentCacheUpdateHandler, atLeastOnce()).requestCommentsUpdate()
        assertThat(uiActionEvents).contains(ReplySent)
    }

    @Test
    fun `onReplyClicked does nothing for blank text`() = test {
        viewModel.start(site, REMOTE_COMMENT_ID)

        viewModel.onReplyClicked("   ")

        verify(commentsRsDataSource, times(0)).createReply(eq(site), any(), any(), any())
    }

    @Test
    fun `onReplyClicked shows snackbar and does not call rs when offline`() = test {
        whenever(networkUtilsWrapper.isNetworkAvailable()).thenReturn(false)
        viewModel.start(site, REMOTE_COMMENT_ID)

        viewModel.onReplyClicked("nice post")

        verify(commentsRsDataSource, times(0)).createReply(eq(site), any(), any(), any())
        assertThat(snackbarMessages).isNotEmpty
    }

    @Test
    fun `onReplyClicked shows snackbar and no reply sent event on error`() = test {
        whenever(commentsRsDataSource.createReply(eq(site), any(), any(), any()))
            .thenReturn(RsResult.Error("nope"))
        viewModel.start(site, REMOTE_COMMENT_ID)

        viewModel.onReplyClicked("nice post")

        assertThat(snackbarMessages).isNotEmpty
        assertThat(uiActionEvents).doesNotContain(ReplySent)
    }

    @Test
    fun `replying to an unapproved comment approves it via rs`() = test {
        whenever(commentsRsDataSource.getComment(eq(site), eq(REMOTE_COMMENT_ID), any()))
            .thenReturn(UNAPPROVED_RS_COMMENT)
        viewModel.start(site, REMOTE_COMMENT_ID)

        viewModel.onReplyClicked("nice post")

        verify(commentsRsDataSource).createReply(site, REMOTE_POST_ID, REMOTE_COMMENT_ID, "nice post")
        verify(commentsRsDataSource).updateStatus(site, REMOTE_COMMENT_ID, APPROVED)
        assertThat(uiStates.last().status).isEqualTo(APPROVED)
    }

    @Test
    fun `onEditClicked uses the note identifier in note mode`() = test {
        viewModel.start(site, REMOTE_COMMENT_ID, NOTE_ID)

        viewModel.onEditClicked()

        val event = uiActionEvents.last()
        assertThat((event as LaunchEditComment).commentIdentifier)
            .isEqualTo(NotificationCommentIdentifier(NOTE_ID, REMOTE_COMMENT_ID))
    }

    @Test
    fun `moderation in note mode refreshes the note and fires commentModerated`() = test {
        viewModel.start(site, REMOTE_COMMENT_ID, NOTE_ID)

        viewModel.onApproveClicked()

        verify(notificationsActionsWrapper).downloadNoteAndUpdateDB(NOTE_ID)
        assertThat(moderatedStatuses).containsExactly(UNAPPROVED)
    }

    @Test
    fun `failed moderation in note mode neither refreshes the note nor fires commentModerated`() = test {
        whenever(commentsRsDataSource.updateStatus(eq(site), eq(REMOTE_COMMENT_ID), any()))
            .thenReturn(RsResult.Error("nope"))
        viewModel.start(site, REMOTE_COMMENT_ID, NOTE_ID)

        viewModel.onApproveClicked()

        verifyNoInteractions(notificationsActionsWrapper)
        assertThat(moderatedStatuses).isEmpty()
    }

    @Test
    fun `moderation without a note does not touch the notification wrappers`() = test {
        viewModel.start(site, REMOTE_COMMENT_ID)

        viewModel.onApproveClicked()

        verifyNoInteractions(notificationsActionsWrapper)
        verifyNoInteractions(notificationsTableWrapper)
        assertThat(moderatedStatuses).isEmpty()
    }

    @Test
    fun `like in note mode refreshes the note`() = test {
        viewModel.start(site, REMOTE_COMMENT_ID, NOTE_ID)

        viewModel.onLikeClicked()

        verify(notificationsActionsWrapper).downloadNoteAndUpdateDB(NOTE_ID)
    }

    @Test
    fun `replying to an unapproved comment in note mode fires commentModerated with approved`() = test {
        whenever(commentsRsDataSource.getComment(eq(site), eq(REMOTE_COMMENT_ID), any()))
            .thenReturn(UNAPPROVED_RS_COMMENT)
        viewModel.start(site, REMOTE_COMMENT_ID, NOTE_ID)

        viewModel.onReplyClicked("nice post")

        assertThat(moderatedStatuses).containsExactly(APPROVED)
    }

    @Test
    fun `like state comes from the server`() = test {
        whenever(commentsRsDataSource.fetchLikeState(site, REMOTE_COMMENT_ID)).thenReturn(true)

        viewModel.start(site, REMOTE_COMMENT_ID)

        assertThat(uiStates.last().isLiked).isTrue
    }

    @Test
    fun `like state falls back to the note when there is no cache row to read`() = test {
        val note = mock<Note>()
        whenever(note.hasLikedComment()).thenReturn(true)
        whenever(notificationsTableWrapper.getNoteById(NOTE_ID)).thenReturn(note)
        whenever(commentsStore.getCommentByLocalSiteAndRemoteId(LOCAL_SITE_ID, REMOTE_COMMENT_ID))
            .thenReturn(emptyList())
        // With no cache row the load resolves the post title the way the rs list does.
        whenever(commentsRsDataSource.fetchPostTitles(site, listOf(REMOTE_POST_ID))).thenReturn(emptyMap())
        whenever(commentsRsDataSource.fetchLikeState(site, REMOTE_COMMENT_ID)).thenReturn(null)

        viewModel.start(site, REMOTE_COMMENT_ID, NOTE_ID)

        assertThat(uiStates.last().isLiked).isTrue
    }

    @Test
    fun `like state prefers the cache row over the note when the server cannot be asked`() = test {
        // The cache row carries the like this app confirmed; the note carries whatever the last
        // successful note download said, and a failed download is indistinguishable from "not
        // liked" — so a note that never caught up must not outrank the row. In note mode with a
        // row to read, the note is therefore never asked at all.
        whenever(commentsStore.getCommentByLocalSiteAndRemoteId(LOCAL_SITE_ID, REMOTE_COMMENT_ID))
            .thenReturn(listOf(CACHED_COMMENT.copy(iLike = true)))
        whenever(commentsRsDataSource.fetchLikeState(site, REMOTE_COMMENT_ID)).thenReturn(null)

        viewModel.start(site, REMOTE_COMMENT_ID, NOTE_ID)

        assertThat(uiStates.last().isLiked).isTrue
        verify(notificationsTableWrapper, never()).getNoteById(NOTE_ID)
    }

    @Test
    fun `like state falls back to the cache row when the server state cannot be fetched`() = test {
        whenever(commentsStore.getCommentByLocalSiteAndRemoteId(LOCAL_SITE_ID, REMOTE_COMMENT_ID))
            .thenReturn(listOf(CACHED_COMMENT.copy(iLike = true)))
        whenever(commentsRsDataSource.fetchLikeState(site, REMOTE_COMMENT_ID)).thenReturn(null)

        viewModel.start(site, REMOTE_COMMENT_ID)

        assertThat(uiStates.last().isLiked).isTrue
    }

    @Test
    fun `a slow like state does not hold back the comment body`() = test {
        // Far longer than the bound the load puts on it, and than every other call in the load, so
        // the comment is ready while this one is still outstanding. It would also answer the
        // opposite of the cache row, so whose answer got rendered is unambiguous.
        whenever(commentsRsDataSource.fetchLikeState(site, REMOTE_COMMENT_ID)).doSuspendableAnswer {
            delay(LIKE_STATE_STALL_MS)
            false
        }
        whenever(commentsStore.getCommentByLocalSiteAndRemoteId(LOCAL_SITE_ID, REMOTE_COMMENT_ID))
            .thenReturn(listOf(CACHED_COMMENT.copy(iLike = true)))

        viewModel.start(site, REMOTE_COMMENT_ID)
        // Past the bound, but nowhere near the stalled request.
        advanceTimeBy(LIKE_STATE_STALL_MS / 2)

        // The body is up, carrying the cache row's answer rather than the server's.
        assertThat(uiStates.last().contentVisible).isTrue
        assertThat(uiStates.last().showProgress).isFalse
        assertThat(uiStates.last().isLiked).isTrue
    }

    @Test
    fun `a refresh does not revert a like confirmed while it was in flight`() = test {
        viewModel.start(site, REMOTE_COMMENT_ID)
        // The like lands after the refresh has already read the (pre-tap) like state, so the state
        // the refresh is carrying is older than the tap.
        whenever(commentsRsDataSource.getComment(eq(site), eq(REMOTE_COMMENT_ID), any()))
            .doSuspendableAnswer {
                viewModel.onLikeClicked()
                RS_COMMENT
            }

        viewModel.onCommentEdited()

        assertThat(uiStates.last().isLiked).isTrue
    }

    @Test
    fun `a refresh started while a like is in flight does not revert it`() = test {
        whenever(commentsRsDataSource.setCommentLiked(eq(site), eq(REMOTE_COMMENT_ID), any()))
            .doSuspendableAnswer {
                delay(LOAD_DELAY_MS)
                RsResult.Success
            }
        viewModel.start(site, REMOTE_COMMENT_ID)

        viewModel.onLikeClicked()
        // The refresh starts while the like is still in flight, so the like state it reads predates
        // the tap. Applying it would show a comment the server has liked as unliked.
        viewModel.onCommentEdited()
        advanceUntilIdle()

        assertThat(uiStates.last().isLiked).isTrue
    }

    @Test
    fun `a confirmed like is mirrored into the comment cache`() = test {
        viewModel.start(site, REMOTE_COMMENT_ID)

        viewModel.onLikeClicked()

        // The cache row is what [resolveIsLiked] falls back to when the server can't be asked, and
        // nothing else writes iLike now that liking has moved off FluxC.
        verify(commentsStore).likeCommentLocally(site, REMOTE_COMMENT_ID, true)
    }

    @Test
    fun `like state is not fetched on a site that cannot have comment likes`() = test {
        val selfHosted = SiteModel().apply {
            id = LOCAL_SITE_ID
            siteId = REMOTE_SITE_ID
        }
        whenever(commentsRsDataSource.getComment(eq(selfHosted), eq(REMOTE_COMMENT_ID), any())).thenReturn(RS_COMMENT)
        whenever(siteCapabilityChecker.canModerateComments(selfHosted)).thenReturn(true)

        viewModel.start(selfHosted, REMOTE_COMMENT_ID)

        verify(commentsRsDataSource, times(0)).fetchLikeState(eq(selfHosted), any())
        assertThat(uiStates.last().isLiked).isFalse
    }

    @Test
    fun `approving an unapproved comment tracks COMMENT_APPROVED for site comments`() = test {
        whenever(commentsRsDataSource.getComment(eq(site), eq(REMOTE_COMMENT_ID), any()))
            .thenReturn(UNAPPROVED_RS_COMMENT)
        viewModel.start(site, REMOTE_COMMENT_ID)

        viewModel.onApproveClicked()

        verify(analyticsUtilsWrapper)
            .trackCommentActionWithSiteDetails(Stat.COMMENT_APPROVED, AnalyticsCommentActionSource.SITE_COMMENTS, site)
    }

    @Test
    fun `unapproving an approved comment tracks COMMENT_UNAPPROVED`() = test {
        viewModel.start(site, REMOTE_COMMENT_ID)

        viewModel.onApproveClicked()

        verify(analyticsUtilsWrapper).trackCommentActionWithSiteDetails(
            Stat.COMMENT_UNAPPROVED, AnalyticsCommentActionSource.SITE_COMMENTS, site
        )
    }

    @Test
    fun `un-spamming restores rather than writing approved directly`() = test {
        // A bare status=approve write would publish a comment that was only ever pending; the
        // restore endpoint lets the server return it to whatever it was.
        whenever(commentsRsDataSource.getComment(eq(site), eq(REMOTE_COMMENT_ID), any()))
            .thenReturn(RS_COMMENT.copy(status = SPAM))
        val spammed = createViewModel()
        spammed.start(site, REMOTE_COMMENT_ID)

        spammed.onSpamClicked()

        verify(commentsRsDataSource).restore(site, REMOTE_COMMENT_ID)
        verify(commentsRsDataSource, never()).updateStatus(eq(site), eq(REMOTE_COMMENT_ID), eq(APPROVED))
    }

    @Test
    fun `restore applies the status the server reports, not an assumed approved`() = test {
        whenever(commentsRsDataSource.getComment(eq(site), eq(REMOTE_COMMENT_ID), any()))
            .thenReturn(RS_COMMENT.copy(status = TRASH))
        whenever(commentsRsDataSource.restore(site, REMOTE_COMMENT_ID))
            .thenReturn(RsRestoreResult.Success(UNAPPROVED))
        val trashed = createViewModel()
        val states = trashed.observeStates()
        trashed.start(site, REMOTE_COMMENT_ID)

        trashed.onRestoreClicked()

        assertThat(states.last().status).isEqualTo(UNAPPROVED)
    }

    @Test
    fun `a failed restore leaves the comment where it was`() = test {
        whenever(commentsRsDataSource.getComment(eq(site), eq(REMOTE_COMMENT_ID), any()))
            .thenReturn(RS_COMMENT.copy(status = TRASH))
        whenever(commentsRsDataSource.restore(site, REMOTE_COMMENT_ID)).thenReturn(RsRestoreResult.Error(null))
        val trashed = createViewModel()
        val states = trashed.observeStates()
        trashed.start(site, REMOTE_COMMENT_ID)

        trashed.onRestoreClicked()

        assertThat(states.last().status).isEqualTo(TRASH)
    }

    @Test
    fun `a moderation keeps the old status until the server confirms, so its button can spin`() = test {
        // Flipping the status first redrew the toolbar for the destination status in the same
        // frame, removing the tapped button before its spinner could ever show.
        viewModel.start(site, REMOTE_COMMENT_ID)
        whenever(commentsRsDataSource.updateStatus(site, REMOTE_COMMENT_ID, SPAM)).doSuspendableAnswer {
            delay(LOAD_DELAY_MS)
            RsResult.Success
        }

        viewModel.onSpamClicked()
        runCurrent()

        assertThat(uiStates.last().status).isEqualTo(APPROVED)
        assertThat(uiStates.last().pendingAction).isEqualTo(CommentModerationAction.SPAM)

        advanceUntilIdle()

        assertThat(uiStates.last().status).isEqualTo(SPAM)
        assertThat(uiStates.last().pendingAction).isNull()
    }

    @Test
    fun `a failed moderation never shows the destination status`() = test {
        viewModel.start(site, REMOTE_COMMENT_ID)
        whenever(commentsRsDataSource.updateStatus(site, REMOTE_COMMENT_ID, SPAM)).thenReturn(RsResult.Error(null))

        viewModel.onSpamClicked()
        advanceUntilIdle()

        assertThat(uiStates.map { it.status }).doesNotContain(SPAM)
        assertThat(uiStates.last().pendingAction).isNull()
    }

    @Test
    fun `the parent and reply count are fetched`() = test {
        whenever(commentsRsDataSource.getComment(eq(site), eq(REMOTE_COMMENT_ID), any()))
            .thenReturn(RS_COMMENT.copy(parentId = PARENT_COMMENT_ID))
        whenever(commentsRsDataSource.fetchReplyCount(site, REMOTE_COMMENT_ID)).thenReturn(3)

        viewModel.start(site, REMOTE_COMMENT_ID)
        advanceUntilIdle()

        verify(commentsRsDataSource).getComment(site, PARENT_COMMENT_ID)
        assertThat(uiStates.last().replyCount).isEqualTo(3)
    }

    @Test
    fun `the comment loads with the view context`() = test {
        viewModel.start(site, REMOTE_COMMENT_ID)
        advanceUntilIdle()

        verify(commentsRsDataSource).getComment(site, REMOTE_COMMENT_ID, withEditContext = false)
        verify(commentsRsDataSource, never()).getComment(site, REMOTE_COMMENT_ID, withEditContext = true)
    }

    @Test
    fun `a slow first load does not overwrite a refresh's reply count`() = test {
        var calls = 0
        whenever(commentsRsDataSource.fetchReplyCount(site, REMOTE_COMMENT_ID)).doSuspendableAnswer {
            if (calls++ == 0) {
                delay(LOAD_DELAY_MS)
                STALE_REPLY_COUNT
            } else {
                FRESH_REPLY_COUNT
            }
        }
        viewModel.start(site, REMOTE_COMMENT_ID)
        runCurrent()

        viewModel.onCommentEdited()
        advanceUntilIdle()

        assertThat(uiStates.last().replyCount).isEqualTo(FRESH_REPLY_COUNT)
    }

    @Test
    fun `non-moderators get no edit-context request when the author sheet opens`() = test {
        whenever(siteCapabilityChecker.canModerateComments(site)).thenReturn(false)
        viewModel.start(site, REMOTE_COMMENT_ID)
        advanceUntilIdle()

        viewModel.onAuthorInfoShown()
        advanceUntilIdle()

        verify(commentsRsDataSource, never()).getComment(site, REMOTE_COMMENT_ID, withEditContext = true)
    }

    @Test
    fun `opening the author sheet loads the comment count and bio once`() = test {
        whenever(commentsRsDataSource.getComment(site, REMOTE_COMMENT_ID, withEditContext = false))
            .thenReturn(RS_COMMENT.copy(authorId = AUTHOR_USER_ID))
        whenever(commentsRsDataSource.getComment(site, REMOTE_COMMENT_ID, withEditContext = true))
            .thenReturn(RS_COMMENT.copy(authorId = AUTHOR_USER_ID, authorEmail = "a@b.c"))
        whenever(commentsRsDataSource.fetchAuthorCommentCount(site, "a@b.c")).thenReturn(12)
        whenever(commentsRsDataSource.fetchUserBio(site, AUTHOR_USER_ID)).thenReturn("<p>Photographer</p>")
        viewModel.start(site, REMOTE_COMMENT_ID)
        advanceUntilIdle()

        viewModel.onAuthorInfoShown()
        advanceUntilIdle()
        viewModel.onAuthorInfoShown()
        advanceUntilIdle()

        val state = uiStates.last()
        assertThat(state.authorInfo.commentCount).isEqualTo(12)
        assertThat(state.authorInfo.bio).isEqualTo("Photographer")
        assertThat(state.authorInfo.isRegistered).isTrue
        assertThat(state.authorInfo.email).isEqualTo("a@b.c")
        verify(commentsRsDataSource, times(1)).fetchAuthorCommentCount(site, "a@b.c")
    }

    @Test
    fun `a refresh keeps the author details the sheet fetched while it was in flight`() = test {
        whenever(commentsRsDataSource.getComment(site, REMOTE_COMMENT_ID, withEditContext = true))
            .thenReturn(RS_COMMENT.copy(authorEmail = "a@b.c"))
        viewModel.start(site, REMOTE_COMMENT_ID)
        advanceUntilIdle()
        whenever(commentsRsDataSource.getComment(site, REMOTE_COMMENT_ID, withEditContext = false))
            .doSuspendableAnswer {
                delay(LOAD_DELAY_MS)
                RS_COMMENT
            }

        viewModel.onCommentEdited()
        viewModel.onAuthorInfoShown()
        advanceUntilIdle()

        assertThat(uiStates.last().authorInfo.email).isEqualTo("a@b.c")
    }

    @Test
    fun `a guest author gets no bio request and a pingback no account label`() = test {
        viewModel.start(site, REMOTE_COMMENT_ID)
        advanceUntilIdle()

        viewModel.onAuthorInfoShown()
        advanceUntilIdle()

        assertThat(uiStates.last().authorInfo.isRegistered).isFalse
        verify(commentsRsDataSource, never()).fetchUserBio(any(), any())

        whenever(commentsRsDataSource.getComment(eq(site), eq(REMOTE_COMMENT_ID), any()))
            .thenReturn(RS_COMMENT.copy(isPingback = true))
        viewModel.onCommentEdited()
        advanceUntilIdle()

        assertThat(uiStates.last().authorInfo.isRegistered).isNull()
    }

    @Test
    fun `restoring to pending still tracks UNTRASHED, not UNAPPROVED`() = test {
        // The stat reports where the comment came from; core can return it to pending, and
        // matching on APPROVED alone would file that as a plain unapprove.
        whenever(commentsRsDataSource.getComment(eq(site), eq(REMOTE_COMMENT_ID), any()))
            .thenReturn(RS_COMMENT.copy(status = TRASH))
        whenever(commentsRsDataSource.restore(site, REMOTE_COMMENT_ID))
            .thenReturn(RsRestoreResult.Success(UNAPPROVED))
        val trashed = createViewModel()
        trashed.start(site, REMOTE_COMMENT_ID)

        trashed.onRestoreClicked()

        verify(analyticsUtilsWrapper).trackCommentActionWithSiteDetails(
            Stat.COMMENT_UNTRASHED, AnalyticsCommentActionSource.SITE_COMMENTS, site
        )
    }

    @Test
    fun `deleting from the bin still tracks DELETED, not UNTRASHED`() = test {
        whenever(commentsRsDataSource.getComment(eq(site), eq(REMOTE_COMMENT_ID), any()))
            .thenReturn(RS_COMMENT.copy(status = TRASH))
        val trashed = createViewModel()
        trashed.start(site, REMOTE_COMMENT_ID)

        trashed.onDeletePermanentlyClicked()

        verify(analyticsUtilsWrapper).trackCommentActionWithSiteDetails(
            Stat.COMMENT_DELETED, AnalyticsCommentActionSource.SITE_COMMENTS, site
        )
    }

    @Test
    fun `a custom status label does not outlive the status it described`() = test {
        whenever(commentsRsDataSource.getComment(eq(site), eq(REMOTE_COMMENT_ID), any()))
            .thenReturn(RS_COMMENT.copy(status = CommentStatus.ALL, rawStatus = "archived"))
        val custom = createViewModel()
        val states = custom.observeStates()
        custom.start(site, REMOTE_COMMENT_ID)

        custom.onSpamClicked()

        assertThat(states.last().status).isEqualTo(SPAM)
        assertThat(states.last().customStatusLabel).isEmpty()
    }

    @Test
    fun `a status the app does not model is carried through for display`() = test {
        whenever(commentsRsDataSource.getComment(eq(site), eq(REMOTE_COMMENT_ID), any()))
            .thenReturn(RS_COMMENT.copy(status = CommentStatus.ALL, rawStatus = "archived"))

        val custom = createViewModel()
        val states = custom.observeStates()
        custom.start(site, REMOTE_COMMENT_ID)

        assertThat(states.last().customStatusLabel).isEqualTo("archived")
    }

    @Test
    fun `spamming tracks COMMENT_SPAMMED and un-spamming tracks COMMENT_UNSPAMMED`() = test {
        viewModel.start(site, REMOTE_COMMENT_ID)
        viewModel.onSpamClicked()
        verify(analyticsUtilsWrapper)
            .trackCommentActionWithSiteDetails(Stat.COMMENT_SPAMMED, AnalyticsCommentActionSource.SITE_COMMENTS, site)

        whenever(commentsRsDataSource.getComment(eq(site), eq(REMOTE_COMMENT_ID), any()))
            .thenReturn(RS_COMMENT.copy(status = SPAM))
        val spammedViewModel = createViewModel()
        spammedViewModel.start(site, REMOTE_COMMENT_ID)
        spammedViewModel.onSpamClicked()
        verify(analyticsUtilsWrapper)
            .trackCommentActionWithSiteDetails(Stat.COMMENT_UNSPAMMED, AnalyticsCommentActionSource.SITE_COMMENTS, site)
    }

    @Test
    fun `trashing tracks COMMENT_TRASHED and un-trashing tracks COMMENT_UNTRASHED`() = test {
        viewModel.start(site, REMOTE_COMMENT_ID)
        viewModel.onTrashClicked()
        verify(analyticsUtilsWrapper)
            .trackCommentActionWithSiteDetails(Stat.COMMENT_TRASHED, AnalyticsCommentActionSource.SITE_COMMENTS, site)

        whenever(commentsRsDataSource.getComment(eq(site), eq(REMOTE_COMMENT_ID), any()))
            .thenReturn(RS_COMMENT.copy(status = TRASH))
        val trashedViewModel = createViewModel()
        trashedViewModel.start(site, REMOTE_COMMENT_ID)
        trashedViewModel.onTrashClicked()
        verify(analyticsUtilsWrapper)
            .trackCommentActionWithSiteDetails(Stat.COMMENT_UNTRASHED, AnalyticsCommentActionSource.SITE_COMMENTS, site)
    }

    @Test
    fun `deleting permanently tracks COMMENT_DELETED`() = test {
        viewModel.start(site, REMOTE_COMMENT_ID)

        viewModel.onDeletePermanentlyClicked()

        verify(analyticsUtilsWrapper)
            .trackCommentActionWithSiteDetails(Stat.COMMENT_DELETED, AnalyticsCommentActionSource.SITE_COMMENTS, site)
    }

    @Test
    fun `liking tracks COMMENT_LIKED and unliking tracks COMMENT_UNLIKED`() = test {
        viewModel.start(site, REMOTE_COMMENT_ID)
        viewModel.onLikeClicked()
        verify(analyticsUtilsWrapper)
            .trackCommentActionWithSiteDetails(Stat.COMMENT_LIKED, AnalyticsCommentActionSource.SITE_COMMENTS, site)

        whenever(commentsRsDataSource.fetchLikeState(site, REMOTE_COMMENT_ID)).thenReturn(true)
        val likedViewModel = createViewModel()
        likedViewModel.start(site, REMOTE_COMMENT_ID)
        likedViewModel.onLikeClicked()
        verify(analyticsUtilsWrapper)
            .trackCommentActionWithSiteDetails(Stat.COMMENT_UNLIKED, AnalyticsCommentActionSource.SITE_COMMENTS, site)
    }

    @Test
    fun `opening the editor tracks COMMENT_EDITOR_OPENED`() = test {
        viewModel.start(site, REMOTE_COMMENT_ID)

        viewModel.onEditClicked()

        verify(analyticsUtilsWrapper).trackCommentActionWithSiteDetails(
            Stat.COMMENT_EDITOR_OPENED, AnalyticsCommentActionSource.SITE_COMMENTS, site
        )
    }

    @Test
    fun `a successful reply tracks the reply with the post and comment ids`() = test {
        viewModel.start(site, REMOTE_COMMENT_ID)

        viewModel.onReplyClicked("nice post")

        verify(analyticsUtilsWrapper).trackCommentReplyWithDetails(
            eq(false),
            eq(site),
            check {
                assertThat(it.remotePostId).isEqualTo(REMOTE_POST_ID)
                assertThat(it.remoteCommentId).isEqualTo(REMOTE_COMMENT_ID)
            },
            eq(AnalyticsCommentActionSource.SITE_COMMENTS)
        )
    }

    @Test
    fun `replying to an unapproved comment tracks the implicit approve`() = test {
        whenever(commentsRsDataSource.getComment(eq(site), eq(REMOTE_COMMENT_ID), any()))
            .thenReturn(UNAPPROVED_RS_COMMENT)
        viewModel.start(site, REMOTE_COMMENT_ID)

        viewModel.onReplyClicked("nice post")

        verify(analyticsUtilsWrapper).trackCommentActionWithSiteDetails(
            Stat.COMMENT_APPROVED, AnalyticsCommentActionSource.SITE_COMMENTS, site
        )
    }

    @Test
    fun `a note-mode reply tracks with the notifications source`() = test {
        viewModel.start(site, REMOTE_COMMENT_ID, NOTE_ID)

        viewModel.onReplyClicked("nice post")

        verify(analyticsUtilsWrapper).trackCommentReplyWithDetails(
            eq(false), eq(site), any(), eq(AnalyticsCommentActionSource.NOTIFICATIONS)
        )
    }

    @Test
    fun `note-mode actions track with the notifications source`() = test {
        viewModel.start(site, REMOTE_COMMENT_ID, NOTE_ID)

        viewModel.onApproveClicked()

        verify(analyticsUtilsWrapper).trackCommentActionWithSiteDetails(
            Stat.COMMENT_UNAPPROVED, AnalyticsCommentActionSource.NOTIFICATIONS, site
        )
    }

    @Test
    fun `a failed moderation does not track an analytics event`() = test {
        whenever(commentsRsDataSource.updateStatus(eq(site), eq(REMOTE_COMMENT_ID), any()))
            .thenReturn(RsResult.Error("nope"))
        viewModel.start(site, REMOTE_COMMENT_ID)

        viewModel.onApproveClicked()

        verifyNoInteractions(analyticsUtilsWrapper)
    }

    private fun createViewModel() = UnifiedCommentDetailsViewModel(
        mainDispatcher = testDispatcher(),
        bgDispatcher = testDispatcher(),
        commentsRsDataSource = commentsRsDataSource,
        commentsStore = commentsStore,
        siteCapabilityChecker = siteCapabilityChecker,
        localCommentCacheUpdateHandler = localCommentCacheUpdateHandler,
        networkUtilsWrapper = networkUtilsWrapper,
        resourceProvider = resourceProvider,
        notificationsActionsWrapper = notificationsActionsWrapper,
        notificationsTableWrapper = notificationsTableWrapper,
        analyticsUtilsWrapper = analyticsUtilsWrapper
    )

    /** Collects ui states from a ViewModel created inside a test, which [setupObservers] misses. */
    private fun UnifiedCommentDetailsViewModel.observeStates(): List<CommentDetailsUiState> {
        val states = mutableListOf<CommentDetailsUiState>()
        uiState.observeForever { states.add(it) }
        return states
    }

    private fun setupObservers() {
        uiStates.clear()
        uiActionEvents.clear()
        snackbarMessages.clear()
        moderatedStatuses.clear()

        viewModel.uiState.observeForever { uiStates.add(it) }
        viewModel.uiActionEvent.observeForever { it.applyIfNotHandled { uiActionEvents.add(this) } }
        viewModel.onSnackbarMessage.observeForever { it.applyIfNotHandled { snackbarMessages.add(this) } }
        viewModel.commentModerated.observeForever { it.applyIfNotHandled { moderatedStatuses.add(this) } }
    }

    companion object {
        private const val LOCAL_SITE_ID = 123
        private const val REMOTE_SITE_ID = 456L
        private const val LOCAL_COMMENT_ID = 1000
        private const val REMOTE_COMMENT_ID = 4321L
        private const val REMOTE_POST_ID = 99L
        private const val LOAD_DELAY_MS = 1000L

        /** Comfortably past the load's own like-state bound. */
        private const val LIKE_STATE_STALL_MS = 60_000L
        private const val STALE_REPLY_COUNT = 5
        private const val FRESH_REPLY_COUNT = 2
        private const val PARENT_COMMENT_ID = 777L
        private const val NOTE_ID = "note_5555"

        private val RS_COMMENT = RsComment(
            remoteCommentId = REMOTE_COMMENT_ID,
            authorName = "authorName",
            authorAvatarUrl = "",
            dateGmt = Date(0),
            contentHtml = "content",
            url = "",
            postId = REMOTE_POST_ID,
            status = APPROVED
        )

        private const val AUTHOR_USER_ID = 5L

        private val UNAPPROVED_RS_COMMENT = RS_COMMENT.copy(status = UNAPPROVED)

        private val CACHED_COMMENT = CommentEntity(
            id = LOCAL_COMMENT_ID.toLong(),
            remoteCommentId = REMOTE_COMMENT_ID,
            remotePostId = REMOTE_POST_ID,
            authorId = 4,
            localSiteId = LOCAL_SITE_ID,
            remoteSiteId = REMOTE_SITE_ID,
            authorUrl = "authorUrl",
            authorName = "authorName",
            authorEmail = "authorEmail",
            authorProfileImageUrl = null,
            postTitle = "postTitle",
            status = "approved",
            datePublished = null,
            publishedTimestamp = 0,
            content = "content",
            url = null,
            hasParent = false,
            parentId = 0,
            iLike = false
        )
    }
}
