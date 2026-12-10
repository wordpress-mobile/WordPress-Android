package org.wordpress.android.ui.rs

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.text.StringEscapeUtils
import org.wordpress.android.fluxc.Dispatcher
import org.wordpress.android.fluxc.generated.PostActionBuilder
import org.wordpress.android.fluxc.model.PostModel
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.fluxc.model.post.PostStatus
import org.wordpress.android.fluxc.store.PostStore
import org.wordpress.android.ui.notifications.NotificationManagerWrapper
import org.wordpress.android.ui.notifications.utils.PendingDraftsNotificationsUtils
import org.wordpress.android.ui.posts.PostModelUploadStatusTracker
import org.wordpress.android.ui.posts.PostUtils
import org.wordpress.android.ui.uploads.UploadServiceFacade
import org.wordpress.android.util.DateTimeUtils
import org.wordpress.android.viewmodel.pages.PostModelUploadUiStateUseCase
import org.wordpress.android.viewmodel.pages.PostModelUploadUiStateUseCase.PostUploadUiState
import java.util.Date
import javax.inject.Inject
import javax.inject.Provider

/** A post that exists only on this device, as the rs list's local drafts sheet renders it. */
data class RsLocalDraftUiModel(
    val localId: Int,
    /** Blank when the draft has no title; the UI shows its own placeholder. */
    val title: String,
    /** Plain text from the excerpt or content, so an untitled draft can be told apart; blank when there's none. */
    val excerpt: String,
    /** Nothing a post could be published with: no title, content, excerpt or featured image. */
    val isEmpty: Boolean,
    val dateLabel: String,
    val isUploadFailed: Boolean,
)

/** What [RsLocalDrafts.delete] did with a draft. */
sealed interface RsLocalDraftDeletion {
    /** Its removal was started. */
    data object Deleted : RsLocalDraftDeletion

    /** Refused: PostUploadHandler pushes its queued copy regardless. [status] says "draft" or "post". */
    data class Uploading(val status: PostStatus) : RsLocalDraftDeletion

    /** Refused: its upload landed since the list loaded, so it's on the site. */
    data object Uploaded : RsLocalDraftDeletion

    /** Already removed from the device. */
    data object Gone : RsLocalDraftDeletion
}

/**
 * Reads, opens, retries and deletes the posts that never reached the server.
 *
 * The rs list renders the server's posts, which these can't be among, and wordpress-rs has no local
 * write path, so they're read from FluxC.
 */
class RsLocalDrafts @Inject constructor(
    private val appContext: Context,
    private val postStore: PostStore,
    private val uploadStatusTrackerProvider: Provider<PostModelUploadStatusTracker>,
    private val uploadUiStateUseCase: PostModelUploadUiStateUseCase,
    private val uploadServiceFacade: UploadServiceFacade,
    private val dispatcher: Dispatcher,
    private val notificationManager: NotificationManagerWrapper,
) {
    /**
     * Local drafts for [site] that aren't on their way to the server, most recently changed first.
     * [dateFormat] wraps the date, e.g. "Modified: %s".
     */
    suspend fun load(site: SiteModel, nowLabel: String, dateFormat: String?): List<RsLocalDraftUiModel> =
        withContext(Dispatchers.IO) {
            // The tracker caches per post in a plain HashMap and loads can overlap, so each load gets
            // its own: nothing is shared, and nothing cached by an earlier load can be stale.
            val tracker = uploadStatusTrackerProvider.get()
            postStore.getLocalDraftPosts(site)
                // A failed upload stamps the change date too, so a batch that fails together ties; newest
                // created (highest local id) first keeps those in a sensible order.
                .sortedWith(
                    compareByDescending<PostModel> { it.dateLocallyChangedMillis() }.thenByDescending { it.id }
                )
                .mapNotNull { post ->
                    val uploadUiState = uploadUiStateUseCase.createUploadUiState(post, site, tracker)
                    // A new post is a local draft until its first upload lands, so listing uploads in flight
                    // would flash the banner after every post written online. A failure is still listed.
                    if (uploadUiState.isInFlight()) null else post.toUiModel(uploadUiState, nowLabel, dateFormat)
                }
        }

    /** The draft to hand the editor, or null when it was uploaded or removed since the list loaded. */
    fun open(site: SiteModel, localId: Int): PostModel? = find(site, localId)

    /**
     * The post's status while it's being sent to the server, or is queued to be; null otherwise.
     * PostUploadHandler pushes its queued copy even after a cancel, so editing it then would race the
     * push. The status lets the caller say "draft" or "post", as the editor's upload snackbar does.
     */
    fun uploadingStatus(site: SiteModel, localId: Int): PostStatus? =
        find(site, localId)
            ?.takeIf { uploadServiceFacade.isPostUploadingOrQueued(it) }
            ?.let { PostStatus.fromPost(it) }

    /** Starts the upload again; the change listener reports the result. */
    fun retry(site: SiteModel, localId: Int) {
        val post = find(site, localId) ?: return
        // Only a first publish is tracked as one, as the legacy list's retry does.
        val trackAnalytics = PostUtils.isFirstTimePublish(post)
        uploadServiceFacade.uploadPost(appContext, post, trackAnalytics, sourceForLogging = SOURCE_RETRY)
    }

    /**
     * Removes the draft from this device, unless it's uploading or was uploaded while the confirmation was
     * open. It was never uploaded, so there's no server copy to trash.
     */
    fun delete(site: SiteModel, localId: Int): RsLocalDraftDeletion {
        val post = postStore.getPostByLocalPostId(localId)?.takeIf { it.localSiteId == site.id }
        return when {
            post == null -> RsLocalDraftDeletion.Gone
            !post.isLocalDraft -> RsLocalDraftDeletion.Uploaded
            uploadServiceFacade.isPostUploadingOrQueued(post) ->
                RsLocalDraftDeletion.Uploading(PostStatus.fromPost(post))
            else -> {
                // Its pending-draft reminder and failed-upload notification would otherwise open nothing.
                notificationManager.cancel(PendingDraftsNotificationsUtils.makePendingDraftNotificationId(post.id))
                uploadServiceFacade.cancelFinalNotification(post)
                dispatcher.dispatch(PostActionBuilder.newRemovePostAction(post))
                RsLocalDraftDeletion.Deleted
            }
        }
    }

    private fun find(site: SiteModel, localId: Int): PostModel? =
        postStore.getPostByLocalPostId(localId)?.takeIf { it.isLocalDraft && it.localSiteId == site.id }

    private fun PostModel.dateLocallyChangedMillis(): Long =
        dateLocallyChanged.takeIf { it.isNotBlank() }
            ?.let { DateTimeUtils.timestampFromIso8601Millis(it) }
            ?: 0L

    private fun PostUploadUiState.isInFlight(): Boolean = when (this) {
        is PostUploadUiState.UploadingPost,
        is PostUploadUiState.UploadingMedia,
        PostUploadUiState.UploadQueued -> true
        else -> false
    }

    private fun PostModel.toUiModel(
        uploadUiState: PostUploadUiState,
        nowLabel: String,
        dateFormat: String?
    ): RsLocalDraftUiModel {
        val changedMillis = dateLocallyChangedMillis()
        val date = if (changedMillis > 0L) {
            RsDateFormatter.format(Date(changedMillis), nowLabel).let { dateFormat?.format(it) ?: it }
        } else {
            ""
        }
        return RsLocalDraftUiModel(
            localId = id,
            title = title.toDisplayTitle(),
            excerpt = toDisplayExcerpt(),
            // The editor discards a new post by this rule and auto-upload skips one, so an empty draft is one
            // left behind when the editor was killed.
            isEmpty = !PostUtils.isPublishable(this) && !hasFeaturedImage(),
            dateLabel = date,
            isUploadFailed = uploadUiState is PostUploadUiState.UploadFailed,
        )
    }

    /**
     * Unescaped, since the editor stores "<" as "&lt;", but not stripped: a title can't hold markup, and
     * stripping would eat text that only looks like a tag, such as "x < 5 and y > 3".
     */
    private fun String.toDisplayTitle(): String =
        StringEscapeUtils.unescapeHtml4(this).replace(WHITESPACE, " ").trim()

    /** As the legacy list's excerpt, on one line since the sheet's rows are short. */
    private fun PostModel.toDisplayExcerpt(): String =
        PostUtils.getPostListExcerptFromPost(this)
            ?.let { StringEscapeUtils.unescapeHtml4(it) }
            ?.let { PostUtils.collapseShortcodes(it) }
            ?.replace(WHITESPACE, " ")
            ?.trim()
            .orEmpty()

    private companion object {
        const val SOURCE_RETRY = "rs list retry"
        val WHITESPACE = Regex("\\s+")
    }
}
