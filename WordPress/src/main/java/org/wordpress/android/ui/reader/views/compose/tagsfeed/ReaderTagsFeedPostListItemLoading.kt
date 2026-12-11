package org.wordpress.android.ui.reader.views.compose.tagsfeed

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import org.wordpress.android.ui.reader.views.compose.ReaderTileCorner

/** A blank tile, while a tag's posts load; the [lead] one at the row's start is wider, as the loaded one is */
@Composable
fun ReaderTagsFeedPostListItemLoading(lead: Boolean = false) {
    Box(
        modifier = Modifier
            .width(ReaderTagsFeedComposeUtils.itemWidth(lead))
            .height(ReaderTagsFeedComposeUtils.PostItemHeight)
            .clip(RoundedCornerShape(ReaderTileCorner))
            .background(ReaderTagsFeedComposeUtils.PlaceholderColor),
    )
}
