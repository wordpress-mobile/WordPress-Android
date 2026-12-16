package org.wordpress.android.ui.notifications

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.wordpress.android.R
import org.wordpress.android.WordPress
import org.wordpress.android.datasets.NotificationsTable
import org.wordpress.android.datasets.ReaderCommentTable
import org.wordpress.android.datasets.ReaderPostTable
import org.wordpress.android.fluxc.model.CommentStatus
import org.wordpress.android.fluxc.tools.FormattableRangeType.COMMENT
import org.wordpress.android.fluxc.tools.FormattableRangeType.FOLLOW
import org.wordpress.android.fluxc.tools.FormattableRangeType.LIKE
import org.wordpress.android.fluxc.tools.FormattableRangeType.POST
import org.wordpress.android.fluxc.tools.FormattableRangeType.REWIND_DOWNLOAD_READY
import org.wordpress.android.fluxc.tools.FormattableRangeType.SCAN
import org.wordpress.android.fluxc.tools.FormattableRangeType.SITE
import org.wordpress.android.fluxc.tools.FormattableRangeType.STAT
import org.wordpress.android.fluxc.tools.FormattableRangeType.USER
import org.wordpress.android.models.Note
import org.wordpress.android.modules.IO_THREAD
import org.wordpress.android.ui.compose.theme.AppThemeM3WithoutBackground
import org.wordpress.android.ui.notifications.blocks.NoteBlockClickableSpan
import org.wordpress.android.ui.notifications.detail.GravatarTarget
import org.wordpress.android.ui.notifications.detail.NoteBlockActions
import org.wordpress.android.ui.notifications.detail.NoteBlockBuilder
import org.wordpress.android.ui.notifications.detail.NoteBlockUiModel
import org.wordpress.android.ui.notifications.detail.NoteDetailBlocks
import org.wordpress.android.ui.notifications.detail.NoteDetailContent
import org.wordpress.android.ui.reader.ReaderActivityLauncher
import org.wordpress.android.ui.reader.comments.ThreadedCommentsActionSource.COMMENT_NOTIFICATION
import org.wordpress.android.ui.reader.repository.ReaderCommentRepository
import org.wordpress.android.ui.reader.repository.ReaderPostRepository
import org.wordpress.android.ui.reader.utils.ReaderUtils
import org.wordpress.android.util.AppLog
import org.wordpress.android.util.AppLog.T.NOTIFS
import org.wordpress.android.util.ToastUtils
import javax.inject.Inject
import javax.inject.Named

/**
 * Shows a note as its blocks: the header, the people involved, the text and media, and a footer. Also embedded by
 * the legacy comment detail, which passes its moderation buttons in as [setFooterView].
 */
class NotificationsDetailListFragment : Fragment(), NotificationFragment {
    private var notification: Note? = null
    private var footerView: View? = null
    private var restoredNoteId: String? = null
    private var content by mutableStateOf<NoteDetailContent?>(null)

    @Inject
    lateinit var readerCommentRepository: ReaderCommentRepository

    @Inject
    lateinit var readerPostRepository: ReaderPostRepository

    @Inject
    lateinit var noteBlockBuilder: NoteBlockBuilder

    @Inject
    @Named(IO_THREAD)
    lateinit var ioDispatcher: CoroutineDispatcher

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        (requireActivity().application as WordPress).component().inject(this)
        if (savedInstanceState != null && savedInstanceState.containsKey(KEY_NOTE_ID)) {
            // The note will be set in onResume()
            // See WordPress.deferredInit()
            restoredNoteId = savedInstanceState.getString(KEY_NOTE_ID)
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                AppThemeM3WithoutBackground {
                    Box(modifier = Modifier.background(MaterialTheme.colorScheme.surface)) {
                        content?.let {
                            NoteDetailBlocks(
                                content = it,
                                // the legacy comment detail scrolls this itself
                                isScrollable = footerView == null,
                                footerView = footerView,
                                actions = blockActions
                            )
                        }
                    }
                }
            }
        }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        reloadNoteBlocks()
    }

    override fun onResume() {
        super.onResume()
        // Set the note if we retrieved the noteId from savedInstanceState
        restoredNoteId?.let {
            setNote(it)
            reloadNoteBlocks()
            restoredNoteId = null
        }
        if (notification == null) {
            showErrorToastAndFinish()
        }
    }

    override fun getNote(): Note? = notification

    override fun setNote(noteId: String?) {
        if (noteId == null) {
            showErrorToastAndFinish()
            return
        }
        val note: Note? = NotificationsTable.getNoteById(noteId)
        if (note == null) {
            showErrorToastAndFinish()
            return
        }
        notification = note
    }

    private fun showErrorToastAndFinish() {
        AppLog.e(NOTIFS, "Note could not be found.")
        activity?.let {
            ToastUtils.showToast(it, R.string.error_notification_open)
            it.finish()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        // a fragment the pager pre-loaded may not have set its note yet, so keep the restored id too
        (notification?.id ?: restoredNoteId)?.let { outState.putString(KEY_NOTE_ID, it) }
        super.onSaveInstanceState(outState)
    }

    fun setFooterView(footerView: ViewGroup?) {
        this.footerView = footerView
    }

    /** Recolours the comment after it's moderated, fading it back in */
    fun refreshBlocksForCommentStatus(newStatus: CommentStatus) {
        content = content?.let { current ->
            current.copy(blocks = current.blocks.map { block ->
                if (block is NoteBlockUiModel.CommentUser) block.copy(status = newStatus) else block
            })
        }
    }

    fun refreshBlocksForEditedComment(noteId: String) {
        setNote(noteId)
        reloadNoteBlocks()
    }

    private fun reloadNoteBlocks() {
        val note = notification ?: return
        if (!isAdded) return
        val readSourcePost = getString(R.string.comment_read_source_post)
        lifecycleScope.launch {
            requestReaderContentForNote(note)
            content = withContext(ioDispatcher) { noteBlockBuilder.build(note, readSourcePost) }
        }
    }

    private val detailActivity: NotificationsDetailActivity?
        get() = activity as? NotificationsDetailActivity

    private val blockActions = NoteBlockActions(
        onSpanClick = { span -> detailActivity?.let { handleNoteBlockSpanClick(it, span) } },
        onHeaderClick = { showDetailForNote() },
        onCommentClick = { showReaderPostComments() },
        onSitePreview = { siteId, siteUrl -> showSitePreview(siteId, siteUrl) },
        onGravatarClick = { target -> onGravatarClicked(target) },
    )

    private fun showDetailForNote() {
        val activity = detailActivity ?: return
        val note = notification ?: return
        if (note.isCommentReplyType || !note.isCommentType && note.commentId > 0) {
            activity.showPostActivity(note.siteId.toLong(), note.postId.toLong())
        }
    }

    private fun showReaderPostComments() {
        val note = notification ?: return
        if (note.commentId == 0L) return
        context?.let {
            ReaderActivityLauncher.showReaderComments(
                it,
                note.siteId.toLong(),
                note.postId.toLong(),
                note.commentId,
                COMMENT_NOTIFICATION.sourceDescription
            )
        }
    }

    private fun showSitePreview(siteId: Long, siteUrl: String) {
        val activity = detailActivity ?: return
        if (notification == null) return
        if (siteId != 0L) {
            activity.showBlogPreviewActivity(siteId, notification?.isFollowType)
        } else if (siteUrl.isNotEmpty()) {
            activity.showWebViewActivityForUrl(siteUrl)
        }
    }

    private fun onGravatarClicked(target: GravatarTarget) {
        val activity = detailActivity ?: return
        if (target.siteId == 0L && target.siteUrl.isNotEmpty()) {
            activity.showWebViewActivityForUrl(target.siteUrl)
        } else if (target.siteId != 0L) {
            activity.showBlogPreviewActivity(target.siteId, notification?.isFollowType)
        }
    }

    private fun handleNoteBlockSpanClick(activity: NotificationsDetailActivity, clickedSpan: NoteBlockClickableSpan) {
        when (clickedSpan.rangeType) {
            // Show blog preview
            SITE -> activity.showBlogPreviewActivity(clickedSpan.id, notification?.isFollowType)
            USER -> activity.showBlogPreviewActivity(clickedSpan.siteId, notification?.isFollowType)
            // Show post detail
            POST -> activity.showPostActivity(clickedSpan.siteId, clickedSpan.id)
            // Load the comment in the reader list if it exists, otherwise show a webview
            COMMENT -> if (ReaderUtils.postAndCommentExists(clickedSpan.siteId, clickedSpan.postId, clickedSpan.id)) {
                activity.showReaderCommentsList(clickedSpan.siteId, clickedSpan.postId, clickedSpan.id)
            } else {
                activity.showWebViewActivityForUrl(clickedSpan.url)
            }
            SCAN -> activity.showScanActivityForSite(clickedSpan.siteId)
            // We can open native stats if the site is a wpcom or Jetpack sites
            STAT, FOLLOW -> activity.showStatsActivityForSite(clickedSpan.siteId, clickedSpan.rangeType)
            LIKE -> if (ReaderPostTable.postExists(clickedSpan.siteId, clickedSpan.id)) {
                activity.showReaderPostLikeUsers(clickedSpan.siteId, clickedSpan.id)
            } else {
                activity.showPostActivity(clickedSpan.siteId, clickedSpan.id)
            }
            REWIND_DOWNLOAD_READY -> activity.showBackupForSite(clickedSpan.siteId)
            // We don't know what type of id this is, let's see if it has a URL and push a webview
            else -> if (!clickedSpan.url.isNullOrEmpty()) {
                activity.showWebViewActivityForUrl(clickedSpan.url)
            }
        }
    }

    // Requests Reader content for certain notification types
    private suspend fun requestReaderContentForNote(note: Note) = withContext(ioDispatcher) {
        // Request the reader post so that loading reader activities will work.
        if (note.isUserList && !ReaderPostTable.postExists(note.siteId.toLong(), note.postId.toLong())) {
            readerPostRepository.prefetchPost(note.siteId.toLong(), note.postId.toLong())
        }

        // Request reader comments until we retrieve the comment for this note
        val isReplyOrCommentLike = note.isCommentLikeType || note.isCommentReplyType || note.isCommentWithUserReply
        val commentNotExists = !ReaderCommentTable.commentExists(
            note.siteId.toLong(),
            note.postId.toLong(),
            note.commentId
        )

        if (isReplyOrCommentLike && commentNotExists) {
            lifecycleScope.launch {
                readerCommentRepository.fetchCommentsUntil(note.siteId.toLong(), note.postId.toLong(), note.commentId)
            }
        }
    }

    companion object {
        private const val KEY_NOTE_ID = "noteId"

        @JvmStatic
        fun newInstance(noteId: String?): NotificationsDetailListFragment {
            val fragment = NotificationsDetailListFragment()
            fragment.setNote(noteId)
            return fragment
        }
    }
}
