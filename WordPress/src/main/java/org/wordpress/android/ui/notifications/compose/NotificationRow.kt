package org.wordpress.android.ui.notifications.compose

import androidx.annotation.StringRes
import androidx.core.text.BidiFormatter
import androidx.compose.foundation.background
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.wordpress.android.R
import org.wordpress.android.models.Note
import org.wordpress.android.ui.notifications.NoteRowAction
import org.wordpress.android.ui.notifications.NoteRowUiModel
import org.wordpress.android.util.GravatarUtils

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

/** One avatar, or two or three overlapping ones, in a 48x44dp box so the text lines up after it either way */
@Composable
private fun NotificationAvatars(urls: List<String>) {
    Box(modifier = Modifier.size(width = AVATAR_BOX_WIDTH, height = AVATAR_BOX_HEIGHT)) {
        when (urls.size) {
            0, 1 -> RowAvatar(urls.firstOrNull().orEmpty(), SINGLE_AVATAR_SIZE, Modifier.padding(start = 3.dp))
            2 -> {
                RowAvatar(urls[0], DOUBLE_AVATAR_SIZE, Modifier.align(Alignment.CenterStart), hasBorder = true)
                RowAvatar(urls[1], DOUBLE_AVATAR_SIZE, Modifier.align(Alignment.CenterEnd), hasBorder = true)
            }
            else -> {
                RowAvatar(urls[0], TRIPLE_AVATAR_SIZE, Modifier.align(Alignment.BottomStart), hasBorder = true)
                RowAvatar(urls[1], TRIPLE_AVATAR_SIZE, Modifier.align(Alignment.TopCenter), hasBorder = true)
                RowAvatar(urls[2], TRIPLE_AVATAR_SIZE, Modifier.align(Alignment.BottomEnd), hasBorder = true)
            }
        }
    }
}

@Composable
private fun NotificationText(row: NoteRowUiModel, modifier: Modifier = Modifier) {
    var subjectLineCount by remember(row.noteId) { mutableIntStateOf(1) }
    val isUiRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // the glyph and the indent go on the side the subject starts, which follows its text rather than the UI
    val subjectDirection = remember(row.subject) {
        if (BidiFormatter.getInstance().isRtl(row.subject)) LayoutDirection.Rtl else LayoutDirection.Ltr
    }
    Column(modifier = modifier) {
        CompositionLocalProvider(LocalLayoutDirection provides subjectDirection) {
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
                    NoticonGlyph(row.noticon, modifier = Modifier.padding(top = 2.dp), isMirrored = isUiRtl)
                }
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

@Composable
private fun NotificationAction(action: NoteRowAction, onClick: () -> Unit) {
    val isLiked = when (action) {
        is NoteRowAction.LikeComment -> action.liked
        is NoteRowAction.LikePost -> action.liked
        is NoteRowAction.Share -> false
    }
    val (iconRes, descriptionRes) = when {
        action is NoteRowAction.Share -> R.drawable.block_share to R.string.share_action
        isLiked -> R.drawable.star_filled to R.string.mnu_comment_liked
        else -> R.drawable.star_empty to R.string.reader_label_like
    }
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

@Composable
private fun RowAvatar(url: String, size: Dp, modifier: Modifier, hasBorder: Boolean = false) = NoteAvatar(
    url = url,
    size = size,
    rewriteUrl = { avatarUrl, sizePx -> GravatarUtils.fixGravatarUrl(avatarUrl, sizePx) },
    modifier = modifier,
    hasBorder = hasBorder
)

private val NOTICON_INDENT = 22.sp

private val AVATAR_START = 17.dp
private val AVATAR_BOX_WIDTH = 48.dp
private val AVATAR_BOX_HEIGHT = 44.dp
private val SINGLE_AVATAR_SIZE = 40.dp
private val DOUBLE_AVATAR_SIZE = 32.dp
private val TRIPLE_AVATAR_SIZE = 28.dp
private val UNREAD_DOT_SIZE = 8.dp
private val TEXT_GAP = 5.dp
