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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.wordpress.android.R
import org.wordpress.android.ui.compose.theme.AppThemeM3
import org.wordpress.android.ui.reader.accent.readerImageMeta
import org.wordpress.android.ui.reader.views.compose.ReaderTileCorner
import org.wordpress.android.ui.reader.views.compose.ReaderTileImage
import org.wordpress.android.ui.reader.views.compose.ReaderTileScrim
import org.wordpress.android.ui.reader.views.compose.postcard.ReaderPostMoreMenuItem
import org.wordpress.android.ui.reader.views.compose.readerTileAccent
import org.wordpress.android.ui.reader.views.compose.tagsfeed.ReaderTagsFeedComposeUtils.PostItemHeight

private const val TITLE_MAX_LINES = 3
private const val DISABLED_ALPHA = 0.5f
private val TilePadding = 14.dp
private val SecondaryWhite = Color.White.copy(alpha = 0.8f)

// the action icons are 22dp inside 48dp touch targets
private val ActionIconSize = 22.dp
private val ActionIconPadding = 13.dp
private val ActionTargetBleed = ActionIconPadding

/**
 * A post in a tag's row: its image full-bleed with the words over a scrim, or, without an image, its title and
 * excerpt in white on its accent color. A tap opens the post and a long press opens its menu. The [lead] tile, the
 * row's first, is wider and its title larger.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ReaderTagsFeedPostListItem(
    item: TagsFeedPostItem,
    modifier: Modifier = Modifier,
    lead: Boolean = false,
) = with(item) {
    val hasImage = postImageUrl.isNotBlank()
    val meta = readerImageMeta(postImageSourceUrl)
    Box(
        modifier = modifier
            .width(ReaderTagsFeedComposeUtils.itemWidth(lead))
            .height(PostItemHeight)
            .clip(RoundedCornerShape(ReaderTileCorner))
            .background(readerTileAccent(blogId, postId, meta?.accent))
            .combinedClickable(
                onClick = { onPostCardClick(item) },
                onLongClick = { onPostMoreMenuClick(item) },
            )
            .itemSemanticsModifier(item),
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
                    color = SecondaryWhite,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = "$siteName · $postDateLine",
                modifier = Modifier
                    .padding(top = 6.dp)
                    .clickable { onSiteClick(item) },
                style = MaterialTheme.typography.labelMedium,
                color = SecondaryWhite,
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
    Row(
        modifier = Modifier
            .padding(top = 2.dp)
            // the buttons' touch targets reach past the tile's padding, so their icons line up with the text above
            .bleedHorizontally(ActionTargetBleed),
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
                .minimumInteractiveComponentSize()
                .clickable(
                    interactionSource = null,
                    indication = ripple(bounded = false),
                    enabled = isLikeButtonEnabled,
                    role = Role.Button,
                    onClick = { onPostLikeClick(item) },
                )
                .padding(ActionIconPadding)
                .size(ActionIconSize),
        )
        Text(
            text = listOf(postNumberOfLikesText, postNumberOfCommentsText)
                .filter { it.isNotBlank() }
                .joinToString(" · "),
            modifier = Modifier
                .padding(start = 8.dp)
                .weight(1f),
            style = MaterialTheme.typography.labelMedium,
            color = SecondaryWhite,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        MoreMenu(item)
    }
}

@Composable
private fun MoreMenu(item: TagsFeedPostItem) {
    // the menu sits in the button's box, so it drops down from the button rather than the tile's corner
    Box {
        Icon(
            imageVector = Icons.Rounded.MoreVert,
            contentDescription = stringResource(R.string.show_more_desc),
            tint = SecondaryWhite,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .clickable(
                    interactionSource = null,
                    indication = ripple(bounded = false),
                    role = Role.Button,
                    onClick = { item.onPostMoreMenuClick(item) },
                )
                .padding(ActionIconPadding)
                .size(ActionIconSize),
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

private fun Modifier.itemSemanticsModifier(item: TagsFeedPostItem): Modifier = composed {
    val openPostActionLabel = stringResource(R.string.reader_tags_feed_action_label_open_post)
    val openBlogActionLabel = stringResource(R.string.reader_tags_feed_action_label_open_blog)

    val likeStateDescription = if (item.isPostLiked) stringResource(R.string.mnu_comment_liked) else null
    val likeActionLabel = if (item.isPostLiked) {
        stringResource(R.string.reader_tags_feed_action_label_unlike_post)
    } else {
        stringResource(R.string.reader_tags_feed_action_label_like_post)
    }

    val openMenuActionLabel = stringResource(R.string.reader_tags_feed_action_label_open_menu)

    clearAndSetSemantics {
        contentDescription = "${item.siteName}, ${item.postDateLine}, ${item.postTitle}"
        customActions = listOfNotNull(
            CustomAccessibilityAction(openPostActionLabel) {
                item.onPostCardClick(item)
                true
            },
            CustomAccessibilityAction(openBlogActionLabel) {
                item.onSiteClick(item)
                true
            },
            // not while a like is being sent, as the like button is disabled then
            CustomAccessibilityAction(likeActionLabel) {
                item.onPostLikeClick(item)
                true
            }.takeIf { item.isLikeButtonEnabled },
            CustomAccessibilityAction(openMenuActionLabel) {
                item.onPostMoreMenuClick(item)
                true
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
                ReaderTagsFeedPostListItem(item, lead = true)
            }
            item {
                ReaderTagsFeedPostListItem(
                    item.copy(postId = 456L, isPostLiked = false, postNumberOfCommentsText = "")
                )
            }
        }
    }
}

/** Lets the row run [bleed] past its parent's width on each side */
private fun Modifier.bleedHorizontally(bleed: Dp) = layout { measurable, constraints ->
    val extra = (bleed * 2).roundToPx()
    val width = constraints.maxWidth + extra
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, placeable.height) {
        placeable.place(-extra / 2, 0)
    }
}

