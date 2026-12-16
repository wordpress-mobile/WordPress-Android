package org.wordpress.android.ui.notifications.compose

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import org.wordpress.android.R
import org.wordpress.android.models.Note
import org.wordpress.android.ui.notifications.NoteRowAction
import org.wordpress.android.ui.notifications.NoteRowUiModel
import org.wordpress.android.util.GravatarUtils
import org.wordpress.android.widgets.TypefaceCache
import kotlin.math.roundToInt

/** A time-group header ("Today", "Yesterday"...), drawn above the first note of each group */
@Composable
fun NotificationGroupHeader(timeGroup: Note.NoteTimeGroup, isFirst: Boolean) {
    Text(
        text = stringResource(timeGroup.labelResId()),
        style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium),
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 18.dp, end = 18.dp, top = if (isFirst) 16.dp else 4.dp, bottom = 4.dp)
    )
}

@StringRes
private fun Note.NoteTimeGroup.labelResId() = when (this) {
    Note.NoteTimeGroup.GROUP_TODAY -> R.string.stats_timeframe_today
    Note.NoteTimeGroup.GROUP_YESTERDAY -> R.string.stats_timeframe_yesterday
    Note.NoteTimeGroup.GROUP_OLDER_TWO_DAYS -> R.string.older_two_days
    Note.NoteTimeGroup.GROUP_OLDER_WEEK -> R.string.older_last_week
    Note.NoteTimeGroup.GROUP_OLDER_MONTH -> R.string.older_month
}

@Composable
fun NotificationRow(
    row: NoteRowUiModel,
    onClick: () -> Unit,
    onActionClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp)
    ) {
        Box(modifier = Modifier.width(AVATAR_START)) {
            if (row.isUnread) {
                val unreadDescription = stringResource(R.string.notifications_unread_content_description)
                Box(
                    modifier = Modifier
                        .semantics { contentDescription = unreadDescription }
                        .padding(start = 4.dp, top = (SINGLE_AVATAR_SIZE - UNREAD_DOT_SIZE) / 2)
                        .size(UNREAD_DOT_SIZE)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
        }
        NotificationAvatars(row.avatarUrls)
        Spacer(modifier = Modifier.width(TEXT_GAP))
        NotificationText(row, modifier = Modifier.weight(1f))
        if (row.action != null) {
            NotificationAction(row.action, onActionClick)
        } else {
            Spacer(modifier = Modifier.width(16.dp))
        }
    }
}

/**
 * One avatar, or two or three overlapping ones in the same 48x44dp box. Text lines up after the box either way,
 * as it did when the single avatar was laid out (invisibly) under the multiple ones.
 */
@Composable
private fun NotificationAvatars(urls: List<String>) {
    Box(modifier = Modifier.size(width = AVATAR_BOX_WIDTH, height = AVATAR_BOX_HEIGHT)) {
        when (urls.size) {
            0, 1 -> Avatar(
                url = urls.firstOrNull().orEmpty(),
                size = SINGLE_AVATAR_SIZE,
                hasBorder = false,
                modifier = Modifier.padding(start = SINGLE_AVATAR_OFFSET)
            )
            2 -> {
                Avatar(urls[0], DOUBLE_AVATAR_SIZE, hasBorder = true, Modifier.align(Alignment.CenterStart))
                Avatar(urls[1], DOUBLE_AVATAR_SIZE, hasBorder = true, Modifier.align(Alignment.CenterEnd))
            }
            else -> {
                Avatar(urls[0], TRIPLE_AVATAR_SIZE, hasBorder = true, Modifier.align(Alignment.BottomStart))
                Avatar(urls[1], TRIPLE_AVATAR_SIZE, hasBorder = true, Modifier.align(Alignment.TopCenter))
                Avatar(urls[2], TRIPLE_AVATAR_SIZE, hasBorder = true, Modifier.align(Alignment.BottomEnd))
            }
        }
    }
}

@Composable
private fun Avatar(url: String, size: Dp, hasBorder: Boolean, modifier: Modifier = Modifier) {
    val sizePx = with(LocalDensity.current) { size.toPx() }.roundToInt()
    val placeholder = ColorPainter(colorResource(R.color.placeholder))
    val borderModifier = if (hasBorder) {
        Modifier
            .background(MaterialTheme.colorScheme.surface, CircleShape)
            .padding(1.dp)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
    } else {
        Modifier
    }
    AsyncImage(
        model = remember(url, sizePx) { GravatarUtils.fixGravatarUrl(url, sizePx) },
        contentDescription = null,
        contentScale = ContentScale.Crop,
        placeholder = placeholder,
        error = placeholder,
        fallback = placeholder,
        modifier = modifier
            .size(size)
            .then(borderModifier)
            .clip(CircleShape)
    )
}

@Composable
private fun NotificationText(row: NoteRowUiModel, modifier: Modifier = Modifier) {
    var subjectLineCount by remember(row.noteId) { mutableIntStateOf(1) }
    Column(modifier = modifier) {
        Box {
            val subject = buildAnnotatedString {
                if (row.noticon != null) {
                    withStyle(ParagraphStyle(textIndent = TextIndent(firstLine = NOTICON_INDENT))) {
                        append(row.subject)
                    }
                } else {
                    append(row.subject)
                }
            }
            Text(
                text = subject,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { subjectLineCount = it.lineCount },
                modifier = Modifier.fillMaxWidth()
            )
            if (row.noticon != null) {
                NoticonText(row.noticon)
            }
        }
        if (row.snippet != null) {
            Text(
                text = row.snippet,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                // two lines of text in all, so a subject that wraps leaves one for the snippet
                maxLines = if (subjectLineCount >= 2) 1 else 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clearAndSetSemantics { }
            )
        }
    }
}

/** The note-type glyph from the Noticons font, drawn into the subject's indented first line */
@Composable
private fun NoticonText(noticon: String) {
    val context = LocalContext.current
    val fontFamily = remember {
        FontFamily(TypefaceCache.getTypefaceForTypefaceName(context, NOTICON_FONT_NAME))
    }
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Text(
        text = noticon,
        fontFamily = fontFamily,
        fontSize = 18.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .padding(top = 2.dp)
            .clearAndSetSemantics { }
            // the glyphs point right, so they're mirrored for right-to-left text
            .graphicsLayer { scaleX = if (isRtl) -1f else 1f }
    )
}

@Composable
private fun NotificationAction(action: NoteRowAction, onClick: () -> Unit) {
    val (iconRes, descriptionRes) = when (action) {
        is NoteRowAction.LikeComment -> likeIcon(action.liked)
        is NoteRowAction.LikePost -> likeIcon(action.liked)
        is NoteRowAction.Share -> R.drawable.block_share to R.string.share_action
    }
    val isLiked = (action as? NoteRowAction.LikeComment)?.liked == true ||
            (action as? NoteRowAction.LikePost)?.liked == true
    IconButton(onClick = onClick) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = stringResource(descriptionRes),
            tint = if (isLiked) {
                colorResource(R.color.inline_action_filled)
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
        )
    }
}

private fun likeIcon(liked: Boolean) = if (liked) {
    R.drawable.star_filled to R.string.mnu_comment_liked
} else {
    R.drawable.star_empty to R.string.reader_label_like
}

private const val NOTICON_FONT_NAME = "Noticons.ttf"
private val NOTICON_INDENT = 22.sp

private val AVATAR_START = 17.dp
private val AVATAR_BOX_WIDTH = 48.dp
private val AVATAR_BOX_HEIGHT = 44.dp
private val SINGLE_AVATAR_SIZE = 40.dp
private val SINGLE_AVATAR_OFFSET = 3.dp
private val DOUBLE_AVATAR_SIZE = 32.dp
private val TRIPLE_AVATAR_SIZE = 28.dp
private val UNREAD_DOT_SIZE = 8.dp
private val TEXT_GAP = 5.dp
