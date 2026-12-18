package org.wordpress.android.ui.reader.sources

import dagger.Reusable
import org.wordpress.android.datasets.wrappers.ReaderPostTableWrapper
import org.wordpress.android.datasets.wrappers.ReaderTagTableWrapper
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
    private val readerTagTableWrapper: ReaderTagTableWrapper,
    private val appPrefsWrapper: AppPrefsWrapper,
    private val replaceGate: ReaderPostReplaceGate,
) {
    /**
     * Save the list of posts to the local database, replacing a tag's posts when they can't be joined to the new ones.
     *
     * Ideally this should be a suspend function but since it's being ultimately used by Java in some scenarios we
     * are keeping it blocking for now and it's up to the caller to run it in a coroutine or different thread.
     *
     * @param replaceCount The tag's replace count when older posts were requested.
     */
    fun saveUpdatedPosts(
        serverPosts: ReaderPostList,
        updateAction: UpdateAction,
        requestedTag: ReaderTag?,
        replaceCount: Int? = null,
    ): ReaderActions.UpdateResult {
        val updateResult = readerPostTableWrapper.comparePosts(serverPosts, requestedTag)
        var result = updateResult
        if (updateResult.isNewOrChanged || isFollowedTagsRefresh(updateAction, requestedTag)) {
            if (requestedTag != null && shouldReplaceTagPosts(serverPosts, updateAction, requestedTag)) {
                // replacing would delete the posts being read, so the list asks again once it's back at the top
                if (replaceGate.isHeld(requestedTag)) {
                    AppLog.d(AppLog.T.READER, "requested posts response = DEFERRED")
                    return ReaderActions.UpdateResult.DEFERRED
                }
                readerPostTableWrapper.replacePostsWithTag(requestedTag, serverPosts)
                // the posts the list and pager show were deleted, which they need to know
                result = ReaderActions.UpdateResult.REPLACED
            } else if (requestedTag != null && replaceCount != null) {
                // not added when the tag's posts were replaced while these older ones were on their way
                if (!readerPostTableWrapper.addOlderPostsWithTag(requestedTag, serverPosts, replaceCount)) {
                    result = ReaderActions.UpdateResult.UNCHANGED
                }
            } else {
                readerPostTableWrapper.addOrUpdatePosts(requestedTag, serverPosts)
            }

            if (appPrefsWrapper.shouldUpdateBookmarkPostsPseudoIds(requestedTag)) {
                readerPostTableWrapper.updateBookmarkedPostPseudoId(serverPosts)
                appPrefsWrapper.setBookmarkPostsPseudoIdsUpdated()
            }
        }
        // remember when the tag's newer posts were last saved, so they aren't asked for again too soon
        if (requestedTag != null && updateAction != UpdateAction.REQUEST_OLDER) {
            readerTagTableWrapper.setTagLastUpdated(requestedTag)
        }
        AppLog.d(AppLog.T.READER, "requested posts response = $result")
        return result
    }

    /**
     * Latest and Recommended are built from the followed tags, so their refresh replaces their posts even when the
     * ones they got are all saved already: the rest may be from a tag that's been unfollowed
     */
    private fun isFollowedTagsRefresh(updateAction: UpdateAction, tag: ReaderTag?) =
        updateAction == UpdateAction.REQUEST_REFRESH && tag != null && (tag.isLatestStream() || tag.isDiscoverStream())

    /**
     * A refresh always replaces the tag's posts. So does a request for newer posts that shares no post with the
     * saved ones, since there may be more new posts between the two, and the list would skip them - unless none
     * of the new posts can be shown. A Discover stream's newer posts always replace them: it pages with a handle
     * that only follows on from its own first page, so merged into the saved posts it would page into posts
     * already saved.
     */
    private fun shouldReplaceTagPosts(
        serverPosts: ReaderPostList,
        updateAction: UpdateAction,
        requestedTag: ReaderTag,
    ) = when (updateAction) {
        UpdateAction.REQUEST_REFRESH -> true
        UpdateAction.REQUEST_NEWER -> readerPostTableWrapper.getNumPostsWithTag(requestedTag) > 0 &&
            (requestedTag.isDiscoverStream || !readerPostTableWrapper.hasOverlap(serverPosts, requestedTag)) &&
            serverPosts.any { !readerPostTableWrapper.isBlockedPost(it) }
        UpdateAction.REQUEST_OLDER -> false
    }
}
