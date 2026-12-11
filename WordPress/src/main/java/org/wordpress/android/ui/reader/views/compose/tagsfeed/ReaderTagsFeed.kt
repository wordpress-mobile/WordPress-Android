package org.wordpress.android.ui.reader.views.compose.tagsfeed

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.ui.semantics.Role
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.ExperimentalMaterialApi
import androidx.compose.material.pullrefresh.PullRefreshIndicator
import androidx.compose.material.pullrefresh.pullRefresh
import androidx.compose.material.pullrefresh.rememberPullRefreshState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.rememberNestedScrollInteropConnection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.wordpress.android.R
import org.wordpress.android.models.ReaderTag
import org.wordpress.android.models.ReaderTagType
import org.wordpress.android.ui.compose.theme.AppColor
import org.wordpress.android.ui.compose.theme.AppThemeM3
import org.wordpress.android.ui.compose.unit.Margin
import org.wordpress.android.ui.reader.discover.ReaderPostCardAction
import org.wordpress.android.ui.reader.viewmodels.tagsfeed.ReaderTagsFeedViewModel.ErrorType
import org.wordpress.android.ui.reader.viewmodels.tagsfeed.ReaderTagsFeedViewModel.PostList
import org.wordpress.android.ui.reader.viewmodels.tagsfeed.ReaderTagsFeedViewModel.TagChip
import org.wordpress.android.ui.reader.viewmodels.tagsfeed.ReaderTagsFeedViewModel.TagFeedItem
import org.wordpress.android.ui.reader.viewmodels.tagsfeed.ReaderTagsFeedViewModel.UiState
import org.wordpress.android.ui.reader.accent.readerImageMeta
import org.wordpress.android.ui.reader.views.compose.ReaderTileCorner
import org.wordpress.android.ui.reader.views.compose.ReaderTileImage
import org.wordpress.android.ui.reader.views.compose.ReaderTileScrim
import org.wordpress.android.ui.reader.views.compose.readerTileAccent
import org.wordpress.android.ui.reader.views.compose.postlist.KeepTopInViewOnPrepend

@Composable
fun ReaderTagsFeed(uiState: UiState) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .padding(bottom = 48.dp),
    ) {
        when (uiState) {
            is UiState.Loading -> Loading()
            is UiState.Loaded -> Loaded(uiState)
            is UiState.Empty -> Empty(uiState)
            is UiState.NoConnection -> NoConnection(uiState)
            is UiState.Initial -> {
                // no-op
            }
        }
    }
}

@OptIn(ExperimentalMaterialApi::class)
@Composable
private fun Loaded(uiState: UiState.Loaded) {
    val pullRefreshState = rememberPullRefreshState(
        refreshing = uiState.isRefreshing,
        onRefresh = {
            uiState.onRefresh()
        }
    )
    Box(
        modifier = Modifier
            .fillMaxSize()
            .pullRefresh(state = pullRefreshState),
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(rememberNestedScrollInteropConnection()),
        ) {
            items(
                items = uiState.data,
                key = { it.tagChip.tag.tagSlug }
            ) { item ->
                val tagChip = item.tagChip
                val postList = item.postList

                LaunchedEffect(item.postList) {
                    item.onEnteredView()
                }

                val backgroundColor = if (isSystemInDarkTheme()) {
                    AppColor.White.copy(alpha = 0.12F)
                } else {
                    AppColor.Black.copy(alpha = 0.08F)
                }

                Column(
                    modifier = Modifier
                        .animateItem()
                        .fillMaxWidth()
                        .padding(
                            top = Margin.Large.value,
                            bottom = Margin.ExtraExtraMediumLarge.value,
                        )
                ) {
                    TagHeader(tagChip, lead = (postList as? PostList.Loaded)?.items?.firstOrNull())
                    Spacer(modifier = Modifier.height(Margin.Medium.value))
                    // Posts list UI
                    when (postList) {
                        is PostList.Initial, is PostList.Loading -> PostListLoading()
                        is PostList.Loaded -> PostListLoaded(postList, tagChip)
                        is PostList.Error -> PostListError(postList, tagChip, backgroundColor)
                    }
                }
            }
        }

        PullRefreshIndicator(
            refreshing = uiState.isRefreshing,
            state = pullRefreshState,
            modifier = Modifier.align(Alignment.TopCenter),
        )
    }
}

@Composable
private fun Loading() {
    val fetchingPostsLabel = stringResource(id = R.string.posts_fetching)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .clearAndSetSemantics {
                contentDescription = fetchingPostsLabel
            },
        userScrollEnabled = false,
    ) {
        val numberOfLoadingRows = 3
        repeat(numberOfLoadingRows) {
            item {
                val backgroundColor = if (isSystemInDarkTheme()) {
                    AppColor.White.copy(alpha = 0.12F)
                } else {
                    AppColor.Black.copy(alpha = 0.08F)
                }
                Spacer(modifier = Modifier.height(Margin.Large.value))
                Box(
                    modifier = Modifier
                        .padding(start = Margin.Large.value)
                        .width(120.dp)
                        .height(28.dp)
                        .clip(shape = RoundedCornerShape(8.dp))
                        .background(backgroundColor),
                )

                Spacer(modifier = Modifier.height(Margin.Medium.value))
                PostListLoading()
            }
        }
    }
}

@Composable
private fun Empty(uiState: UiState.Empty) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Title
        Text(
            modifier = Modifier
                .padding(
                    start = Margin.ExtraExtraMediumLarge.value,
                    end = Margin.ExtraExtraMediumLarge.value,
                    bottom = Margin.Medium.value,
                ),
            text = stringResource(id = R.string.reader_discover_empty_title),
            textAlign = TextAlign.Center,
            fontSize = 20.sp,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        // Subtitle
        Text(
            modifier = Modifier
                .padding(
                    start = Margin.ExtraExtraMediumLarge.value,
                    end = Margin.ExtraExtraMediumLarge.value,
                    bottom = Margin.Large.value,
                ),
            text = stringResource(id = R.string.reader_discover_empty_subtitle_follow),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        // Button
        Button(
            onClick = uiState.onOpenTagsListClick,
            modifier = Modifier.padding(
                start = Margin.ExtraMediumLarge.value,
                end = Margin.ExtraMediumLarge.value,
                bottom = Margin.ExtraLarge.value,
            ),
            contentPadding = PaddingValues(
                horizontal = 32.dp,
                vertical = 8.dp,
            ),
            elevation = ButtonDefaults.buttonElevation(
                defaultElevation = 0.dp,
                pressedElevation = 0.dp,
            ),
            colors = ButtonDefaults.buttonColors(
                contentColor = MaterialTheme.colorScheme.onPrimary,
                containerColor = MaterialTheme.colorScheme.onSurface,
            ),
        ) {
            Text(
                modifier = Modifier
                    .align(Alignment.CenterVertically),
                style = MaterialTheme.typography.titleMedium,
                text = stringResource(id = R.string.reader_discover_empty_button_text),
                overflow = TextOverflow.Ellipsis,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun NoConnection(uiState: UiState.NoConnection) {
    val backgroundColor = if (isSystemInDarkTheme()) {
        AppColor.White.copy(alpha = 0.12F)
    } else {
        AppColor.Black.copy(alpha = 0.08F)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        ErrorMessage(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth(),
            backgroundColor = backgroundColor,
            titleText = stringResource(R.string.no_connection_error_title),
            descriptionText = stringResource(R.string.no_connection_error_description),
            actionText = stringResource(R.string.reader_tags_feed_error_retry),
            onActionClick = uiState.onRetryClick,
        )
    }
}

@Composable
private fun PostListLoading() {
    val loadingLabel = stringResource(id = R.string.loading)
    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .clearAndSetSemantics {
                contentDescription = loadingLabel
            },
        userScrollEnabled = false,
        horizontalArrangement = Arrangement.spacedBy(TileSpacing),
        contentPadding = PaddingValues(horizontal = Margin.Large.value),
    ) {
        items(ReaderTagsFeedComposeUtils.LOADING_POSTS_COUNT) { index ->
            ReaderTagsFeedPostListItemLoading(lead = index == 0)
        }
    }
}

/**
 * The tag's name, which opens its stream, with a bar in the color of the row's [lead] post
 */
@Composable
private fun TagHeader(tagChip: TagChip, lead: TagsFeedPostItem?) {
    val accent = lead?.let {
        val hasImage = it.postImageUrl.isNotBlank() && it.postImageSourceUrl.isNotBlank()
        val meta = readerImageMeta(it.postImageSourceUrl.takeIf { hasImage })
        readerTileAccent(it.blogId, it.postId, meta?.accent)
    } ?: MaterialTheme.colorScheme.primary
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button) { tagChip.onTagChipClick(tagChip.tag) }
            .padding(horizontal = Margin.Large.value, vertical = Margin.Small.value),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(22.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(accent)
        )
        Text(
            text = tagChip.tag.tagTitle,
            modifier = Modifier
                .padding(start = Margin.Medium.value)
                .weight(1f, fill = false),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PostListLoaded(
    postList: PostList.Loaded,
    tagChip: TagChip,
) {
    val listState = rememberLazyListState()
    // keyed, so the card under the reader's thumb stays put when fresh posts replace cached ones; a row still at
    // its start scrolls back to show them
    KeepTopInViewOnPrepend(
        firstKey = postList.items.firstOrNull()?.let(::postKey),
        scrollToPosition = null,
        isAtTop = { !listState.canScrollBackward },
        scrollToTop = { listState.requestScrollToItem(0) },
    )
    LazyRow(
        state = listState,
        modifier = Modifier
            .fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(TileSpacing),
        contentPadding = PaddingValues(horizontal = Margin.Large.value),
        // a fling settles with a tile at the row's start, rather than part way through one
        flingBehavior = rememberSnapFlingBehavior(listState, SnapPosition.Start),
    ) {
        itemsIndexed(
            items = postList.items,
            key = { _, item -> postKey(item) },
        ) { index, postItem ->
            val lead = index == 0
            ReaderTagsFeedPostListItem(
                item = postItem,
                modifier = Modifier.width(
                    if (lead) ReaderTagsFeedComposeUtils.LeadItemWidth else ReaderTagsFeedComposeUtils.PostItemWidth
                ),
                lead = lead,
            )
        }
        item {
            SeeMoreTile(
                tagChip = tagChip,
                images = postList.items.map { it.postImageUrl }.filter { it.isNotBlank() }.take(MOSAIC_IMAGES),
            )
        }
    }
}

/**
 * The row's last tile, which opens the tag's stream: up to three of the row's images, under the words
 */
@Composable
private fun SeeMoreTile(tagChip: TagChip, images: List<String>) {
    Box(
        modifier = Modifier
            .width(ReaderTagsFeedComposeUtils.PostItemWidth)
            .height(ReaderTagsFeedComposeUtils.PostItemHeight)
            .clip(RoundedCornerShape(ReaderTileCorner))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(role = Role.Button) { tagChip.onMoreFromTagClick(tagChip.tag) },
    ) {
        if (images.isNotEmpty()) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(MosaicGap)) {
                ReaderTileImage(images[0], Modifier.weight(1f).fillMaxHeight())
                if (images.size > 1) {
                    Column(
                        Modifier.weight(1f).fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(MosaicGap),
                    ) {
                        images.drop(1).forEach { ReaderTileImage(it, Modifier.weight(1f).fillMaxWidth()) }
                    }
                }
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(ReaderTileScrim)
            )
        }
        val textColor = if (images.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else Color.White
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.reader_tags_feed_see_more_from_tag, tagChip.tag.tagDisplayName),
                modifier = Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = textColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = textColor,
            )
        }
    }
}

@Composable
private fun PostListError(
    postList: PostList.Error,
    tagChip: TagChip,
    backgroundColor: Color,
) {
    val tagName = tagChip.tag.tagDisplayName
    val errorMessage = when (postList.type) {
        is ErrorType.Default -> stringResource(R.string.reader_tags_feed_loading_error_description)
        is ErrorType.NoContent -> stringResource(R.string.reader_tags_feed_no_content_error_description, tagName)
    }

    ErrorMessage(
        modifier = Modifier
            .heightIn(min = ReaderTagsFeedComposeUtils.PostItemHeight)
            .fillMaxWidth(),
        backgroundColor = backgroundColor,
        titleText = stringResource(id = R.string.reader_tags_feed_error_title, tagName),
        descriptionText = errorMessage,
        actionText = stringResource(R.string.reader_tags_feed_error_retry),
        onActionClick = { postList.onRetryClick(tagChip.tag) }
    )
}

@Composable
private fun ErrorMessage(
    backgroundColor: Color,
    titleText: String,
    descriptionText: String,
    actionText: String,
    modifier: Modifier = Modifier,
    onActionClick: () -> Unit,
) {
    Column(
        modifier = modifier
            .semantics(mergeDescendants = true) {}
            .padding(start = 60.dp, end = 60.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            modifier = Modifier
                .background(
                    color = backgroundColor,
                    shape = CircleShape
                )
                .padding(Margin.Medium.value),
            painter = painterResource(R.drawable.ic_wifi_off_24px),
            tint = MaterialTheme.colorScheme.onSurface,
            contentDescription = null
        )
        Spacer(modifier = Modifier.height(Margin.ExtraMediumLarge.value))
        Text(
            text = titleText,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(Margin.Small.value))
        Text(
            text = descriptionText,
            style = MaterialTheme.typography.bodySmall,
            color = if (isSystemInDarkTheme()) {
                AppColor.White.copy(alpha = 0.4F)
            } else {
                AppColor.Black.copy(alpha = 0.4F)
            },
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(Margin.Large.value))
        Button(
            onClick = onActionClick,
            modifier = Modifier
                .height(36.dp)
                .widthIn(min = 114.dp),
            elevation = ButtonDefaults.buttonElevation(
                defaultElevation = 0.dp,
                pressedElevation = 0.dp,
            ),
            colors = ButtonDefaults.buttonColors(
                contentColor = MaterialTheme.colorScheme.onPrimary,
                containerColor = MaterialTheme.colorScheme.onSurface,
            ),
            shape = RoundedCornerShape(50),
        ) {
            Text(
                modifier = Modifier
                    .align(Alignment.CenterVertically),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.surface,
                text = actionText,
            )
        }
    }
}

private fun postKey(item: TagsFeedPostItem) = "${item.blogId}-${item.postId}"

private const val MOSAIC_IMAGES = 3
private val MosaicGap = 2.dp
private val TileSpacing = 12.dp

data class TagsFeedPostItem(
    val siteName: String,
    val postDateLine: String,
    val postTitle: String,
    val postExcerpt: String,
    val postImageUrl: String,
    // the featured image [postImageUrl] is a copy of, which keys its accent color and the detail's placeholder
    val postImageSourceUrl: String = "",
    val postNumberOfLikesText: String,
    val postNumberOfCommentsText: String,
    val isPostLiked: Boolean,
    val isLikeButtonEnabled: Boolean,
    val postId: Long,
    val blogId: Long,
    val onSiteClick: (TagsFeedPostItem) -> Unit,
    val onPostCardClick: (TagsFeedPostItem) -> Unit,
    val onPostLikeClick: (TagsFeedPostItem) -> Unit,
    val onPostMoreMenuClick: (TagsFeedPostItem) -> Unit,
    // the tag whose row shows this card, since a post under two tags has a card in each
    val tagSlug: String = "",
    // set by the view model while this card's more menu is open
    val moreMenu: TagsFeedMoreMenu? = null,
)

data class TagsFeedMoreMenu(
    val items: List<ReaderPostCardAction>,
    val onDismiss: () -> Unit,
)

@Preview
@Preview(uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun ReaderTagsFeedLoaded() {
    AppThemeM3 {
        val postListLoaded = PostList.Loaded(
            listOf(
                TagsFeedPostItem(
                    siteName = "Site Name 1",
                    postDateLine = "1h",
                    postTitle = "Post Title 1",
                    postExcerpt = "Post excerpt 1",
                    postImageUrl = "postImageUrl1",
                    postNumberOfLikesText = "15 likes",
                    postNumberOfCommentsText = "",
                    isPostLiked = true,
                    isLikeButtonEnabled = true,
                    postId = 123L,
                    blogId = 123L,
                    onSiteClick = {},
                    onPostCardClick = {},
                    onPostLikeClick = {},
                    onPostMoreMenuClick = {},
                ),
                TagsFeedPostItem(
                    siteName = "Site Name 2",
                    postDateLine = "2h",
                    postTitle = "Post Title 2",
                    postExcerpt = "Post excerpt 2",
                    postImageUrl = "postImageUrl2",
                    postNumberOfLikesText = "",
                    postNumberOfCommentsText = "3 comments",
                    isPostLiked = true,
                    isLikeButtonEnabled = true,
                    postId = 456L,
                    blogId = 456L,
                    onSiteClick = {},
                    onPostCardClick = {},
                    onPostLikeClick = {},
                    onPostMoreMenuClick = {},
                ),
                TagsFeedPostItem(
                    siteName = "Site Name 3",
                    postDateLine = "3h",
                    postTitle = "Post Title 3",
                    postExcerpt = "Post excerpt 3",
                    postImageUrl = "postImageUrl3",
                    postNumberOfLikesText = "123 likes",
                    postNumberOfCommentsText = "9 comments",
                    isPostLiked = true,
                    isLikeButtonEnabled = true,
                    postId = 789L,
                    blogId = 789L,
                    onSiteClick = {},
                    onPostCardClick = {},
                    onPostLikeClick = {},
                    onPostMoreMenuClick = {},
                ),
                TagsFeedPostItem(
                    siteName = "Site Name 4",
                    postDateLine = "4h",
                    postTitle = "Post Title 4",
                    postExcerpt = "Post excerpt 4",
                    postImageUrl = "postImageUrl4",
                    postNumberOfLikesText = "1234 likes",
                    postNumberOfCommentsText = "91 comments",
                    isPostLiked = true,
                    isLikeButtonEnabled = true,
                    postId = 1234L,
                    blogId = 1234L,
                    onSiteClick = {},
                    onPostCardClick = {},
                    onPostLikeClick = {},
                    onPostMoreMenuClick = {},
                ),
                TagsFeedPostItem(
                    siteName = "Site Name 5",
                    postDateLine = "5h",
                    postTitle = "Post Title 5",
                    postExcerpt = "Post excerpt 5",
                    postImageUrl = "postImageUrl5",
                    postNumberOfLikesText = "12 likes",
                    postNumberOfCommentsText = "34 comments",
                    isPostLiked = true,
                    isLikeButtonEnabled = true,
                    postId = 5678L,
                    blogId = 5678L,
                    onSiteClick = {},
                    onPostCardClick = {},
                    onPostLikeClick = {},
                    onPostMoreMenuClick = {},
                ),
            )
        )
        ReaderTagsFeed(
            uiState = UiState.Loaded(
                data = List(4) {
                    val tagName = "Tag ${it + 1}"
                    TagFeedItem(
                        tagChip = TagChip(
                            tag = ReaderTag(
                                tagName,
                                tagName,
                                tagName,
                                tagName,
                                ReaderTagType.TAGS,
                            ),
                            onTagChipClick = {},
                            onMoreFromTagClick = {},
                        ),
                        postList = postListLoaded
                    )
                }
            )
        )
    }
}

@Preview
@Preview(uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun ReaderTagsFeedLoading() {
    AppThemeM3 {
        ReaderTagsFeed(
            uiState = UiState.Loading
        )
    }
}

@Preview
@Preview(uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun ReaderTagsFeedEmpty() {
    AppThemeM3 {
        ReaderTagsFeed(
            uiState = UiState.Empty(
                onOpenTagsListClick = {},
            )
        )
    }
}
