package org.wordpress.android.ui.reader.sources

import dagger.Reusable
import org.wordpress.android.datasets.wrappers.ReaderPostTableWrapper
import org.wordpress.android.models.ReaderPostList
import org.wordpress.android.models.ReaderTag
import org.wordpress.android.ui.prefs.AppPrefsWrapper
import org.wordpress.android.ui.reader.actions.ReaderActions
import org.wordpress.android.ui.reader.repository.UpdateAction
import org.wordpress.android.util.AppLog
import javax.inject.Inject

/**
 * Manage the saving of posts to the local database table.
 */
@Reusable
class ReaderPostLocalSource @Inject constructor(
    private val readerPostTableWrapper: ReaderPostTableWrapper,
    private val appPrefsWrapper: AppPrefsWrapper,
) {
    /**
     * Save the list of posts to the local database, replacing a tag's posts when they can't be joined to the new ones.
     *
     * Ideally this should be a suspend function but since it's being ultimately used by Java in some scenarios we
     * are keeping it blocking for now and it's up to the caller to run it in a coroutine or different thread.
     */
    fun saveUpdatedPosts(
        serverPosts: ReaderPostList,
        updateAction: UpdateAction,
        requestedTag: ReaderTag?,
    ): ReaderActions.UpdateResult {
        val updateResult = readerPostTableWrapper.comparePosts(serverPosts, requestedTag)
        // Latest is built from the followed tags, so its refresh replaces its posts even when the ones it got are
        // all saved already: the rest may be from a tag that's been unfollowed
        val isLatestRefresh = updateAction == UpdateAction.REQUEST_REFRESH && requestedTag?.isLatestStream() == true
        var isReplaced = false
        if (updateResult.isNewOrChanged || isLatestRefresh) {
            if (requestedTag != null && shouldReplaceTagPosts(serverPosts, updateAction, requestedTag)) {
                readerPostTableWrapper.replacePostsWithTag(requestedTag, serverPosts)
                isReplaced = updateAction == UpdateAction.REQUEST_NEWER
            } else {
                readerPostTableWrapper.addOrUpdatePosts(requestedTag, serverPosts)
            }

            if (appPrefsWrapper.shouldUpdateBookmarkPostsPseudoIds(requestedTag)) {
                readerPostTableWrapper.updateBookmarkedPostPseudoId(serverPosts)
                appPrefsWrapper.setBookmarkPostsPseudoIdsUpdated()
            }
        }
        // the posts the list shows were deleted, which the list needs to know to show the new ones from the top
        val result = if (isReplaced) ReaderActions.UpdateResult.REPLACED else updateResult
        AppLog.d(
            AppLog.T.READER,
            "requested posts response = $result"
        )
        return result
    }

    /**
     * A refresh always replaces the tag's posts. So does a request for newer posts that shares no post with the
     * saved ones, since there may be more new posts between the two, and the list would skip them - unless none
     * of the new posts can be shown, or the tag is the saved posts', which are only ever changed by the user
     */
    private fun shouldReplaceTagPosts(
        serverPosts: ReaderPostList,
        updateAction: UpdateAction,
        requestedTag: ReaderTag,
    ) = when (updateAction) {
        UpdateAction.REQUEST_REFRESH -> true
        UpdateAction.REQUEST_NEWER -> !requestedTag.isBookmarked &&
            serverPosts.any { !readerPostTableWrapper.isBlockedPost(it) } &&
            readerPostTableWrapper.getNumPostsWithTag(requestedTag) > 0 &&
            !readerPostTableWrapper.hasOverlap(serverPosts, requestedTag)
        UpdateAction.REQUEST_OLDER -> false
    }
}
