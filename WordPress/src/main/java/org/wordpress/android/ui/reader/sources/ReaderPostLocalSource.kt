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
        // a refresh replaces the tag's posts even when the ones it got are all saved already, since the rest may
        // no longer belong, as when a tag is unfollowed from a stream built from the followed tags
        val isTagRefresh = updateAction == UpdateAction.REQUEST_REFRESH && requestedTag != null
        if (updateResult.isNewOrChanged || isTagRefresh) {
            if (requestedTag != null && shouldReplaceTagPosts(serverPosts, updateAction, requestedTag)) {
                readerPostTableWrapper.deletePostsWithTag(requestedTag)
            }

            // save posts to local db
            readerPostTableWrapper.addOrUpdatePosts(requestedTag, serverPosts)

            if (appPrefsWrapper.shouldUpdateBookmarkPostsPseudoIds(requestedTag)) {
                readerPostTableWrapper.updateBookmarkedPostPseudoId(serverPosts)
                appPrefsWrapper.setBookmarkPostsPseudoIdsUpdated()
            }
        }
        AppLog.d(
            AppLog.T.READER,
            "requested posts response = $updateResult"
        )
        return updateResult
    }

    /**
     * A refresh always replaces the tag's posts. So does a request for newer posts that shares no post with the
     * saved ones, since there may be more new posts between the two, and the list would skip them.
     */
    private fun shouldReplaceTagPosts(
        serverPosts: ReaderPostList,
        updateAction: UpdateAction,
        requestedTag: ReaderTag,
    ) = when (updateAction) {
        UpdateAction.REQUEST_REFRESH -> true
        UpdateAction.REQUEST_NEWER -> readerPostTableWrapper.getNumPostsWithTag(requestedTag) > 0 &&
            !readerPostTableWrapper.hasOverlap(serverPosts, requestedTag)
        UpdateAction.REQUEST_OLDER -> false
    }
}
