package org.wordpress.android.ui.reader.views.compose.postcard

import android.content.res.Configuration
import android.icu.text.CompactDecimalFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import org.wordpress.android.R
import org.wordpress.android.ui.compose.unit.Margin
import org.wordpress.android.ui.compose.theme.AppThemeM3WithoutBackground
import org.wordpress.android.ui.compose.utils.uiStringText
import org.wordpress.android.ui.reader.discover.ReaderCardUiState.ReaderPostUiState
import org.wordpress.android.ui.reader.discover.ReaderCardUiState.ReaderPostUiState.CompactBlogSectionData
import org.wordpress.android.ui.reader.discover.ReaderPostCardAction.PrimaryAction
import org.wordpress.android.ui.reader.discover.ReaderPostCardActionType
import org.wordpress.android.ui.reader.isOpenInPane
import org.wordpress.android.ui.utils.UiString.UiStringText
import org.wordpress.android.util.image.ImagePlaceholderManager
import org.wordpress.android.util.image.ImageType

private const val MEDIUM_EMPHASIS_ALPHA = 0.6f
private const val HIGH_EMPHASIS_ALPHA = 0.87f
private const val TEXT_MAX_LINES = 3
private val ACTION_TOUCH_TARGET = 40.dp

// Between an action icon and the edge of its touch target
private val ACTION_ICON_INSET = 8.dp

// Stateless, so one instance serves every avatar
private val avatarPlaceholders = ImagePlaceholderManager()

/**
 * The Reader post card shown in the post list. Renders a [ReaderPostUiState] exactly as the
 * `reader_cardview_post_new` layout did.
 */
@Composable
fun ReaderPostCard(
    uiState: ReaderPostUiState,
    onCardClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // tinted while the post is open in the pane beside the feed
    val background = if (uiState.isOpenInPane()) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.surface
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(background)
            .clickable(onClick = onCardClick)
            .padding(
                start = Margin.ExtraMediumLarge.value,
                end = Margin.ExtraMediumLarge.value,
                top = Margin.ExtraLarge.value,
                bottom = Margin.Medium.value,
            ),
    ) {
        BlogSection(uiState.blogSection)
        ReaderPostCardMedia(uiState)
        uiState.title?.let { title ->
            Text(
                text = uiStringText(title),
                modifier = Modifier.padding(top = Margin.Medium.value),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Medium,
                color = readerPostTitleColor(uiState.isSeen),
                maxLines = TEXT_MAX_LINES,
                overflow = TextOverflow.Ellipsis,
            )
        }
        uiState.excerpt?.let { excerpt ->
            Text(
                text = excerpt,
                // Kept out of the card's TalkBack label, as the View-based card did
                modifier = Modifier
                    .padding(top = Margin.Medium.value)
                    .clearAndSetSemantics {},
                style = MaterialTheme.typography.bodyMedium,
                lineHeight = 21.sp,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = TEXT_MAX_LINES,
                overflow = TextOverflow.Ellipsis,
            )
        }
        ActionRow(uiState)
    }
}

/** A post's title color, dimmed once the post has been seen */
@Composable
internal fun readerPostTitleColor(isSeen: Boolean) = if (isSeen) {
    MaterialTheme.colorScheme.onSurface.copy(alpha = MEDIUM_EMPHASIS_ALPHA)
} else {
    MaterialTheme.colorScheme.onSurface
}

@Composable
private fun BlogSection(blogSection: CompactBlogSectionData) {
    val onClicked = blogSection.onClicked
    val clickModifier = if (onClicked != null) {
        Modifier.clickable { onClicked(blogSection.postId, blogSection.blogId) }
    } else {
        Modifier
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(clickModifier),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BlogSectionAvatars(blogSection)
        Text(
            text = uiStringText(blogSection.blogName),
            modifier = Modifier.weight(1f, fill = false),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = HIGH_EMPHASIS_ALPHA),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        DotSeparator()
        SecondaryText(blogSection.dateLine)
    }
}

/**
 * The author avatar (P2 only) sits first and the blog avatar overlaps it, offset by 18dp.
 */
@Composable
private fun BlogSectionAvatars(blogSection: CompactBlogSectionData) {
    val authorAvatarUrl = blogSection.authorAvatarUrl.takeIf { blogSection.isAuthorAvatarVisible }
    val blogAvatarUrl = blogSection.avatarOrBlavatarUrl
    if (authorAvatarUrl == null && blogAvatarUrl == null) return

    Box(modifier = Modifier.padding(end = Margin.Medium.value)) {
        authorAvatarUrl?.let { CircleAvatar(it, ImageType.BLAVATAR_CIRCULAR) }
        blogAvatarUrl?.let {
            CircleAvatar(
                url = it,
                imageType = blogSection.blavatarType,
                modifier = Modifier.padding(start = if (authorAvatarUrl != null) 18.dp else 0.dp),
            )
        }
    }
}

@Composable
internal fun CircleAvatar(url: String, imageType: ImageType, modifier: Modifier = Modifier, size: Dp = 26.dp) {
    Box(
        modifier = modifier
            .size(size)
            .background(MaterialTheme.colorScheme.surface, CircleShape)
            .padding(1.dp),
    ) {
        AsyncImage(
            model = ImageRequest.Builder(LocalContext.current)
                .data(url)
                .apply {
                    avatarPlaceholders.getPlaceholderResource(imageType)?.let { placeholder(it) }
                    avatarPlaceholders.getErrorResource(imageType)?.let { error(it) }
                }
                .build(),
            contentDescription = null,
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .border(0.5.dp, colorResource(R.color.reader_blog_section_avatar_internal_border), CircleShape),
        )
    }
}

@Composable
private fun DotSeparator() {
    SecondaryText(
        text = stringResource(R.string.reader_dot_separator),
        modifier = Modifier.clearAndSetSemantics {},
    )
}

@Composable
private fun SecondaryText(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = MEDIUM_EMPHASIS_ALPHA),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun ActionRow(uiState: ReaderPostUiState) {
    val locale = LocalConfiguration.current.locales[0]
    val countFormat = remember(locale) {
        // 1.2K rather than 1,234, as iOS shows counts on its post cards
        CompactDecimalFormat.getInstance(locale, CompactDecimalFormat.CompactStyle.SHORT)
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // As on iOS: icons without captions, save first, and the comment and like counts beside their icons.
        // Shifted so the first icon, not its touch target, lines up with the text above
        Row(
            modifier = Modifier
                .weight(1f)
                .offset(x = -ACTION_ICON_INSET),
            horizontalArrangement = Arrangement.spacedBy(Margin.Medium.value),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ActionButton(
                uiState = uiState,
                action = uiState.bookmarkAction,
                iconRes = R.drawable.ic_bookmark_outline_new_24dp,
                selectedIconRes = R.drawable.ic_bookmark_fill_new_24dp,
            )
            ActionButton(uiState = uiState, action = uiState.reblogAction, iconRes = R.drawable.ic_reblog_new_24dp)
            ActionButton(
                uiState = uiState,
                action = uiState.commentsAction,
                iconRes = R.drawable.ic_comment_outline_new_24dp,
                countText = countText(uiState.commentsAction, countFormat),
            )
            ActionButton(
                uiState = uiState,
                action = uiState.likeAction,
                iconRes = R.drawable.ic_like_outline_new_24dp,
                selectedIconRes = R.drawable.ic_like_fill_new_24dp,
                countText = countText(uiState.likeAction, countFormat),
            )
        }
        if (uiState.moreMenuVisibility) {
            MoreMenu(uiState)
        }
    }
}

/** The count beside an action's icon: zero only while the action can be used, as on iOS. */
internal fun countText(action: PrimaryAction, countFormat: CompactDecimalFormat): String? =
    action.count.takeIf { action.isEnabled || it > 0 }?.let { countFormat.format(it) }

@Composable
private fun ActionButton(
    uiState: ReaderPostUiState,
    action: PrimaryAction,
    iconRes: Int,
    selectedIconRes: Int = iconRes,
    countText: String? = null,
) {
    // a count still shows when its action can't be used, such as likes for someone signed out
    if (!action.isEnabled && countText == null) return
    val color = if (action.isSelected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = MEDIUM_EMPHASIS_ALPHA)
    }
    val description = action.contentDescription?.let { uiStringText(it) }
    Row(
        modifier = Modifier
            .heightIn(min = ACTION_TOUCH_TARGET)
            .widthIn(min = ACTION_TOUCH_TARGET)
            .clickable(enabled = action.isEnabled) {
                action.onClicked?.invoke(uiState.postId, uiState.blogId, action.type)
            }
            .semantics {
                description?.let { contentDescription = it }
                // TalkBack announces "selected" for a liked or saved post, as it did for the View-based card
                selected = action.isSelected
            }
            .padding(horizontal = ACTION_ICON_INSET),
        horizontalArrangement = Arrangement.spacedBy(Margin.ExtraSmall.value, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(if (action.isSelected) selectedIconRes else iconRes),
            contentDescription = null,
            tint = color,
        )
        countText?.let {
            Text(text = it, style = MaterialTheme.typography.bodySmall, color = color, maxLines = 1)
        }
    }
}

/**
 * The adapter re-binds the card with [ReaderPostUiState.moreMenuItems] filled in when the button is tapped, and
 * without them when the menu is dismissed, so the menu is open exactly when the items are present.
 */
@Composable
private fun MoreMenu(uiState: ReaderPostUiState) {
    Box {
        // A plain 24dp icon rather than an IconButton, whose 48dp layout size would make the row taller and
        // inset the icon from the card's edge; Compose still extends its touch target to the 48dp minimum
        Icon(
            painter = painterResource(R.drawable.ic_more_ellipsis_horizontal_squares),
            contentDescription = stringResource(R.string.show_more_desc),
            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = MEDIUM_EMPHASIS_ALPHA),
            modifier = Modifier
                .size(24.dp)
                .clickable(
                    interactionSource = null,
                    indication = ripple(bounded = false),
                    role = Role.Button,
                    onClick = { uiState.onMoreButtonClicked(uiState) },
                ),
        )
        val items = uiState.moreMenuItems
        DropdownMenu(
            expanded = items != null,
            onDismissRequest = { uiState.onMoreDismissed(uiState) },
        ) {
            if (items?.isEmpty() == true) {
                // the items are still loading, such as while the post is fetched
                CircularProgressIndicator(modifier = Modifier.padding(16.dp).size(24.dp))
            } else {
                // the item's handler re-binds the card without the menu items, which closes the menu
                ReaderPostMoreMenuItems(
                    items = items.orEmpty(),
                    onClick = { it.onClicked(uiState.postId, uiState.blogId, it.type) },
                )
            }
        }
    }
}

@Preview(name = "Light")
@Preview(name = "Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ReaderPostCardPreview() {
    AppThemeM3WithoutBackground {
        ReaderPostCard(uiState = previewUiState(), onCardClick = {})
    }
}

@Suppress("MagicNumber")
private fun previewUiState(): ReaderPostUiState {
    fun action(type: ReaderPostCardActionType, isSelected: Boolean = false) =
        PrimaryAction(isEnabled = true, isSelected = isSelected, type = type)
    return ReaderPostUiState(
        source = "preview",
        postId = 1L,
        blogId = 2L,
        feedId = 3L,
        isFollowed = true,
        blogSection = CompactBlogSectionData(
            postId = 1L,
            blogId = 2L,
            dateLine = "2h",
            blogName = UiStringText("A Very Good Blog"),
            avatarOrBlavatarUrl = null,
            authorAvatarUrl = null,
            isAuthorAvatarVisible = false,
            blavatarType = ImageType.BLAVATAR_CIRCULAR,
            onClicked = { _, _ -> },
        ),
        title = UiStringText("This is the title of this post, which runs long enough to wrap"),
        excerpt = "This is the post excerpt. Lorem ipsum dolor sit amet, consectetur adipiscing elit.",
        featuredImageUrl = null,
        thumbnailStripSection = null,
        featuredImageVisibility = false,
        moreMenuVisibility = true,
        bookmarkAction = action(ReaderPostCardActionType.BOOKMARK),
        likeAction = action(ReaderPostCardActionType.LIKE, isSelected = true).copy(count = 15),
        reblogAction = action(ReaderPostCardActionType.REBLOG),
        commentsAction = action(ReaderPostCardActionType.COMMENTS).copy(count = 4),
        onItemClicked = { _, _ -> },
        onItemRendered = {},
        onMoreButtonClicked = {},
        onMoreDismissed = {},
    )
}
