package org.wordpress.android.ui.reader.views.compose

import android.icu.text.CompactDecimalFormat
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import org.wordpress.android.R
import org.wordpress.android.ui.reader.discover.ReaderPostCardAction.PrimaryAction
import org.wordpress.android.ui.reader.discover.ReaderPostCardActionType
import org.wordpress.android.ui.reader.views.compose.postcard.countText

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
