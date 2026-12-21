package org.wordpress.android.ui.notifications

import android.content.Context
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.withContext
import org.wordpress.android.R
import org.wordpress.android.datasets.wrappers.NotificationsTableWrapper
import org.wordpress.android.datasets.wrappers.ReaderPostTableWrapper
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.fluxc.store.AccountStore
import org.wordpress.android.fluxc.store.CommentsStore
import org.wordpress.android.fluxc.store.SiteStore
import org.wordpress.android.fluxc.utils.AppLogWrapper
import org.wordpress.android.models.Note
import org.wordpress.android.models.Notification.PostLike
import org.wordpress.android.modules.BG_THREAD
import org.wordpress.android.modules.UI_THREAD
import org.wordpress.android.push.GCMMessageHandler
import org.wordpress.android.ui.comments.unified.CommentsRsDataSource
import org.wordpress.android.ui.comments.unified.CommentsRsDataSource.RsResult
import org.wordpress.android.ui.notifications.NotificationEvents.NotificationsChanged
import org.wordpress.android.ui.notifications.NotificationEvents.OnNoteCommentLikeChanged
import org.wordpress.android.ui.notifications.utils.NotificationsActionsWrapper
import org.wordpress.android.ui.notifications.utils.NotificationsUtilsWrapper
import org.wordpress.android.ui.prefs.AppPrefsWrapper
import org.wordpress.android.ui.reader.repository.FetchPostResult
import org.wordpress.android.ui.reader.repository.ReaderPostRepository
import org.wordpress.android.util.AppLog
import org.wordpress.android.util.EventBusWrapper
import org.wordpress.android.util.NetworkUtilsWrapper
import org.wordpress.android.util.ToastUtilsWrapper
import org.wordpress.android.viewmodel.Event
import org.wordpress.android.viewmodel.ScopedViewModel
import org.wordpress.android.widgets.AppReviewsManagerWrapper
import javax.inject.Inject
import javax.inject.Named

@HiltViewModel
class NotificationsListViewModel @Inject constructor(
    @Named(BG_THREAD) bgDispatcher: CoroutineDispatcher,
    @Named(UI_THREAD) private val mainDispatcher: CoroutineDispatcher,
    private val appPrefsWrapper: AppPrefsWrapper,
    private val gcmMessageHandler: GCMMessageHandler,
    private val networkUtilsWrapper: NetworkUtilsWrapper,
    private val toastUtilsWrapper: ToastUtilsWrapper,
    private val notificationsUtilsWrapper: NotificationsUtilsWrapper,
    private val appReviewsManagerWrapper: AppReviewsManagerWrapper,
    private val appLogWrapper: AppLogWrapper,
    private val siteStore: SiteStore,
    private val commentsRsDataSource: CommentsRsDataSource,
    private val commentsStore: CommentsStore,
    private val readerPostTableWrapper: ReaderPostTableWrapper,
    private val readerPostRepository: ReaderPostRepository,
    private val notificationsTableWrapper: NotificationsTableWrapper,
    private val notificationsActionsWrapper: NotificationsActionsWrapper,
    private val eventBusWrapper: EventBusWrapper,
    private val accountStore: AccountStore
) : ScopedViewModel(bgDispatcher) {
    private val _showJetpackPoweredBottomSheet = MutableLiveData<Event<Boolean>>()
    val showJetpackPoweredBottomSheet: LiveData<Event<Boolean>> = _showJetpackPoweredBottomSheet

    private val _updatedNote = MutableLiveData<Note>()
    val updatedNote: LiveData<Note> = _updatedNote

    val inlineActionEvents = MutableSharedFlow<InlineActionEvent>()

    val isNotificationsPermissionsWarningDismissed
        get() = appPrefsWrapper.notificationPermissionsWarningDismissed

    fun onNotificationsPermissionWarningDismissed() {
        appPrefsWrapper.notificationPermissionsWarningDismissed = true
    }

    fun resetNotificationsPermissionWarningDismissState() {
        appPrefsWrapper.notificationPermissionsWarningDismissed = false
    }

    fun markNoteAsRead(context: Context, notes: List<Note>) = launch {
        if (networkUtilsWrapper.isNetworkAvailable().not()) {
            withContext(mainDispatcher) {
                toastUtilsWrapper.showToast(R.string.error_network_connection)
            }
            return@launch
        }
        notes.filter { it.isUnread }
            .map {
                gcmMessageHandler.removeNotificationWithNoteIdFromSystemBar(context, it.id)
                it.apply { setRead() }
            }.takeIf { it.isNotEmpty() }?.let { notes ->
                // update the UI before the API request
                notificationsTableWrapper.saveNotes(notes, false)
                eventBusWrapper.post(NotificationsChanged())
                // mark notes as read, this might wait for a long time
                notificationsActionsWrapper.markNoteAsRead(notes)?.let { result ->
                    if (result.isError) {
                        appLogWrapper.e(AppLog.T.NOTIFS, "Failed to mark notes as read: ${result.error}")
                        // revert the UI changes and display the error message
                        val revertedNotes = notes.map { it.apply { setUnread() } }
                        notificationsTableWrapper.saveNotes(revertedNotes, false)
                        eventBusWrapper.post(NotificationsChanged())
                        withContext(mainDispatcher) {
                            toastUtilsWrapper.showToast(R.string.error_generic)
                        }
                    }
                }
            }
    }

    fun likeComment(note: Note, liked: Boolean) = launch {
        val site = siteStore.getSiteBySiteId(note.siteId.toLong()) ?: SiteModel().apply {
            siteId = note.siteId.toLong()
            setIsWPCom(true)
        }
        note.setLikedComment(liked)
        _updatedNote.postValue(note)
        // for updating the UI in other tabs
        eventBusWrapper.postSticky(OnNoteCommentLikeChanged(note, liked))
        // Comment likes are a WordPress.com-only endpoint, so this goes through the same
        // wordpress-rs action the comment detail screen uses rather than FluxC. See CMM-2939.
        val result = commentsRsDataSource.setCommentLiked(site, note.commentId, liked)
        if (result is RsResult.Success) {
            notificationsTableWrapper.saveNote(note)
            mirrorLikeToCache(site, note.commentId, liked)
        }
    }

    /**
     * Mirrors a confirmed like into the FluxC cache, as the old `CommentsStore.likeComment` did on
     * its way through. The rs call writes nothing locally, and the legacy comment detail still
     * renders the cached `iLike`, so without this it shows a liked comment as unliked. See
     * CMM-2939.
     *
     * A no-op when the comment isn't cached, including for the fabricated site above, whose local
     * id matches no row.
     */
    private suspend fun mirrorLikeToCache(site: SiteModel, remoteCommentId: Long, liked: Boolean) {
        val cached = commentsStore.getCommentByLocalSiteAndRemoteId(site.id, remoteCommentId)
            .firstOrNull() ?: return
        commentsStore.updateComment(false, cached.id, cached.copy(iLike = liked))
    }

    fun openNote(
        noteId: String?,
        openInTheReader: (siteId: Long, postId: Long, commentId: Long) -> Unit,
        openDetailView: () -> Unit
    ) {
        val note = noteId?.let { notificationsUtilsWrapper.getNoteById(noteId) }
        note?.let { appReviewsManagerWrapper.onNotificationReceived(it) }
        if (note != null && note.isCommentType && !note.canModerate()) {
            val readerPost = readerPostTableWrapper.getBlogPost(note.siteId.toLong(), note.postId.toLong(), false)
            if (readerPost != null) {
                openInTheReader(note.siteId.toLong(), note.postId.toLong(), note.commentId)
            } else {
                // the callbacks start activities, so they run on the main thread
                launch(mainDispatcher) {
                    val result = readerPostRepository.fetchPost(note.siteId.toLong(), note.postId.toLong())
                    if (result is FetchPostResult.Failure) {
                        appLogWrapper.w(AppLog.T.NOTIFS, "Failed to fetch post for comment: ${result.statusCode}")
                        openDetailView()
                    } else {
                        openInTheReader(note.siteId.toLong(), note.postId.toLong(), note.commentId)
                    }
                }
            }
        } else {
            openDetailView()
        }
    }

    fun likePost(note: Note, liked: Boolean) = launch {
        note.setLikedPost(liked)
        _updatedNote.postValue(note)
        // for updating the UI in other tabs
        eventBusWrapper.postSticky(NotificationEvents.OnNotePostLikeChanged(note, liked))
        val post = readerPostTableWrapper.getBlogPost(note.siteId.toLong(), note.postId.toLong(), true)
        // saving the note is part of the like, so it isn't skipped if the screen goes away mid-request
        withContext(NonCancellable) {
            val success = readerPostRepository.likePostRemote(
                post = post,
                blogId = note.siteId.toLong(),
                postId = note.postId.toLong(),
                like = liked,
                wpComUserId = accountStore.account.userId
            )
            if (success) {
                notificationsTableWrapper.saveNote(note)
                if (post == null) {
                    // sync post from server
                    readerPostRepository.fetchPost(note.siteId.toLong(), note.postId.toLong())
                }
            }
        }
    }

    sealed class InlineActionEvent {
        data class SharePostButtonTapped(val notification: PostLike) : InlineActionEvent()
        class LikeCommentButtonTapped(val note: Note, val liked: Boolean) : InlineActionEvent()
        class LikePostButtonTapped(val note: Note, val liked: Boolean) : InlineActionEvent()

        companion object {
            const val KEY_INLINE_ACTION = "inline_action"
        }
    }
}
