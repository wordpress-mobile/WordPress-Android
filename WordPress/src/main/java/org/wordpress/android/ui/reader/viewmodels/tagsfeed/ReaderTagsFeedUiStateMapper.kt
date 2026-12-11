package org.wordpress.android.ui.reader.viewmodels.tagsfeed

import org.wordpress.android.models.ReaderPostList
import org.wordpress.android.models.ReaderTag
import org.wordpress.android.ui.reader.utils.ReaderUtilsWrapper
import org.wordpress.android.ui.reader.views.compose.tagsfeed.TagsFeedPostItem
import org.wordpress.android.util.DateTimeUtilsWrapper
import org.wordpress.android.util.UrlUtilsWrapper
import javax.inject.Inject

class ReaderTagsFeedUiStateMapper @Inject constructor(
    private val dateTimeUtilsWrapper: DateTimeUtilsWrapper,
    private val readerUtilsWrapper: ReaderUtilsWrapper,
    private val urlUtilsWrapper: UrlUtilsWrapper,
) {
    @Suppress("LongParameterList")
    fun mapLoadedTagFeedItem(
        tag: ReaderTag,
        posts: ReaderPostList,
        onTagChipClick: (ReaderTag) -> Unit,
        onMoreFromTagClick: (ReaderTag) -> Unit,
        onSiteClick: (TagsFeedPostItem) -> Unit,
        onPostCardClick: (TagsFeedPostItem) -> Unit,
        onPostLikeClick: (TagsFeedPostItem) -> Unit,
        onPostMoreMenuClick: (TagsFeedPostItem) -> Unit,
        onItemEnteredView: (ReaderTagsFeedViewModel.TagFeedItem) -> Unit,
    ) = ReaderTagsFeedViewModel.TagFeedItem(
        tagChip = ReaderTagsFeedViewModel.TagChip(
            tag = tag,
            onTagChipClick = onTagChipClick,
            onMoreFromTagClick = onMoreFromTagClick,
        ),
        postList = ReaderTagsFeedViewModel.PostList.Loaded(
            // one card per post, which the view model and the row's keys both rely on
            posts.distinctBy { it.blogId to it.postId }.map { post ->
                TagsFeedPostItem(
                    siteName = post.blogName.takeIf { it.isNotBlank() }
                        ?: post.blogUrl.takeIf { it.isNotBlank() }
                            ?.let { urlUtilsWrapper.removeScheme(it) }
                        ?: post.authorName.takeIf { it.isNotBlank() }
                        ?: "",
                    postDateLine = dateTimeUtilsWrapper.javaDateToTimeSpan(
                        post.getDisplayDate(dateTimeUtilsWrapper)
                    ),
                    postTitle = post.title,
                    postExcerpt = post.excerpt,
                    postImageUrl = post.featuredImage,
                    postNumberOfLikesText = if (post.numLikes > 0) readerUtilsWrapper.getShortLikeLabelText(
                        numLikes = post.numLikes
                    ) else "",
                    postNumberOfCommentsText = if (post.numReplies > 0) readerUtilsWrapper.getShortCommentLabelText(
                        numComments = post.numReplies
                    ) else "",
                    isPostLiked = post.isLikedByCurrentUser,
                    isLikeButtonEnabled = true,
                    postId = post.postId,
                    blogId = post.blogId,
                    onSiteClick = onSiteClick,
                    onPostCardClick = onPostCardClick,
                    onPostLikeClick = onPostLikeClick,
                    onPostMoreMenuClick = onPostMoreMenuClick,
                    tagSlug = tag.tagSlug,
                )
            }
        ),
        onItemEnteredView = onItemEnteredView,
    )

    @Suppress("LongParameterList")
    fun mapErrorTagFeedItem(
        tag: ReaderTag,
        errorType: ReaderTagsFeedViewModel.ErrorType,
        onTagChipClick: (ReaderTag) -> Unit,
        onMoreFromTagClick: (ReaderTag) -> Unit,
        onRetryClick: (ReaderTag) -> Unit,
        onItemEnteredView: (ReaderTagsFeedViewModel.TagFeedItem) -> Unit,
    ): ReaderTagsFeedViewModel.TagFeedItem =
        ReaderTagsFeedViewModel.TagFeedItem(
            tagChip = ReaderTagsFeedViewModel.TagChip(
                tag = tag,
                onTagChipClick = onTagChipClick,
                onMoreFromTagClick = onMoreFromTagClick,
            ),
            postList = ReaderTagsFeedViewModel.PostList.Error(
                type = errorType,
                onRetryClick = onRetryClick,
            ),
            onItemEnteredView = onItemEnteredView,
        )

    @Suppress("LongParameterList")
    fun mapInitialPostsUiState(
        tags: List<ReaderTag>,
        isRefreshing: Boolean,
        onTagChipClick: (ReaderTag) -> Unit,
        onMoreFromTagClick: (ReaderTag) -> Unit,
        onItemEnteredView: (ReaderTagsFeedViewModel.TagFeedItem) -> Unit,
        onRefresh: () -> Unit,
    ): ReaderTagsFeedViewModel.UiState.Loaded =
        ReaderTagsFeedViewModel.UiState.Loaded(
            data = tags.map { tag ->
                mapInitialTagFeedItem(
                    tag = tag,
                    onTagChipClick = onTagChipClick,
                    onMoreFromTagClick = onMoreFromTagClick,
                    onItemEnteredView = onItemEnteredView,
                )
            },
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
        )

    fun mapInitialTagFeedItem(
        tag: ReaderTag,
        onTagChipClick: (ReaderTag) -> Unit,
        onMoreFromTagClick: (ReaderTag) -> Unit,
        onItemEnteredView: (ReaderTagsFeedViewModel.TagFeedItem) -> Unit,
    ): ReaderTagsFeedViewModel.TagFeedItem =
        ReaderTagsFeedViewModel.TagFeedItem(
            tagChip = ReaderTagsFeedViewModel.TagChip(
                tag = tag,
                onTagChipClick = onTagChipClick,
                onMoreFromTagClick = onMoreFromTagClick,
            ),
            postList = ReaderTagsFeedViewModel.PostList.Initial,
            onItemEnteredView = onItemEnteredView,
        )

    fun mapLoadingTagFeedItem(
        tag: ReaderTag,
        onTagChipClick: (ReaderTag) -> Unit,
        onMoreFromTagClick: (ReaderTag) -> Unit,
        onItemEnteredView: (ReaderTagsFeedViewModel.TagFeedItem) -> Unit,
    ): ReaderTagsFeedViewModel.TagFeedItem =
        ReaderTagsFeedViewModel.TagFeedItem(
            tagChip = ReaderTagsFeedViewModel.TagChip(
                tag = tag,
                onTagChipClick = onTagChipClick,
                onMoreFromTagClick = onMoreFromTagClick,
            ),
            postList = ReaderTagsFeedViewModel.PostList.Loading,
            onItemEnteredView = onItemEnteredView,
        )
}
