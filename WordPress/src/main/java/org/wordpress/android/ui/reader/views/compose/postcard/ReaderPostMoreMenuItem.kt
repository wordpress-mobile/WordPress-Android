package org.wordpress.android.ui.reader.views.compose.postcard

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import org.wordpress.android.R
import org.wordpress.android.ui.compose.unit.Margin
import org.wordpress.android.ui.compose.utils.uiStringText
import org.wordpress.android.ui.reader.discover.ReaderPostCardAction
import org.wordpress.android.ui.reader.discover.ReaderPostCardAction.PrimaryAction
import org.wordpress.android.ui.reader.discover.ReaderPostCardAction.SecondaryAction
import org.wordpress.android.ui.reader.discover.ReaderPostCardAction.SubmenuAction
import org.wordpress.android.util.extensions.getColorFromAttribute

/**
 * A post's more menu items, with an open submenu's items shown in place of the others. [trailingItems] follow the
 * post's items, and are hidden with them while a submenu is open
 */
@Composable
internal fun ReaderPostMoreMenuItems(
    items: List<ReaderPostCardAction>,
    onClick: (SecondaryAction) -> Unit,
    trailingItems: @Composable () -> Unit = {},
) {
    // the menu's content leaves the composition when it closes, so it always reopens at the top level
    var openSubmenu by remember { mutableStateOf<SubmenuAction?>(null) }
    val submenu = openSubmenu
    if (submenu == null) {
        items.forEach { item -> ReaderPostMoreMenuItem(item, onSubmenuClick = { openSubmenu = it }, onClick = onClick) }
        trailingItems()
    } else {
        DropdownMenuItem(
            text = { Text(uiStringText(submenu.label)) },
            leadingIcon = {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.back))
            },
            onClick = { openSubmenu = null },
        )
        HorizontalDivider(modifier = Modifier.padding(vertical = Margin.Small.value))
        submenu.items.forEach { item -> ReaderPostMoreMenuItem(item, onClick = onClick) }
    }
}

/**
 * One entry in a post's more menu
 */
@Composable
internal fun ReaderPostMoreMenuItem(
    item: ReaderPostCardAction,
    onSubmenuClick: (SubmenuAction) -> Unit = {},
    onClick: (SecondaryAction) -> Unit,
) {
    val context = LocalContext.current
    when (item) {
        is SecondaryAction -> {
            DropdownMenuItem(
                text = {
                    Text(text = uiStringText(item.label), color = Color(context.getColorFromAttribute(item.labelColor)))
                },
                leadingIcon = {
                    Icon(
                        painter = painterResource(item.iconRes),
                        contentDescription = null,
                        tint = Color(context.getColorFromAttribute(item.iconColor)),
                    )
                },
                onClick = { onClick(item) },
            )
        }
        is SubmenuAction -> {
            val iconTint = Color(context.getColorFromAttribute(item.iconColor))
            DropdownMenuItem(
                text = {
                    Text(text = uiStringText(item.label), color = Color(context.getColorFromAttribute(item.labelColor)))
                },
                leadingIcon = {
                    Icon(painter = painterResource(item.iconRes), contentDescription = null, tint = iconTint)
                },
                trailingIcon = {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = iconTint)
                },
                onClick = { onSubmenuClick(item) },
            )
        }
        is ReaderPostCardAction.SpacerNoAction -> {
            HorizontalDivider(modifier = Modifier.padding(vertical = Margin.Small.value))
        }
        is PrimaryAction -> Unit // never part of the more menu
    }
}
