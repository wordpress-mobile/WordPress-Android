package org.wordpress.android.ui.reader.views.compose.tagsfeed

import android.content.res.Configuration
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.wordpress.android.R
import org.wordpress.android.ui.compose.theme.AppThemeM3
import org.wordpress.android.ui.reader.viewmodels.tagsfeed.ReaderTagsFeedViewModel.TagChip
import org.wordpress.android.ui.reader.accent.readerImageMeta
import org.wordpress.android.ui.reader.views.compose.ReaderTileCorner
import org.wordpress.android.ui.reader.views.compose.ReaderTileImage
import org.wordpress.android.ui.reader.views.compose.ReaderTileScrim
import org.wordpress.android.ui.reader.views.compose.postcard.ReaderPostMoreMenuItem
import org.wordpress.android.ui.reader.views.compose.readerTileAccent
import org.wordpress.android.ui.reader.views.compose.tagsfeed.ReaderTagsFeedComposeUtils.PostItemHeight

private const val TITLE_MAX_LINES = 3
private const val SECONDARY_ALPHA = 0.8f
private const val DISABLED_ALPHA = 0.5f
private const val TAG_PILL_ALPHA = 0.45f
private val TilePadding = 14.dp

/**
 * A post in a tag's row: its image full-bleed with the words over a scrim, or, without an image, its title and
 * excerpt in white on its accent color. A tap opens the post and a long press opens its menu. The [lead] tile, the
 * row's first, is wider and its title larger, and shows the row's [tagChip] above its words.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ReaderTagsFeedPostListItem(
    item: TagsFeedPostItem,
    modifier: Modifier = Modifier,
    lead: Boolean = false,
    tagChip: TagChip? = null,
) = with(item) {
    val hasImage = postImageUrl.isNotBlank()
    val meta = readerImageMeta(postImageSourceUrl.takeIf { hasImage && it.isNotBlank() })
    Box(
        modifier = modifier
            .height(PostItemHeight)
            .clip(RoundedCornerShape(ReaderTileCorner))
            .background(readerTileAccent(blogId, postId, meta?.accent))
            .combinedClickable(
                onClick = { onPostCardClick(item) },
                onLongClick = { onPostMoreMenuClick(item) },
            )
            .itemSemanticsModifier(item, tagChip),
    ) {
        if (hasImage) {
            ReaderTileImage(postImageUrl, Modifier.fillMaxSize(), sourceUrl = postImageSourceUrl)
            Box(
                Modifier
                    .fillMaxSize()
                    .background(ReaderTileScrim)
            )
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(TilePadding),
        ) {
            tagChip?.let {
                TagPill(it)
                if (!hasImage) Spacer(Modifier.height(10.dp))
            }
            if (hasImage) Spacer(Modifier.weight(1f))
            Text(
                text = postTitle,
                fontSize = if (lead) 22.sp else 17.sp,
                lineHeight = if (lead) 28.sp else 22.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = TITLE_MAX_LINES,
                overflow = TextOverflow.Ellipsis,
            )
            if (!hasImage) {
                // as much of the excerpt as fits above the footer
                Text(
                    text = postExcerpt,
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .weight(1f),
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = Color.White.copy(alpha = SECONDARY_ALPHA),
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = "$siteName · $postDateLine",
                modifier = Modifier
                    .padding(top = 6.dp)
                    .clickable { onSiteClick(item) },
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = SECONDARY_ALPHA),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            ActionRow(item)
        }
    }
}

/** The like button, the like and comment counts, and the "⋮" menu button */
@Composable
private fun ActionRow(item: TagsFeedPostItem) = with(item) {
    val secondaryColor = Color.White.copy(alpha = SECONDARY_ALPHA)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(
                if (isPostLiked) R.drawable.ic_like_fill_new_24dp else R.drawable.ic_like_outline_new_24dp
            ),
            contentDescription = stringResource(
                if (isPostLiked) R.string.mnu_comment_liked else R.string.reader_label_like
            ),
            tint = Color.White.copy(alpha = if (isLikeButtonEnabled) 1f else DISABLED_ALPHA),
            modifier = Modifier
                .size(22.dp)
                .clickable(
                    interactionSource = null,
                    indication = ripple(bounded = false),
                    enabled = isLikeButtonEnabled,
                    role = Role.Button,
                    onClick = { onPostLikeClick(item) },
                ),
        )
        Text(
            text = listOf(postNumberOfLikesText, postNumberOfCommentsText)
                .filter { it.isNotBlank() }
                .joinToString(" · "),
            modifier = Modifier
                .padding(start = 8.dp)
                .weight(1f),
            style = MaterialTheme.typography.labelMedium,
            color = secondaryColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        MoreMenu(item, secondaryColor)
    }
}

/**
 * The row's tag, on its first tile, which opens the tag's stream
 */
@Composable
private fun TagPill(tagChip: TagChip) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(Color.Black.copy(alpha = TAG_PILL_ALPHA))
            .clickable(role = Role.Button) { tagChip.onTagChipClick(tagChip.tag) }
            .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = tagChip.tag.tagTitle,
            modifier = Modifier.weight(1f, fill = false),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = Color.White,
        )
    }
}

@Composable
private fun MoreMenu(item: TagsFeedPostItem, tint: Color) {
    // the menu sits in the button's box, so it drops down from the button rather than the tile's corner
    Box {
        Icon(
            imageVector = Icons.Rounded.MoreVert,
            contentDescription = stringResource(R.string.show_more_desc),
            tint = tint,
            modifier = Modifier
                .size(20.dp)
                .clickable(
                    interactionSource = null,
                    indication = ripple(bounded = false),
                    role = Role.Button,
                    onClick = { item.onPostMoreMenuClick(item) },
                ),
        )
        // set once the post has been read, just after the tap
        val moreMenu = item.moreMenu
        DropdownMenu(expanded = moreMenu != null, onDismissRequest = { moreMenu?.onDismiss() }) {
            moreMenu?.items?.forEach { action ->
                ReaderPostMoreMenuItem(action) {
                    moreMenu.onDismiss()
                    it.onClicked(item.postId, item.blogId, it.type)
                }
            }
        }
    }
}

private fun Modifier.itemSemanticsModifier(item: TagsFeedPostItem, tagChip: TagChip?): Modifier = composed {
    val openPostActionLabel = stringResource(R.string.reader_tags_feed_action_label_open_post)
    val openBlogActionLabel = stringResource(R.string.reader_tags_feed_action_label_open_blog)

    val likeStateDescription = if (item.isPostLiked) stringResource(R.string.mnu_comment_liked) else null
    val likeActionLabel = if (item.isPostLiked) {
        stringResource(R.string.reader_tags_feed_action_label_unlike_post)
    } else {
        stringResource(R.string.reader_tags_feed_action_label_like_post)
    }

    val openMenuActionLabel = stringResource(R.string.reader_tags_feed_action_label_open_menu)
    val openTagActionLabel = tagChip?.let {
        stringResource(R.string.reader_tags_feed_see_more_from_tag, it.tag.tagDisplayName)
    }

    clearAndSetSemantics {
        // the pill's semantics are cleared with the rest of the tile's, so the tile announces the tag itself
        val tagPrefix = tagChip?.let { "${it.tag.tagTitle}, " }.orEmpty()
        contentDescription = "$tagPrefix${item.siteName}, ${item.postDateLine}, ${item.postTitle}"
        customActions = listOfNotNull(
            CustomAccessibilityAction(openPostActionLabel) {
                item.onPostCardClick(item)
                true
            },
            CustomAccessibilityAction(openBlogActionLabel) {
                item.onSiteClick(item)
                true
            },
            CustomAccessibilityAction(likeActionLabel) {
                item.onPostLikeClick(item)
                true
            },
            CustomAccessibilityAction(openMenuActionLabel) {
                item.onPostMoreMenuClick(item)
                true
            },
            tagChip?.let {
                CustomAccessibilityAction(openTagActionLabel.orEmpty()) {
                    it.onTagChipClick(it.tag)
                    true
                }
            },
        )
        likeStateDescription?.let { stateDescription = it }
    }
}

@Preview
@Preview(uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun ReaderTagsFeedPostListItemPreview() {
    val item = TagsFeedPostItem(
        siteName = "Site name",
        postDateLine = "1h",
        postTitle = "Lorem ipsum dolor sit amet, consectetur adipiscing elit",
        postExcerpt = "Integer pellentesque sapien sed urna fermentum posuere. Vivamus in pretium nisl. " +
                "Lorem ipsum dolor sit amet, consectetur adipiscing elit.",
        postImageUrl = "",
        postNumberOfLikesText = "15 likes",
        postNumberOfCommentsText = "4 comments",
        isPostLiked = true,
        isLikeButtonEnabled = true,
        blogId = 123L,
        postId = 123L,
        onSiteClick = {},
        onPostCardClick = {},
        onPostLikeClick = {},
        onPostMoreMenuClick = {},
    )
    AppThemeM3 {
        LazyRow(
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                ReaderTagsFeedPostListItem(
                    item,
                    Modifier.width(ReaderTagsFeedComposeUtils.LeadItemWidth),
                    lead = true,
                )
            }
            item {
                ReaderTagsFeedPostListItem(
                    item.copy(postId = 456L, isPostLiked = false, postNumberOfCommentsText = ""),
                    Modifier.width(ReaderTagsFeedComposeUtils.PostItemWidth),
                )
            }
        }
    }
}
