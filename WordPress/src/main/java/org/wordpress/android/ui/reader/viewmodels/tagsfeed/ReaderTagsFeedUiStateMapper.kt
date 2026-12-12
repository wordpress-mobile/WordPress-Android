package org.wordpress.android.ui.reader.viewmodels.tagsfeed

import org.wordpress.android.models.ReaderPost
import org.wordpress.android.models.ReaderPostList
import org.wordpress.android.models.ReaderTag
import org.wordpress.android.ui.reader.accent.ReaderImageAccentSampler
import org.wordpress.android.ui.reader.saved.ReaderSavedPostsRepository
import org.wordpress.android.ui.reader.utils.ReaderUtilsWrapper
import org.wordpress.android.ui.reader.views.compose.tagsfeed.TagsFeedPostItem
import org.wordpress.android.util.DateTimeUtilsWrapper
import org.wordpress.android.util.DisplayUtilsWrapper
import org.wordpress.android.util.UrlUtilsWrapper
import javax.inject.Inject

class ReaderTagsFeedUiStateMapper @Inject constructor(
    private val dateTimeUtilsWrapper: DateTimeUtilsWrapper,
    private val readerUtilsWrapper: ReaderUtilsWrapper,
    private val urlUtilsWrapper: UrlUtilsWrapper,
    private val displayUtilsWrapper: DisplayUtilsWrapper,
    private val imageAccentSampler: ReaderImageAccentSampler,
    private val savedPostsRepository: ReaderSavedPostsRepository,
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
        onSaveClick: (TagsFeedPostItem) -> Unit,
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
                    postImageUrl = tileImageUrl(post),
                    postImageSourceUrl = post.featuredImage.takeIf { it.isNotBlank() },
                    isPostLiked = post.isLikedByCurrentUser,
                    postId = post.postId,
                    blogId = post.blogId,
                    onSiteClick = onSiteClick,
                    onPostCardClick = onPostCardClick,
                    onPostLikeClick = onPostLikeClick,
                    onPostMoreMenuClick = onPostMoreMenuClick,
                    // reads the saved posts' cache, as the gallery's tiles do, so it's called off the main thread
                    isSaved = savedPostsRepository.isSaved(post),
                    onSaveClick = onSaveClick,
                    canLike = post.canLikePost(),
                    tagSlug = tag.tagSlug,
                )
            }
        ),
        onItemEnteredView = onItemEnteredView,
    )

    /**
     * The post's featured image at the display's width, rather than at full size, which is the size the post's detail
     * asks for too. Starts sampling its accent color, which the tile shows while the image loads.
     */
    private fun tileImageUrl(post: ReaderPost): String {
        val source = post.featuredImage?.takeIf { it.isNotBlank() } ?: return ""
        // height 0 asks Photon for the width only, so the image keeps its shape
        fun resized(width: Int) =
            readerUtilsWrapper.getResizedImageUrl(source, width, 0, post.isPrivate, post.isPrivateAtomic)
        imageAccentSampler.enqueue(source) { resized(ReaderImageAccentSampler.SAMPLE_SIZE_PX) }
        return resized(displayUtilsWrapper.getDisplayPixelWidth())
    }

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
