package org.wordpress.android.datasets.wrappers

import dagger.Reusable
import org.wordpress.android.datasets.ReaderPostTable
import org.wordpress.android.models.ReaderPost
import org.wordpress.android.models.ReaderPostList
import org.wordpress.android.models.ReaderTag
import org.wordpress.android.ui.reader.actions.ReaderActions.UpdateResult
import javax.inject.Inject

@Reusable
class ReaderPostTableWrapper @Inject constructor() {
    fun getBlogPost(blogId: Long, postId: Long, excludeTextColumn: Boolean): ReaderPost? =
        ReaderPostTable.getBlogPost(blogId, postId, excludeTextColumn)

    fun getFeedPost(blogId: Long, postId: Long, excludeTextColumn: Boolean): ReaderPost? = ReaderPostTable
        .getFeedPost(blogId, postId, excludeTextColumn)

    fun isPostFollowed(post: ReaderPost): Boolean = ReaderPostTable.isPostFollowed(post)

    fun setLikesForPost(post: ReaderPost, numLikes: Int, isLikedByCurrentUser: Boolean) =
        ReaderPostTable.setLikesForPost(post, numLikes, isLikedByCurrentUser)

    fun isPostSeen(post: ReaderPost): Boolean = ReaderPostTable.isPostSeen(post)

    fun setPostSeenStatusInDb(post: ReaderPost, isSeen: Boolean) = ReaderPostTable.setPostSeenStatus(post, isSeen)

    fun getPostsWithTag(
        readerTag: ReaderTag,
        maxRows: Int,
        excludeTextColumn: Boolean
    ): ReaderPostList =
        ReaderPostTable.getPostsWithTag(readerTag, maxRows, excludeTextColumn)

    fun getNumPostsWithTag(readerTag: ReaderTag): Int = ReaderPostTable.getNumPostsWithTag(readerTag)

    fun getBookmarkedPosts(): ReaderPostList = ReaderPostTable.getBookmarkedPosts()

    fun purgeUnbookmarkedPostsWithBookmarkTag(): Int = ReaderPostTable.purgeUnbookmarkedPostsWithBookmarkTag()

    fun setBookmarkFlag(blogId: Long, postId: Long, bookmark: Boolean) =
        ReaderPostTable.setBookmarkFlag(blogId, postId, bookmark)

    fun addOrUpdatePosts(readerTag: ReaderTag?, posts: ReaderPostList) =
        ReaderPostTable.addOrUpdatePosts(readerTag, posts)

    fun replacePostsWithTag(tag: ReaderTag, posts: ReaderPostList) = ReaderPostTable.replacePostsWithTag(tag, posts)

    fun isBlockedPost(post: ReaderPost): Boolean = ReaderPostTable.isBlockedPost(post)

    fun addOlderPostsWithTag(tag: ReaderTag, posts: ReaderPostList, replaceCount: Int): Boolean =
        ReaderPostTable.addOlderPostsWithTag(tag, posts, replaceCount)

    fun comparePosts(posts: ReaderPostList, tag: ReaderTag?): UpdateResult = ReaderPostTable.comparePosts(posts, tag)

    fun updateBookmarkedPostPseudoId(posts: ReaderPostList) = ReaderPostTable.updateBookmarkedPostPseudoId(posts)

    fun hasOverlap(posts: ReaderPostList?, tag: ReaderTag): Boolean = ReaderPostTable.hasOverlap(posts, tag)
}
