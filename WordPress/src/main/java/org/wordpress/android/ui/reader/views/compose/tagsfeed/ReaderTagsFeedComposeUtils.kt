package org.wordpress.android.ui.reader.views.compose.tagsfeed

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp

object ReaderTagsFeedComposeUtils {
    const val LOADING_POSTS_COUNT = 5

    // in SP, so the tile grows with the text over its image
    private val POST_ITEM_HEIGHT = 300.sp
    private val POST_ITEM_MAX_WIDTH = 300.dp
    private const val POST_ITEM_WIDTH_PERCENTAGE = 0.7f
    private val LEAD_ITEM_MAX_WIDTH = 420.dp
    private const val LEAD_ITEM_WIDTH_PERCENTAGE = 0.86f

    val PostItemHeight: Dp
        @Composable
        get() = with(LocalDensity.current) { POST_ITEM_HEIGHT.toDp() }

    val PostItemWidth: Dp
        @Composable
        get() = min(windowWidth * POST_ITEM_WIDTH_PERCENTAGE, POST_ITEM_MAX_WIDTH)

    /** The width of a row's first tile, which is wider so the row leads with it */
    val LeadItemWidth: Dp
        @Composable
        get() = min(windowWidth * LEAD_ITEM_WIDTH_PERCENTAGE, LEAD_ITEM_MAX_WIDTH)

    private val windowWidth: Dp
        @Composable
        get() = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
}
