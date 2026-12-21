package org.wordpress.android.ui.comments.unified

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.wordpress.android.R
import org.wordpress.android.analytics.AnalyticsTracker.Stat
import org.wordpress.android.datasets.wrappers.NotificationsTableWrapper
import org.wordpress.android.fluxc.model.CommentModel
import org.wordpress.android.fluxc.model.CommentStatus
import org.wordpress.android.fluxc.model.CommentStatus.APPROVED
import org.wordpress.android.fluxc.model.CommentStatus.DELETED
import org.wordpress.android.fluxc.model.CommentStatus.SPAM
import org.wordpress.android.fluxc.model.CommentStatus.TRASH
import org.wordpress.android.fluxc.model.CommentStatus.UNAPPROVED
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.fluxc.persistence.comments.CommentsDao.CommentEntity
import org.wordpress.android.fluxc.store.CommentsStore
import org.wordpress.android.models.usecases.LocalCommentCacheUpdateHandler
import org.wordpress.android.modules.BG_THREAD
import org.wordpress.android.modules.UI_THREAD
import org.wordpress.android.ui.comments.unified.CommentDetailsActionEvent.Close
import org.wordpress.android.ui.comments.unified.CommentDetailsActionEvent.LaunchEditComment
import org.wordpress.android.ui.comments.unified.CommentDetailsActionEvent.OpenPostInReader
import org.wordpress.android.ui.comments.unified.CommentDetailsActionEvent.ReplySent
import org.wordpress.android.ui.comments.unified.CommentIdentifier.NotificationCommentIdentifier
import org.wordpress.android.ui.comments.unified.CommentIdentifier.SiteCommentIdentifier
import org.wordpress.android.ui.comments.unified.CommentsRsDataSource.RsComment
import org.wordpress.android.ui.comments.unified.CommentsRsDataSource.RsResult
import org.wordpress.android.ui.mysite.items.listitem.SiteCapabilityChecker
import org.wordpress.android.ui.notifications.utils.NotificationsActionsWrapper
import org.wordpress.android.ui.pages.SnackbarMessageHolder
import org.wordpress.android.ui.rs.RsDateFormatter
import org.wordpress.android.ui.utils.UiString
import org.wordpress.android.ui.utils.UiString.UiStringRes
import org.wordpress.android.ui.utils.UiString.UiStringText
import org.wordpress.android.util.HtmlUtils
import org.wordpress.android.util.NetworkUtilsWrapper
import org.wordpress.android.util.SiteUtils
import org.wordpress.android.util.analytics.AnalyticsUtils.AnalyticsCommentActionSource
import org.wordpress.android.util.analytics.AnalyticsUtilsWrapper
import org.wordpress.android.viewmodel.Event
import org.wordpress.android.viewmodel.ResourceProvider
import org.wordpress.android.viewmodel.ScopedViewModel
import javax.inject.Inject
import javax.inject.Named

/**
 * ViewModel for the unified comment detail screen.
 *
 * Loads and mutates the comment through wordpress-rs ([CommentsRsDataSource]) — view, moderation,
 * reply, edit and liking. One thing stays on FluxC:
 *  - **Keeping the FluxC-backed comment list in sync**: after each rs moderation we mirror the
 *    change into the local comment cache and poke [LocalCommentCacheUpdateHandler] so the (still
 *    FluxC) list reflects it. The cache row is also where the post title comes from.
 *
 * Likes take only half of that sync: [mirrorLikeToCache] writes the confirmed like into the cache
 * row (nothing else does, now that FluxC's like call is out of the path), but it skips the
 * [LocalCommentCacheUpdateHandler] poke because the list doesn't render like state anyway.
 *
 * **Note mode**: when [start] receives a `noteId` the comment was opened from a notification.
 * Every successful write then also refreshes the note DB (so the notifications list stays fresh)
 * and moderation additionally fires [commentModerated], which the host turns into the
 * notifications-list result extras. Edits use [NotificationCommentIdentifier] so the edit screen
 * refreshes the note too.
 */
class UnifiedCommentDetailsViewModel @Inject constructor(
    @Named(UI_THREAD) private val mainDispatcher: CoroutineDispatcher,
    @Named(BG_THREAD) private val bgDispatcher: CoroutineDispatcher,
    private val commentsRsDataSource: CommentsRsDataSource,
    private val commentsStore: CommentsStore,
    private val siteCapabilityChecker: SiteCapabilityChecker,
    private val localCommentCacheUpdateHandler: LocalCommentCacheUpdateHandler,
    private val networkUtilsWrapper: NetworkUtilsWrapper,
    private val resourceProvider: ResourceProvider,
    private val notificationsActionsWrapper: NotificationsActionsWrapper,
    private val notificationsTableWrapper: NotificationsTableWrapper,
    private val analyticsUtilsWrapper: AnalyticsUtilsWrapper
) : ScopedViewModel(mainDispatcher) {
    private val _uiState = MutableLiveData<CommentDetailsUiState>()
    private val _uiActionEvent = MutableLiveData<Event<CommentDetailsActionEvent>>()
    private val _onSnackbarMessage = MutableLiveData<Event<SnackbarMessageHolder>>()
    private val _commentChanged = MutableLiveData<Event<Unit>>()
    private val _commentModerated = MutableLiveData<Event<CommentStatus>>()

    val uiState: LiveData<CommentDetailsUiState> = _uiState
    val uiActionEvent: LiveData<Event<CommentDetailsActionEvent>> = _uiActionEvent
    val onSnackbarMessage: LiveData<Event<SnackbarMessageHolder>> = _onSnackbarMessage

    /**
     * Fires when the comment was changed on the server (moderated, replied to, edited or
     * deleted) — NOT on like, which the list doesn't render. The host activity reports it as
     * its result so the rs list only refreshes when there's something new to show.
     */
    val commentChanged: LiveData<Event<Unit>> = _commentChanged

    /**
     * Fires with the new status when the comment was successfully moderated — note mode only.
     * The notifications host reports it via the result extras the notifications list uses to
     * update the moderated note's row.
     */
    val commentModerated: LiveData<Event<CommentStatus>> = _commentModerated

    private var isStarted = false
    private lateinit var site: SiteModel
    private var remoteCommentId: Long = 0
    private var noteId: String? = null
    private var loadedComment: RsComment? = null
    private var isLikeInProgress = false

    // Set on every like/unlike tap and cleared when a load starts, unless a like is still in
    // flight. A load reads the like state before it finishes, so this tells it whether the user
    // has since said something newer.
    private var likeTappedSinceLoadStart = false
    private var isModerationInProgress = false

    // Whether the current user may moderate comments on this site (moderate_comments capability).
    // Fetched asynchronously in [start]; false until it resolves so the moderation controls start
    // disabled and enable once confirmed, rather than flashing enabled then greying out.
    private var canModerate = false

    // Resolved once and shared by the moderation controls and the edit-context fetch: separate calls
    // would each fetch on a cold cache, and could disagree if only one of those fetches failed.
    private lateinit var canModerateResult: Deferred<Boolean>

    // Fetched the first time the author sheet opens rather than with the comment: few people open
    // it, and the detail pager would otherwise pay for it on every comment it pages past.
    private var authorExtrasJob: Job? = null

    // A newer load supersedes an older one, so a slow first load can't land its parent and reply
    // count on top of a refresh's.
    private var loadJob: Job? = null

    fun start(site: SiteModel, remoteCommentId: Long, noteId: String? = null) {
        if (isStarted) return
        isStarted = true
        this.site = site
        this.remoteCommentId = remoteCommentId
        this.noteId = noteId
        canModerateResult = viewModelScope.async(bgDispatcher) { siteCapabilityChecker.canModerateComments(site) }
        loadComment()
        loadModerationCapability()
    }

    private fun loadModerationCapability() {
        launch {
            canModerate = canModerateResult.await()
            _uiState.value?.let { _uiState.value = it.copy(canModerate = canModerate) }
        }
    }

    /**
     * The edit screen reported saved changes: mark the comment as changed and reload it so the
     * edits are reflected.
     */
    fun onCommentEdited() {
        if (!isStarted) return
        _commentChanged.value = Event(Unit)
        // The edit may have changed the author's email, which the comment count is keyed on, so the
        // author sheet's extras are dropped and fetched afresh the next time it opens.
        authorExtrasJob?.cancel()
        authorExtrasJob = null
        _uiState.value = _uiState.value?.let {
            it.copy(authorInfo = it.authorInfo.copy(email = "", ipAddress = "", commentCount = null, bio = ""))
        }
        loadComment()
    }

    fun onAuthorInfoShown() {
        val comment = loadedComment ?: return
        if (authorExtrasJob != null) return
        authorExtrasJob = launch {
            // Best effort: a failed request just hides its row in the sheet.
            val (details, count, bio) = withContext(bgDispatcher) {
                coroutineScope {
                    // Needs only the author id, which the loaded comment has, so it doesn't wait for
                    // the edit context below.
                    val bio = async {
                        comment.authorId.takeIf { it > 0 }?.let { commentsRsDataSource.fetchUserBio(site, it) }
                    }
                    // The email and IP need the edit context, which only moderators get. Fetched here
                    // rather than with the comment so the detail doesn't wait on the capability check.
                    val details = if (canModerateResult.await()) {
                        commentsRsDataSource.getComment(site, remoteCommentId, withEditContext = true) ?: comment
                    } else {
                        comment
                    }
                    val count = details.authorEmail.takeIf { it.isNotBlank() }
                        ?.let { commentsRsDataSource.fetchAuthorCommentCount(site, it) }
                    Triple(details, count, bio.await()?.let { HtmlUtils.fastStripHtml(it).trim() }.orEmpty())
                }
            }
            _uiState.value = _uiState.value?.let {
                it.copy(
                    authorInfo = it.authorInfo.copy(
                        email = details.authorEmail,
                        ipAddress = details.authorIp,
                        commentCount = count,
                        bio = bio
                    )
                )
            }
        }
    }

    private fun loadComment() {
        loadJob?.cancel()
        loadJob = launch {
            // On first load show the progress state. When refreshing (e.g. after an edit) keep the
            // currently displayed comment on screen instead: resetting the ui state mid-refresh
            // would make the action buttons compute toggles from a default status, and a failed
            // refresh shouldn't blank (or close) a screen the user was already viewing.
            val isRefresh = loadedComment != null
            if (!isRefresh) {
                _uiState.value = CommentDetailsUiState(showProgress = true)
            }
            // A like still in flight is newer than anything this load can read, so it has to
            // survive the reset: the load would otherwise apply a like state read before the tap.
            likeTappedSinceLoadStart = isLikeInProgress
            // Needs nothing from the comment payload, so it runs alongside the comment fetch and is
            // usually settled by the time the comment is — the reaction row renders with the body
            // rather than flipping to "Liked" a moment later.
            val likeState = async(bgDispatcher) { fetchServerLikeState() }
            val rs = withContext(bgDispatcher) { commentsRsDataSource.getComment(site, remoteCommentId) }
            if (rs == null) {
                likeState.cancel()
                showLoadError(isRefresh)
                return@launch
            }
            // Independent of the cache lookups below, so it runs alongside them, and the comment is
            // shown without waiting for it.
            val extras = async(bgDispatcher) { fetchParentAndReplyCount(rs) }
            val (cached, fallbackPostTitle) = withContext(bgDispatcher) {
                var local = commentsStore.getCommentByLocalSiteAndRemoteId(site.id, remoteCommentId).firstOrNull()
                // Opened from the rs list the FluxC cache may not have this comment at all (the
                // legacy list guaranteed a row before the detail could open). Fetch it for the post
                // title — WP.com only, since FluxC has no application-password transport. Still
                // worth the round-trip for a comment on a custom post type or an unpublished post,
                // whose title the rs lookup below can't resolve but this payload carries.
                if (local == null && site.isUsingWpComRestApi) {
                    commentsStore.fetchComment(site, remoteCommentId, null)
                    local = commentsStore.getCommentByLocalSiteAndRemoteId(site.id, remoteCommentId).firstOrNull()
                }
                // Still no title (self-hosted application-password site, or the fetch failed):
                // resolve it the way the rs list does — usually a free hit on the shared title
                // cache the list populated moments earlier.
                val fallbackTitle = if (local?.postTitle.isNullOrBlank() && rs.postId > 0) {
                    commentsRsDataSource.fetchPostTitles(site, listOf(rs.postId))[rs.postId].orEmpty()
                } else {
                    ""
                }
                local to fallbackTitle
            }
            loadedComment = rs
            // Bounded, because the comment is already in hand and nothing below it needs the like
            // state: past the bound the local fallbacks answer, exactly as a failed fetch does.
            val serverLikeState = withTimeoutOrNull(LIKE_STATE_TIMEOUT_MS) { likeState.await() }
            // A no-op once it has answered. Past the bound it drops a request that would otherwise
            // keep running for the rest of the rs read timeout.
            likeState.cancel()
            val isLiked = resolveIsLiked(serverLikeState, cached)
            // Read after the await above, not before: the author sheet may have written its extras
            // while this load was suspended there, and restoring an older copy would lose them.
            val previous = _uiState.value
            val state = rs.toUiState(cached, fallbackPostTitle, isLiked)
            // A refresh keeps the current parent strip and reply count until the new ones land,
            // rather than flashing the strip away. It also keeps the author sheet's extras, which the
            // view-context load lacks and the sheet may have fetched while the refresh was in flight.
            _uiState.value = if (isRefresh && previous != null) {
                state.copy(
                    parentAuthorName = previous.parentAuthorName,
                    parentSnippet = previous.parentSnippet,
                    replyCount = previous.replyCount,
                    authorInfo = state.authorInfo.copy(
                        email = previous.authorInfo.email,
                        ipAddress = previous.authorInfo.ipAddress,
                        commentCount = previous.authorInfo.commentCount,
                        bio = previous.authorInfo.bio
                    )
                )
            } else {
                state
            }
            val (parent, replies) = extras.await()
            _uiState.value = _uiState.value?.copy(
                parentAuthorName = parent?.authorName.orEmpty(),
                parentSnippet = parent?.contentHtml?.let { HtmlUtils.fastStripHtml(it).trim() }.orEmpty(),
                replyCount = replies
            )
        }
    }

    /** A failed refresh keeps the comment on screen; a failed first load closes the screen. */
    private fun showLoadError(isRefresh: Boolean) {
        if (isRefresh) {
            showSnackbar(R.string.error_load_comment)
        } else {
            _onSnackbarMessage.value = Event(
                SnackbarMessageHolder(
                    message = UiStringRes(R.string.error_load_comment),
                    onDismissAction = { _uiActionEvent.value = Event(Close) }
                )
            )
        }
    }

    /**
     * Whether the comment is liked, straight from WordPress.com, or null when the server couldn't
     * say — the request failed, or the site isn't reached over the WP.com REST API.
     *
     * Skipped entirely on a site not reached over the WP.com REST API — comment likes don't exist
     * there. Deliberately the same test [UnifiedCommentDetailsFragment] uses to decide whether to
     * show the like control, so the state is fetched exactly when it can be acted on.
     *
     * The caller resolves null against the local fallbacks, which it has and this doesn't.
     */
    private suspend fun fetchServerLikeState(): Boolean? = if (SiteUtils.isAccessedViaWPComRest(site)) {
        commentsRsDataSource.fetchLikeState(site, remoteCommentId)
    } else {
        null
    }

    /** Whether the note this comment was opened from records it as liked, or null outside note mode. */
    private fun noteIsLiked(): Boolean? =
        noteId?.let { notificationsTableWrapper.getNoteById(it)?.hasLikedComment() }

    /**
     * The like state to render, resolving [fromServer] against the answers available locally.
     *
     * A server that couldn't be asked is not the same as a comment that isn't liked, so a null
     * falls through to the cache row and then the note. The cache row comes first because
     * [mirrorLikeToCache] writes the like this app confirmed, whereas [refreshNote] only
     * re-downloads whatever the note says — and cannot report that the download failed, so a note
     * that never caught up is indistinguishable from one that says the comment isn't liked.
     *
     * A like the user confirmed while the load was in flight ([likeTappedSinceLoadStart]) beats all
     * of them. The state read at the top of a load predates that tap, and applying it would revert
     * a like the server already has.
     */
    private suspend fun resolveIsLiked(
        fromServer: Boolean?,
        cached: CommentEntity?
    ): Boolean = if (likeTappedSinceLoadStart) {
        _uiState.value?.isLiked ?: false
    } else {
        fromServer
            ?: cached?.iLike
            ?: withContext(bgDispatcher) { noteIsLiked() }
            ?: false
    }

    /** Best effort: a failure leaves the parent strip hidden and the trash prompt on generic copy. */
    private suspend fun fetchParentAndReplyCount(rs: RsComment): Pair<RsComment?, Int?> = coroutineScope {
        val parent = async {
            rs.parentId.takeIf { it > 0 }?.let { commentsRsDataSource.getComment(site, it) }
        }
        val replies = async { commentsRsDataSource.fetchReplyCount(site, remoteCommentId) }
        parent.await() to replies.await()
    }

    fun onApproveClicked() {
        val approving = currentStatus() != APPROVED
        val action = if (approving) CommentModerationAction.APPROVE else CommentModerationAction.UNAPPROVE
        moderateComment(if (approving) APPROVED else UNAPPROVED, action)
    }

    // Only a permanent delete closes the screen; spam and trash leave the comment on screen.
    fun onSpamClicked() {
        if (currentStatus() == SPAM) restoreComment() else moderateComment(SPAM, CommentModerationAction.SPAM)
    }

    fun onTrashClicked() {
        if (currentStatus() == TRASH) restoreComment() else moderateComment(TRASH, CommentModerationAction.TRASH)
    }

    fun onRestoreClicked() = restoreComment()

    fun onDeletePermanentlyClicked() {
        moderateComment(DELETED, CommentModerationAction.DELETE, closeOnSuccess = true)
    }

    @Suppress("ReturnCount")
    fun onLikeClicked() {
        if (loadedComment == null) return
        // Guard against a second like/unlike while one is in flight (fast double-tap): the target
        // state is derived from the optimistic ui state, so racing requests could desync it.
        if (isLikeInProgress) return
        if (isOffline()) return
        val isLike = !(_uiState.value?.isLiked ?: false)
        isLikeInProgress = true
        likeTappedSinceLoadStart = true
        launch {
            _uiState.value = _uiState.value?.copy(isLiked = isLike)
            val result = withContext(bgDispatcher) {
                commentsRsDataSource.setCommentLiked(site, remoteCommentId, isLike)
            }
            // Success means the comment ended up in the asked-for state, so the optimistic flip
            // above already shows the right thing and only an error has to undo it.
            if (result is RsResult.Error) {
                _uiState.value = _uiState.value?.copy(isLiked = !isLike)
                showError(result.message, R.string.error_generic)
            } else {
                trackCommentAction(if (isLike) Stat.COMMENT_LIKED else Stat.COMMENT_UNLIKED)
                withContext(bgDispatcher) {
                    mirrorLikeToCache(isLike)
                    refreshNote()
                }
            }
            isLikeInProgress = false
        }
    }

    @Suppress("ReturnCount")
    fun onEditClicked() {
        if (loadedComment == null) return
        // Editing a comment needs moderation rights; the button is disabled without them, but guard
        // the action too so nothing (e.g. a stale recomposition) can slip past the disabled UI.
        if (!canModerate) return
        // The editor loads the comment from the network, so don't open it offline.
        if (isOffline()) return
        trackCommentAction(Stat.COMMENT_EDITOR_OPENED)
        // In note mode edit through the note identifier so the edit screen refreshes the note DB
        // after saving, keeping the notifications list consistent with the edited comment.
        val identifier = noteId?.let { NotificationCommentIdentifier(it, remoteCommentId) }
            ?: SiteCommentIdentifier(remoteCommentId)
        _uiActionEvent.value = Event(LaunchEditComment(site, identifier))
    }

    fun onPostTitleClicked() {
        val comment = loadedComment ?: return
        // The Reader resolves posts by WP.com blog id, which is 0 for self-hosted
        // application-password sites — opening it there would just show an error.
        if (comment.postId <= 0 || site.siteId == 0L) return
        _uiActionEvent.value = Event(OpenPostInReader(site.siteId, comment.postId))
    }

    @Suppress("ReturnCount")
    fun onReplyClicked(replyText: String) {
        // Guard against a second reply while one is already in flight (e.g. a fast double-tap).
        if (_uiState.value?.isReplyInProgress == true) return
        if (replyText.isBlank()) return
        if (isOffline()) return
        val comment = loadedComment ?: return
        launch {
            _uiState.value = _uiState.value?.copy(isReplyInProgress = true)
            val result = withContext(bgDispatcher) {
                val r = commentsRsDataSource.createReply(site, comment.postId, remoteCommentId, replyText)
                if (r is RsResult.Success) {
                    // Known limitation: the rs reply is created server-side only, so the new reply
                    // won't appear in the (still FluxC) comment list until it's refreshed from the
                    // server. This resolves when the list is migrated to wordpress-rs; for now we
                    // only refresh from the local cache, which reflects the parent's state.
                    localCommentCacheUpdateHandler.requestCommentsUpdate()
                }
                r
            }
            _uiState.value = _uiState.value?.copy(isReplyInProgress = false)
            if (result is RsResult.Error) {
                showError(result.message, R.string.error_generic)
            } else {
                trackCommentReply(comment)
                _commentChanged.value = Event(Unit)
                // Replying to an unapproved comment implicitly approves it, matching legacy
                // behaviour. Always attempt it rather than gating on canModerate: that flag is
                // fetched asynchronously and may still be unresolved when a moderator replies
                // (e.g. from a notification, reply field pre-focused), which would silently drop
                // the approve. approveAfterReply() flips the status optimistically and reverts if
                // the server rejects it, so a non-moderator's reply self-heals either way.
                if (currentStatus() == UNAPPROVED) {
                    approveAfterReply()
                }
                _uiActionEvent.value = Event(ReplySent)
                showSnackbar(R.string.note_reply_successful)
            }
        }
    }

    private suspend fun approveAfterReply() {
        // Hold the same guard moderateComment uses so this implicit approve can't race a user
        // moderation: skip if one is already in flight, and keep the flag set across our own
        // (multi-second) network call so an approve/spam/trash tapped during it is ignored rather
        // than firing a second, conflicting updateStatus that would desync the UI and server.
        if (isModerationInProgress) return
        isModerationInProgress = true
        try {
            _uiState.value = _uiState.value?.withStatus(APPROVED)
            val result = withContext(bgDispatcher) { moderate(APPROVED) }
            if (result is RsResult.Error) {
                _uiState.value = _uiState.value?.withStatus(UNAPPROVED)
            } else {
                // Match the legacy screen, which tracks the implicit approve when replying to an
                // unapproved comment (this path is only reached from an unapproved comment).
                trackCommentAction(Stat.COMMENT_APPROVED)
                if (noteId != null) {
                    _commentModerated.value = Event(APPROVED)
                }
            }
        } finally {
            isModerationInProgress = false
        }
    }

    @Suppress("ReturnCount")
    /** See [CommentsRsDataSource.restore] for why the resulting status is not assumed. */
    private fun restoreComment() {
        if (!canStartModeration()) return
        val previousStatus = currentStatus()
        isModerationInProgress = true
        setPendingAction(CommentModerationAction.RESTORE)
        launch {
            try {
                when (val result = withContext(bgDispatcher) {
                    commentsRsDataSource.restore(site, remoteCommentId)
                }) {
                    is CommentsRsDataSource.RsRestoreResult.Error -> {
                        showError(result.message, R.string.error_moderate_comment)
                    }
                    is CommentsRsDataSource.RsRestoreResult.Success -> {
                        _uiState.value = _uiState.value?.withStatus(result.status)
                        withContext(bgDispatcher) { mirrorStatusToCache(result.status) }
                        moderationStat(previousStatus, result.status)?.let { trackCommentAction(it) }
                        _commentChanged.value = Event(Unit)
                        if (noteId != null) _commentModerated.value = Event(result.status)
                    }
                }
            } finally {
                isModerationInProgress = false
                setPendingAction(null)
            }
        }
    }

    /**
     * Whether a moderation request may start now. One at a time matters: the target status is
     * derived from the current ui state, so racing requests could apply conflicting statuses.
     */
    private fun canStartModeration(): Boolean {
        val hasModeratableComment = loadedComment != null && canModerate
        return hasModeratableComment && !isOffline() && !isModerationInProgress
    }

    /**
     * Applies [status], dropping any custom-status label the previous status carried - the label
     * only describes a status the app does not model, so it must not outlive one.
     */
    private fun CommentDetailsUiState.withStatus(status: CommentStatus) = copy(
        status = status,
        customStatusLabel = if (status == CommentStatus.ALL) customStatusLabel else ""
    )

    private fun setPendingAction(action: CommentModerationAction?) {
        _uiState.value = _uiState.value?.copy(pendingAction = action)
    }

    private fun moderateComment(
        newStatus: CommentStatus,
        action: CommentModerationAction,
        closeOnSuccess: Boolean = false
    ) {
        if (!canStartModeration()) return
        val previousStatus = currentStatus()
        isModerationInProgress = true
        // The status changes only once the server confirms, as restore does. Flipping it first
        // would redraw the toolbar for the destination status in the same frame, so the tapped
        // button would be gone before its spinner could show.
        setPendingAction(action)
        launch {
            try {
                val result = withContext(bgDispatcher) { moderate(newStatus) }
                if (result is RsResult.Error) {
                    showError(result.message, R.string.error_moderate_comment)
                } else {
                    _uiState.value = _uiState.value?.withStatus(newStatus)
                    moderationStat(previousStatus, newStatus)?.let { trackCommentAction(it) }
                    _commentChanged.value = Event(Unit)
                    if (noteId != null) {
                        _commentModerated.value = Event(newStatus)
                    }
                    if (closeOnSuccess) {
                        _uiActionEvent.value = Event(Close)
                    }
                }
            } finally {
                isModerationInProgress = false
                setPendingAction(null)
            }
        }
    }

    /**
     * Applies [newStatus] to the comment via wordpress-rs and, on success, mirrors it into the
     * FluxC cache so the (still FluxC) list reflects the change.
     */
    private suspend fun moderate(newStatus: CommentStatus): RsResult {
        val result = when (newStatus) {
            // Trash via the update endpoint (status=trash) like spam/approve, rather than the DELETE
            // endpoint with force=false, which some sites reject ("Invalid parameter(s): force").
            DELETED -> commentsRsDataSource.delete(site, remoteCommentId)
            else -> commentsRsDataSource.updateStatus(site, remoteCommentId, newStatus)
        }
        if (result is RsResult.Success) {
            if (newStatus == DELETED) {
                // A permanent delete removes the comment server-side, so drop it from the cache
                // rather than leaving an orphaned "deleted" row behind.
                commentsStore.removeCommentByRemoteId(site, remoteCommentId)
            } else {
                commentsStore.moderateCommentLocally(site, remoteCommentId, newStatus)
            }
            localCommentCacheUpdateHandler.requestCommentsUpdate()
            refreshNote()
        }
        return result
    }

    /**
     * Mirrors a confirmed like into the FluxC cache, as [mirrorStatusToCache] does for status.
     *
     * [resolveIsLiked] reads that row when the server can't be asked, and FluxC's own like call —
     * which used to write `iLike` — is gone since CMM-2939. Without this the fallback would answer
     * from a row frozen at the last `fetchComment`, showing a liked comment as unliked.
     */
    private suspend fun mirrorLikeToCache(isLiked: Boolean) {
        commentsStore.likeCommentLocally(site, remoteCommentId, isLiked)
    }

    /** Mirrors a server-decided status into the FluxC cache, as [moderate] does for its own writes. */
    private suspend fun mirrorStatusToCache(newStatus: CommentStatus) {
        commentsStore.moderateCommentLocally(site, remoteCommentId, newStatus)
        localCommentCacheUpdateHandler.requestCommentsUpdate()
        refreshNote()
    }

    /**
     * Note mode only: re-downloads the note so the note DB (which feeds the notifications list)
     * reflects the change just made to the comment.
     */
    private suspend fun refreshNote() {
        noteId?.let { notificationsActionsWrapper.downloadNoteAndUpdateDB(it) }
    }

    private fun currentStatus(): CommentStatus = _uiState.value?.status ?: CommentStatus.ALL

    /** The analytics source the legacy screen used: notifications when opened from a note, else site comments. */
    private fun commentActionSource(): AnalyticsCommentActionSource =
        if (noteId != null) AnalyticsCommentActionSource.NOTIFICATIONS else AnalyticsCommentActionSource.SITE_COMMENTS

    private fun trackCommentAction(stat: Stat) =
        analyticsUtilsWrapper.trackCommentActionWithSiteDetails(stat, commentActionSource(), site)

    /** Mirrors the legacy reply tracking, which carries the post and comment ids as event properties. */
    private fun trackCommentReply(comment: RsComment) {
        val model = CommentModel()
        model.remotePostId = comment.postId
        model.remoteCommentId = remoteCommentId
        analyticsUtilsWrapper.trackCommentReplyWithDetails(
            isQuickReply = false,
            site = site,
            comment = model,
            actionSource = commentActionSource()
        )
    }

    /**
     * Maps a moderation to the matching analytics event, mirroring the legacy detail screen:
     * restoring from spam/trash to approved tracks the specific un-spam/un-trash action rather than
     * a generic approve.
     */
    private fun moderationStat(previousStatus: CommentStatus, newStatus: CommentStatus): Stat? = when {
        // A restore is reported by where the comment came from, not where it landed: core returns
        // it to its pre-spam/pre-bin status, which is pending as often as approved. Matching on
        // APPROVED alone would file a restored-to-pending comment as a plain unapprove. Deleting
        // from spam or the bin is not a restore, so those land on COMMENT_DELETED below.
        previousStatus == SPAM && newStatus in RESTORED_STATUSES -> Stat.COMMENT_UNSPAMMED
        previousStatus == TRASH && newStatus in RESTORED_STATUSES -> Stat.COMMENT_UNTRASHED
        newStatus == APPROVED -> Stat.COMMENT_APPROVED
        newStatus == UNAPPROVED -> Stat.COMMENT_UNAPPROVED
        newStatus == SPAM -> Stat.COMMENT_SPAMMED
        newStatus == TRASH -> Stat.COMMENT_TRASHED
        newStatus == DELETED -> Stat.COMMENT_DELETED
        else -> null
    }

    private fun isOffline(): Boolean {
        if (networkUtilsWrapper.isNetworkAvailable()) return false
        showSnackbar(R.string.no_network_message)
        return true
    }

    private fun showSnackbar(messageRes: Int) {
        _onSnackbarMessage.value = Event(SnackbarMessageHolder(UiStringRes(messageRes)))
    }

    /** Surfaces the server error [message] when available, otherwise the generic [fallbackRes]. */
    private fun showError(message: String?, fallbackRes: Int) {
        val uiMessage: UiString = if (!message.isNullOrBlank()) UiStringText(message) else UiStringRes(fallbackRes)
        _onSnackbarMessage.value = Event(SnackbarMessageHolder(uiMessage))
    }

    private fun RsComment.toUiState(
        cached: CommentEntity?,
        fallbackPostTitle: String,
        isLiked: Boolean
    ) = CommentDetailsUiState(
        showProgress = false,
        contentVisible = true,
        authorName = authorName,
        authorAvatarUrl = authorAvatarUrl,
        // Same formatter as the rs comments list, so the date doesn't change when you open a comment.
        datePublished = RsDateFormatter.format(dateGmt, resourceProvider.getString(R.string.rs_date_now)),
        authorInfo = AuthorInfoUiState(
            date = RsDateFormatter.formatDateTime(dateGmt),
            website = authorUrl,
            email = authorEmail,
            ipAddress = authorIp,
            isRegistered = if (isPingback) null else authorId > 0
        ),
        commentText = contentHtml,
        postTitle = cached?.postTitle?.takeIf { it.isNotBlank() } ?: fallbackPostTitle,
        commentUrl = url,
        status = status,
        isLiked = isLiked,
        canModerate = canModerate,
        customStatusLabel = if (status == CommentStatus.ALL) rawStatus else ""
    )

    data class CommentDetailsUiState(
        val showProgress: Boolean = false,
        val contentVisible: Boolean = false,
        val authorName: String = "",
        val authorAvatarUrl: String = "",
        val datePublished: String = "",
        val authorInfo: AuthorInfoUiState = AuthorInfoUiState(),
        val commentText: String = "",
        val postTitle: String = "",
        val commentUrl: String = "",
        val status: CommentStatus = CommentStatus.ALL,
        val isLiked: Boolean = false,
        val isReplyInProgress: Boolean = false,
        val canModerate: Boolean = false,
        /** Blank for a top-level comment, and when the parent could not be fetched. */
        val parentAuthorName: String = "",
        val parentSnippet: String = "",
        /** Set only for a status the app does not model; see [CommentsRsDataSource.RsComment]. */
        val customStatusLabel: String = "",
        /** The action currently in flight, so its own button can show progress. */
        val pendingAction: CommentModerationAction? = null,
        val replyCount: Int? = null
    )

    /** The author sheet's rows; each is hidden when blank. Email and IP need edit context. */
    data class AuthorInfoUiState(
        val date: String = "",
        val website: String = "",
        val email: String = "",
        val ipAddress: String = "",
        /** Whether the author has an account on the site; null for a pingback, whose author is a site. */
        val isRegistered: Boolean? = null,
        /** Loaded when the sheet first opens; see [onAuthorInfoShown]. */
        val commentCount: Int? = null,
        val bio: String = ""
    )

    companion object {
        /** Where a restore can land: core returns a comment to its pre-spam/pre-bin status. */
        private val RESTORED_STATUSES = setOf(APPROVED, UNAPPROVED)

        /**
         * How long a load waits for the server's like state before falling back to the local
         * answers. The rs client bounds only connect (30s) and read (60s), which is far longer
         * than a comment body should wait on a value it doesn't need.
         */
        private const val LIKE_STATE_TIMEOUT_MS = 3_000L
    }
}

sealed class CommentDetailsActionEvent {
    object Close : CommentDetailsActionEvent()
    object ReplySent : CommentDetailsActionEvent()
    data class LaunchEditComment(
        val site: SiteModel,
        val commentIdentifier: CommentIdentifier
    ) : CommentDetailsActionEvent()
    data class OpenPostInReader(
        val blogId: Long,
        val postId: Long
    ) : CommentDetailsActionEvent()
}
