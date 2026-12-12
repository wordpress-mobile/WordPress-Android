package org.wordpress.android.ui.reader.views.compose

import android.icu.text.CompactDecimalFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import org.wordpress.android.R
import org.wordpress.android.ui.reader.discover.ReaderPostCardAction.PrimaryAction
import org.wordpress.android.ui.reader.discover.ReaderPostCardActionType
import org.wordpress.android.ui.reader.views.compose.postcard.countText

/**
 * A tile's menu button, a vertical "⋮" so it isn't mistaken for the "…" of the truncated text beside it. It's laid
 * out at the icon's 20dp so the footer stays short: Compose's hit testing still gives it a 48dp touch target, less
 * any part of that over another clickable, such as the site name.
 */
@Composable
internal fun ReaderTileMoreButton(
    contentDescription: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Icon(
        imageVector = Icons.Rounded.MoreVert,
        contentDescription = contentDescription,
        tint = tint,
        modifier = modifier
            .padding(start = 4.dp)
            .size(20.dp)
            .clickable(
                interactionSource = null,
                indication = ripple(bounded = false),
                role = Role.Button,
                onClick = onClick,
            ),
    )
}

/**
 * A tile's TalkBack actions, the same in every feed: its menu's save and like, named as the menu names them, then
 * the menu itself
 */
@Composable
internal fun readerTileAccessibilityActions(
    postId: Long,
    blogId: Long,
    actions: List<PrimaryAction>,
    onMoreClick: () -> Unit,
): List<CustomAccessibilityAction> {
    val moreLabel = stringResource(R.string.show_more_desc)
    return actions.map { action ->
        CustomAccessibilityAction(readerTileActionLabel(action)) {
            action.onClicked?.invoke(postId, blogId, action.type)
            true
        }
    } + CustomAccessibilityAction(moreLabel) {
        onMoreClick()
        true
    }
}

/**
 * A tile menu's save and like, with the like count, which the gallery's and the Tags feed's tiles show before
 * the post's Share
 */
@Composable
internal fun ReaderTileMenuActions(
    postId: Long,
    blogId: Long,
    actions: List<PrimaryAction>,
    onActionClick: () -> Unit,
) {
    val locale = LocalConfiguration.current.locales[0]
    val countFormat = remember(locale) {
        CompactDecimalFormat.getInstance(locale, CompactDecimalFormat.CompactStyle.SHORT)
    }
    actions.forEach { action ->
        val tint = if (action.isSelected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }
        DropdownMenuItem(
            text = { Text(readerTileActionLabel(action)) },
            leadingIcon = {
                Icon(painterResource(actionIcon(action)), contentDescription = null, tint = tint)
            },
            trailingIcon = countText(action, countFormat)?.takeIf { action.count > 0 }?.let { count ->
                { Text(count, style = MaterialTheme.typography.labelMedium) }
            },
            onClick = {
                onActionClick()
                action.onClicked?.invoke(postId, blogId, action.type)
            },
        )
    }
}

@Composable
internal fun readerTileActionLabel(action: PrimaryAction): String = stringResource(
    when (action.type) {
        ReaderPostCardActionType.BOOKMARK -> {
            if (action.isSelected) R.string.reader_secondary_bookmarked else R.string.save
        }
        else -> if (action.isSelected) R.string.mnu_comment_liked else R.string.like
    }
)

private fun actionIcon(action: PrimaryAction): Int = when (action.type) {
    ReaderPostCardActionType.BOOKMARK -> if (action.isSelected) {
        R.drawable.ic_bookmark_fill_new_24dp
    } else {
        R.drawable.ic_bookmark_outline_new_24dp
    }
    else -> if (action.isSelected) {
        R.drawable.ic_like_fill_new_24dp
    } else {
        R.drawable.ic_like_outline_new_24dp
    }
}
