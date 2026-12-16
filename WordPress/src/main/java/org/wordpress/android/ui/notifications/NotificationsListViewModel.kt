package org.wordpress.android.ui.notifications

import android.content.Context
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.greenrobot.eventbus.Subscribe
import org.greenrobot.eventbus.ThreadMode
import org.wordpress.android.R
import org.wordpress.android.datasets.wrappers.NotificationsTableWrapper
import org.wordpress.android.datasets.wrappers.ReaderPostTableWrapper
import org.wordpress.android.fluxc.model.CommentStatus
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.fluxc.store.AccountStore
import org.wordpress.android.fluxc.store.CommentsStore
import org.wordpress.android.fluxc.store.SiteStore
import org.wordpress.android.fluxc.utils.AppLogWrapper
import org.wordpress.android.models.Note
import org.wordpress.android.models.Notification
import org.wordpress.android.models.Notification.PostLike
import org.wordpress.android.modules.BG_THREAD
import org.wordpress.android.modules.UI_THREAD
import org.wordpress.android.push.GCMMessageHandler
import org.wordpress.android.ui.notifications.NotificationEvents.NoteLikeOrModerationStatusChanged
import org.wordpress.android.ui.notifications.NotificationEvents.NotificationsChanged
import org.wordpress.android.ui.notifications.NotificationEvents.NotificationsRefreshCompleted
import org.wordpress.android.ui.notifications.NotificationEvents.NotificationsRefreshError
import org.wordpress.android.ui.notifications.NotificationEvents.NotificationsUnseenStatus
import org.wordpress.android.ui.notifications.NotificationEvents.OnNoteCommentLikeChanged
import org.wordpress.android.ui.notifications.NotificationEvents.OnNotePostLikeChanged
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

@Suppress("TooManyFunctions")
@HiltViewModel
class NotificationsListViewModel @Inject constructor(
    @Named(BG_THREAD) private val bgDispatcher: CoroutineDispatcher,
    @Named(UI_THREAD) private val mainDispatcher: CoroutineDispatcher,
    private val appPrefsWrapper: AppPrefsWrapper,
    private val gcmMessageHandler: GCMMessageHandler,
    private val networkUtilsWrapper: NetworkUtilsWrapper,
    private val toastUtilsWrapper: ToastUtilsWrapper,
    private val notificationsUtilsWrapper: NotificationsUtilsWrapper,
    private val appReviewsManagerWrapper: AppReviewsManagerWrapper,
    private val appLogWrapper: AppLogWrapper,
    private val siteStore: SiteStore,
    private val commentStore: CommentsStore,
    private val readerPostTableWrapper: ReaderPostTableWrapper,
    private val readerPostRepository: ReaderPostRepository,
    private val notificationsTableWrapper: NotificationsTableWrapper,
    private val notificationsActionsWrapper: NotificationsActionsWrapper,
    private val eventBusWrapper: EventBusWrapper,
    private val accountStore: AccountStore
) : ScopedViewModel(bgDispatcher) {
    private val _showJetpackPoweredBottomSheet = MutableLiveData<Event<Boolean>>()
    val showJetpackPoweredBottomSheet: LiveData<Event<Boolean>> = _showJetpackPoweredBottomSheet

    private val _uiState = MutableStateFlow(NotificationsListUiState())
    val uiState: StateFlow<NotificationsListUiState> = _uiState.asStateFlow()

    /** Share taps, which need an Activity to start the share sheet */
    val shareEvents = MutableSharedFlow<PostLike>(extraBufferCapacity = 1)

    private var reloadJob: Job? = null
    private var isStarted = false

    val isNotificationsPermissionsWarningDismissed
        get() = appPrefsWrapper.notificationPermissionsWarningDismissed

    fun onNotificationsPermissionWarningDismissed() {
        appPrefsWrapper.notificationPermissionsWarningDismissed = true
    }

    fun resetNotificationsPermissionWarningDismissState() {
        appPrefsWrapper.notificationPermissionsWarningDismissed = false
    }

    /** Loads the stored notes and starts listening for changes; later calls do nothing */
    fun start() {
        if (isStarted) return
        isStarted = true
        eventBusWrapper.register(this)
        reloadLocalNotes()
    }

    override fun onCleared() {
        if (isStarted) eventBusWrapper.unregister(this)
        super.onCleared()
    }

    /** Called as a remote fetch starts, or is skipped because there's no network */
    fun onRefreshStarted(isFetching: Boolean) {
        _uiState.update { it.copy(isRefreshing = isFetching) }
    }

    fun onSearchOpened() {
        _uiState.update { it.copy(isSearchActive = true) }
    }

    fun onSearchClosed() {
        _uiState.update { it.copy(isSearchActive = false, query = "") }
    }

    fun onQueryChanged(query: String) {
        _uiState.update { it.copy(query = query) }
    }

    fun onNewNotificationsSeen() {
        _uiState.update { it.copy(hasNewNotifications = false) }
    }

    /** The notes the given filter shows, after the search query, for marking them read */
    fun notesFor(filter: Filter): List<Note> = uiState.value.rowsFor(filter).map { it.note }

    private fun reloadLocalNotes() {
        reloadJob?.cancel()
        reloadJob = launch {
            setNotes(notificationsTableWrapper.getLatestNotes())
        }
    }

    private fun setNotes(notes: List<Note>) {
        val rows = notes.sortedByDescending { it.timestamp }.map { it.toRow() }
        _uiState.update { it.copy(rows = rows, isLoaded = true) }
    }

    private fun replaceRow(note: Note) {
        _uiState.update { state ->
            state.copy(rows = state.rows.map { if (it.noteId == note.id) note.toRow() else it })
        }
    }

    private fun Note.toRow() = NoteRowUiModel(
        note = this,
        noteId = id,
        subject = subject?.optString("text").orEmpty().trim(),
        noticon = commentSubjectNoticon.takeIf { it.isNotEmpty() },
        snippet = commentSubject?.takeIf { it.isNotEmpty() },
        avatarUrls = avatarUrls(),
        isUnread = isUnread,
        timeGroup = Note.getTimeGroupForTimestamp(timestamp),
        action = inlineAction()
    )

    /** One avatar, or up to three for the notes that gather several people, in the order they're drawn */
    private fun Note.avatarUrls(): List<String> {
        val urls = iconURLs
        val showsMultiple = (isFollowType || isLikeType || isCommentLikeType) && urls != null && urls.size > 1
        return if (showsMultiple) {
            requireNotNull(urls).take(MAX_AVATARS).reversed()
        } else {
            listOf(iconURL)
        }
    }

    private fun Note.inlineAction(): NoteRowAction? = when (val notification = Notification.from(this)) {
        Notification.Comment -> if (canLikeComment()) NoteRowAction.LikeComment(hasLikedComment()) else null
        Notification.NewPost -> if (canLikePost()) NoteRowAction.LikePost(hasLikedPost()) else null
        is PostLike -> NoteRowAction.Share(notification)
        Notification.Unknown -> null
    }

    fun onModerationResult(noteId: String, status: CommentStatus) = launch {
        notificationsTableWrapper.getNoteById(noteId)?.let { note ->
            note.localStatus = status.toString()
            notificationsTableWrapper.saveNote(note)
            eventBusWrapper.post(NotificationsChanged())
        }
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

    fun onInlineActionTapped(row: NoteRowUiModel) {
        when (val action = row.action) {
            is NoteRowAction.LikeComment -> likeComment(row.note, !action.liked)
            is NoteRowAction.LikePost -> likePost(row.note, !action.liked)
            is NoteRowAction.Share -> shareEvents.tryEmit(action.notification)
            null -> Unit
        }
    }

    fun likeComment(note: Note, liked: Boolean) = launch {
        val site = siteStore.getSiteBySiteId(note.siteId.toLong()) ?: SiteModel().apply {
            siteId = note.siteId.toLong()
            setIsWPCom(true)
        }
        note.setLikedComment(liked)
        replaceRow(note)
        // for updating the UI in other screens showing this note
        eventBusWrapper.postSticky(OnNoteCommentLikeChanged(note, liked))
        val result = commentStore.likeComment(site, note.commentId, null, liked)
        if (result.isError.not()) {
            notificationsTableWrapper.saveNote(note)
        }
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
        replaceRow(note)
        // for updating the UI in other screens showing this note
        eventBusWrapper.postSticky(OnNotePostLikeChanged(note, liked))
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

    @Subscribe(sticky = true, threadMode = ThreadMode.MAIN)
    fun onEventMainThread(event: NotificationsChanged) {
        reloadLocalNotes()
        if (event.hasUnseenNotes) {
            _uiState.update { it.copy(hasNewNotifications = true) }
        }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    fun onEventMainThread(event: NotificationsRefreshCompleted) {
        _uiState.update { it.copy(isRefreshing = false) }
        launch { setNotes(event.notes) }
    }

    @Suppress("UNUSED_PARAMETER")
    @Subscribe(threadMode = ThreadMode.MAIN)
    fun onEventMainThread(event: NotificationsRefreshError) {
        _uiState.update { it.copy(isRefreshing = false) }
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    fun onEventMainThread(event: NotificationsUnseenStatus) {
        // false is also posted when the tab is shown, which is what hides the badge and the pill
        if (!event.hasUnseenNotes) {
            _uiState.update { it.copy(hasNewNotifications = false) }
        }
    }

    @Subscribe(sticky = true, threadMode = ThreadMode.MAIN)
    fun onEventMainThread(event: NoteLikeOrModerationStatusChanged) {
        launch {
            notificationsActionsWrapper.downloadNoteAndUpdateDB(event.noteId)
            eventBusWrapper.removeStickyEvent(event)
        }
    }

    @Subscribe(sticky = true, threadMode = ThreadMode.MAIN)
    fun onEventMainThread(event: OnNoteCommentLikeChanged) {
        replaceRow(event.note)
    }

    @Subscribe(sticky = true, threadMode = ThreadMode.MAIN)
    fun onEventMainThread(event: OnNotePostLikeChanged) {
        replaceRow(event.note.apply { setLikedPost(event.liked) })
    }

    companion object {
        private const val MAX_AVATARS = 3
    }
}

data class NotificationsListUiState(
    /** Every stored note, newest first; each filter page picks its own */
    val rows: List<NoteRowUiModel> = emptyList(),
    /** Whether the stored notes have been read at least once, so an empty list means there are none */
    val isLoaded: Boolean = false,
    val isRefreshing: Boolean = false,
    val isSearchActive: Boolean = false,
    val query: String = "",
    /** New notes arrived while the list was open, which shows the pill when the top is scrolled away */
    val hasNewNotifications: Boolean = false,
) {
    fun rowsFor(filter: Filter): List<NoteRowUiModel> =
        rows.filter { it.note.matches(filter) && it.note.matchesQuery(query) }
}

data class NoteRowUiModel(
    val note: Note,
    val noteId: String,
    val subject: String,
    val noticon: String?,
    val snippet: String?,
    val avatarUrls: List<String>,
    val isUnread: Boolean,
    val timeGroup: Note.NoteTimeGroup,
    val action: NoteRowAction?,
)

sealed interface NoteRowAction {
    data class LikeComment(val liked: Boolean) : NoteRowAction
    data class LikePost(val liked: Boolean) : NoteRowAction
    data class Share(val notification: PostLike) : NoteRowAction
}
