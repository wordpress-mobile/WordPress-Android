package org.wordpress.android.ui.notifications

import android.content.Context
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
import org.wordpress.android.ui.notifications.adapters.Filter
import org.wordpress.android.ui.notifications.utils.NotificationsActionsWrapper
import org.wordpress.android.ui.notifications.utils.NotificationsUtilsWrapper
import org.wordpress.android.ui.prefs.AppPrefsWrapper
import org.wordpress.android.ui.reader.repository.FetchPostResult
import org.wordpress.android.ui.reader.repository.ReaderPostRepository
import org.wordpress.android.util.AppLog
import org.wordpress.android.util.EventBusWrapper
import org.wordpress.android.util.NetworkUtilsWrapper
import org.wordpress.android.util.ToastUtilsWrapper
import org.wordpress.android.viewmodel.ScopedViewModel
import org.wordpress.android.widgets.AppReviewsManagerWrapper
import javax.inject.Inject
import javax.inject.Named

@Suppress("TooManyFunctions")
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
    private val commentStore: CommentsStore,
    private val readerPostTableWrapper: ReaderPostTableWrapper,
    private val readerPostRepository: ReaderPostRepository,
    private val notificationsTableWrapper: NotificationsTableWrapper,
    private val notificationsActionsWrapper: NotificationsActionsWrapper,
    private val eventBusWrapper: EventBusWrapper,
    private val accountStore: AccountStore
) : ScopedViewModel(bgDispatcher) {
    private val _uiState = MutableStateFlow(NotificationsListUiState())
    val uiState: StateFlow<NotificationsListUiState> = _uiState.asStateFlow()

    /** Share taps, which need an Activity to start the share sheet */
    val shareEvents = MutableSharedFlow<PostLike>(extraBufferCapacity = 1)

    /** Counts the loads, which run in parallel, so only the newest one's rows are shown; main thread only */
    private var loadGeneration = 0

    /** Set when a refresh finishes, so whichever load lands next also ends the refresh; main thread only */
    private var isRefreshDone = false

    val isNotificationsPermissionsWarningDismissed
        get() = appPrefsWrapper.notificationPermissionsWarningDismissed

    fun onNotificationsPermissionWarningDismissed() {
        appPrefsWrapper.notificationPermissionsWarningDismissed = true
    }

    fun resetNotificationsPermissionWarningDismissState() {
        appPrefsWrapper.notificationPermissionsWarningDismissed = false
    }

    /** Listens for changes only while the list is visible; the sticky events catch it up when it returns */
    fun onStart() {
        eventBusWrapper.register(this)
        reloadLocalNotes()
    }

    fun onStop() {
        eventBusWrapper.unregister(this)
    }

    /** Called as a remote fetch starts, or is skipped because there's no network */
    fun onRefreshStarted(isFetching: Boolean) {
        isRefreshDone = !isFetching
        _uiState.update { it.copy(isRefreshing = isFetching) }
    }

    fun onNewNotificationsSeen() {
        _uiState.update { it.copy(hasNewNotifications = false) }
    }

    /** The notes the given filter shows, for marking them read */
    fun notesFor(filter: Filter): List<Note> = uiState.value.rowsFor(filter).map { it.note }

    private fun reloadLocalNotes() = loadNotes { notificationsTableWrapper.getLatestNotes() }

    /**
     * Reads notes in the background and shows them, unless a newer load started meanwhile. A finished refresh ends
     * in the same update as the rows, so the empty state can't flash between the two.
     */
    private fun loadNotes(read: () -> List<Note>) {
        val generation = ++loadGeneration
        launch {
            // the list is keyed by note id, so a repeated id would crash it; Note.timestamp parses a date, so
            // read it once
            val rows = read().distinctBy { it.id }
                .map { it to it.timestamp }
                .sortedByDescending { it.second }
                .map { (note, timestamp) -> note.toRow(timestamp) }
            withContext(mainDispatcher) {
                if (generation == loadGeneration) {
                    _uiState.update {
                        it.copy(rows = rows, isLoaded = true, isRefreshing = it.isRefreshing && !isRefreshDone)
                    }
                }
            }
        }
    }

    private fun replaceRow(note: Note) {
        _uiState.update { state ->
            state.copy(rows = state.rows.map { if (it.noteId == note.id) note.toRow() else it })
        }
    }

    private fun Note.toRow(timestamp: Long = this.timestamp) = NoteRowUiModel(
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
            // read the note rather than the row, which may not have caught up with a tap just before this one
            is NoteRowAction.LikeComment -> likeComment(row.note, !row.note.hasLikedComment())
            is NoteRowAction.LikePost -> likePost(row.note, !row.note.hasLikedPost())
            is NoteRowAction.Share -> shareEvents.tryEmit(action.notification)
            null -> Unit
        }
    }

    fun likeComment(note: Note, liked: Boolean): Job {
        // changed before launching, so a second tap sees the new state
        note.setLikedComment(liked)
        replaceRow(note)
        return launch { saveCommentLike(note, liked) }
    }

    private suspend fun saveCommentLike(note: Note, liked: Boolean) {
        val site = siteStore.getSiteBySiteId(note.siteId.toLong()) ?: SiteModel().apply {
            siteId = note.siteId.toLong()
            setIsWPCom(true)
        }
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

    fun likePost(note: Note, liked: Boolean): Job {
        // changed before launching, so a second tap sees the new state
        note.setLikedPost(liked)
        replaceRow(note)
        return launch { saveLikePost(note, liked) }
    }

    private suspend fun saveLikePost(note: Note, liked: Boolean) {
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
        isRefreshDone = true
        loadNotes { event.notes }
    }

    @Suppress("UNUSED_PARAMETER")
    @Subscribe(threadMode = ThreadMode.MAIN)
    fun onEventMainThread(event: NotificationsRefreshError) {
        isRefreshDone = true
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

    /** Posted by the legacy comment detail when a comment is liked there */
    @Subscribe(sticky = true, threadMode = ThreadMode.MAIN)
    fun onEventMainThread(event: OnNoteCommentLikeChanged) {
        replaceRow(event.note)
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
    /** New notes arrived while the list was open, which shows the pill when the top is scrolled away */
    val hasNewNotifications: Boolean = false,
) {
    fun rowsFor(filter: Filter): List<NoteRowUiModel> = rows.filter { it.note.matches(filter) }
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
