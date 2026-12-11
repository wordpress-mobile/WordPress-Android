package org.wordpress.android.ui.reader.views.compose.tagsfeed

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import org.wordpress.android.ui.compose.theme.AppColor
import org.wordpress.android.ui.reader.views.compose.ReaderTileCorner

/** A blank tile, while a tag's posts load; the [lead] one at the row's start is wider, as the loaded one is */
@Composable
fun ReaderTagsFeedPostListItemLoading(lead: Boolean = false) {
    val color = if (isSystemInDarkTheme()) {
        AppColor.White.copy(alpha = 0.12F)
    } else {
        AppColor.Black.copy(alpha = 0.08F)
    }
    Box(
        modifier = Modifier
            .width(if (lead) ReaderTagsFeedComposeUtils.LeadItemWidth else ReaderTagsFeedComposeUtils.PostItemWidth)
            .height(ReaderTagsFeedComposeUtils.PostItemHeight)
            .clip(RoundedCornerShape(ReaderTileCorner))
            .background(color),
    )
}
