package org.wordpress.android.ui.reader.views.compose.postcard

import androidx.annotation.AttrRes
import androidx.annotation.DrawableRes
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
import org.wordpress.android.ui.utils.UiString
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
    when (item) {
        is SecondaryAction -> MoreMenuRow(item.label, item.labelColor, item.iconRes, item.iconColor) { onClick(item) }
        is SubmenuAction -> MoreMenuRow(item.label, item.color, item.iconRes, item.color, hasSubmenu = true) {
            onSubmenuClick(item)
        }
        is ReaderPostCardAction.SpacerNoAction -> {
            HorizontalDivider(modifier = Modifier.padding(vertical = Margin.Small.value))
        }
        is PrimaryAction -> Unit // never part of the more menu
    }
}

@Composable
private fun MoreMenuRow(
    label: UiString,
    @AttrRes labelColor: Int,
    @DrawableRes iconRes: Int,
    @AttrRes iconColor: Int,
    hasSubmenu: Boolean = false,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val iconTint = Color(context.getColorFromAttribute(iconColor))
    DropdownMenuItem(
        text = { Text(text = uiStringText(label), color = Color(context.getColorFromAttribute(labelColor))) },
        leadingIcon = { Icon(painter = painterResource(iconRes), contentDescription = null, tint = iconTint) },
        trailingIcon = if (hasSubmenu) {
            { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = iconTint) }
        } else {
            null
        },
        onClick = onClick,
    )
}
