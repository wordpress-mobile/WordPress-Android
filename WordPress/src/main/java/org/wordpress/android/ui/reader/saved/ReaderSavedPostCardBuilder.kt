package org.wordpress.android.ui.reader.saved

import org.wordpress.android.R
import org.wordpress.android.models.ReaderPost
import org.wordpress.android.ui.reader.ReaderTypes.ReaderPostListType
import org.wordpress.android.ui.reader.discover.ReaderCardUiState.ReaderPostUiState
import org.wordpress.android.ui.reader.discover.ReaderPostCardAction.PrimaryAction
import org.wordpress.android.ui.reader.discover.ReaderPostCardActionType
import org.wordpress.android.ui.reader.discover.ReaderPostUiStateBuilder
import org.wordpress.android.ui.reader.tracker.ReaderTracker
import org.wordpress.android.ui.utils.UiString.UiStringRes
import uniffi.wp_mobile.ReaderSavedListItem
import javax.inject.Inject

/**
 * Builds a saved post's card with the same builder as the Reader's other post lists, so it looks the same and
 * offers the same actions and menu. Save is rebuilt, as it removes the post from this list.
 */
class ReaderSavedPostCardBuilder @Inject constructor(
    private val postUiStateBuilder: ReaderPostUiStateBuilder,
) {
    class Callbacks(
        val onClicked: (ReaderSavedListItem) -> Unit,
        val onUnsaveClicked: (ReaderSavedListItem) -> Unit,
        val onActionClicked: (ReaderSavedListItem, ReaderPostCardActionType) -> Unit,
        val onSiteClicked: (ReaderSavedListItem) -> Unit,
        val onMoreClicked: (ReaderSavedListItem) -> Unit,
        val onMoreDismissed: () -> Unit,
    )

    /**
     * Reads and formats the post, so call it off the main thread. [likedPost] is the post's local copy after a like
     * made here, which the saved list's own copy doesn't have until its next refresh.
     */
    fun build(
        item: ReaderSavedListItem,
        photonWidth: Int,
        photonHeight: Int,
        callbacks: Callbacks,
        likedPost: ReaderPost? = null,
    ): ReaderPostUiState {
        val post = item.toCardPost()
        likedPost?.let {
            post.numLikes = it.numLikes
            post.isLikedByCurrentUser = it.isLikedByCurrentUser
        }
        val card = postUiStateBuilder.mapPostToUiStateBlocking(
            source = ReaderTracker.SOURCE_SAVED,
            post = post,
            photonWidth = photonWidth,
            photonHeight = photonHeight,
            postListType = ReaderPostListType.TAG_FOLLOWED,
            onButtonClicked = { _, _, type -> callbacks.onActionClicked(item, type) },
            onItemClicked = { _, _ -> callbacks.onClicked(item) },
            onItemRendered = {},
            onMoreButtonClicked = { callbacks.onMoreClicked(item) },
            onMoreDismissed = { callbacks.onMoreDismissed() },
            onPostHeaderViewClicked = { _, _ -> callbacks.onSiteClicked(item) },
        )
        val blogSection = card.blogSection.copy(
            // a page saved by URL has no site to open
            onClicked = card.blogSection.onClicked.takeIf { post.blogId != 0L || post.feedId != 0L },
        )
        // a page saved by URL has no post to act on, so it can only be removed
        val ids = item.postIds()
        val hasPost = ids != null
        return card.copy(
            // the IDs the post opens under, so the card shows when it's open beside the feed: a feed's post opens
            // under its feed, which isn't the site its card shows
            blogId = ids?.blogId ?: card.blogId,
            postId = ids?.postId ?: card.postId,
            blogSection = blogSection,
            moreMenuVisibility = card.moreMenuVisibility && hasPost,
            likeAction = if (hasPost) card.likeAction else card.likeAction.copy(isEnabled = false, count = 0),
            reblogAction = if (hasPost) card.reblogAction else card.reblogAction.copy(isEnabled = false),
            // rebuilt rather than routed like the others: the shared builder disables it for a post without IDs,
            // such as a page saved by URL, which still needs a way to be removed
            bookmarkAction = PrimaryAction(
                isEnabled = true,
                isSelected = true,
                contentDescription = UiStringRes(R.string.reader_remove_bookmark),
                type = ReaderPostCardActionType.BOOKMARK,
                onClicked = { _, _, _ -> callbacks.onUnsaveClicked(item) },
            ),
        )
    }
}
