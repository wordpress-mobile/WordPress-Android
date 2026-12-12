package org.wordpress.android.ui.reader.views.compose.tagsfeed

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import org.wordpress.android.ui.compose.theme.AppColor

object ReaderTagsFeedComposeUtils {
    const val LOADING_POSTS_COUNT = 5

    // in SP, so the tile grows with the text over its image
    private val POST_ITEM_HEIGHT = 300.sp
    private val POST_ITEM_MAX_WIDTH = 300.dp
    private const val POST_ITEM_WIDTH_PERCENTAGE = 0.7f
    private val LEAD_ITEM_MAX_WIDTH = 420.dp
    private const val LEAD_ITEM_WIDTH_PERCENTAGE = 0.86f
    // of the window's height, so a tile and its buttons fit on screen at large font sizes and in landscape
    private const val POST_ITEM_MAX_HEIGHT_PERCENTAGE = 0.8f

    /** The tags feed's loading placeholders and error icon background */
    val PlaceholderColor: Color
        @Composable
        get() = if (isSystemInDarkTheme()) AppColor.White.copy(alpha = 0.12F) else AppColor.Black.copy(alpha = 0.08F)

    /** The width of a row's tiles: the [lead] one, the row's first, is wider so the row leads with it */
    @Composable
    fun itemWidth(lead: Boolean): Dp = if (lead) LeadItemWidth else PostItemWidth

    val PostItemHeight: Dp
        @Composable
        get() = with(LocalDensity.current) {
            val maxHeight = LocalWindowInfo.current.containerSize.height.toDp() * POST_ITEM_MAX_HEIGHT_PERCENTAGE
            min(POST_ITEM_HEIGHT.toDp(), maxHeight)
        }

    private val PostItemWidth: Dp
        @Composable
        get() = min(windowWidth * POST_ITEM_WIDTH_PERCENTAGE, POST_ITEM_MAX_WIDTH)

    private val LeadItemWidth: Dp
        @Composable
        get() = min(windowWidth * LEAD_ITEM_WIDTH_PERCENTAGE, LEAD_ITEM_MAX_WIDTH)

    private val windowWidth: Dp
        @Composable
        get() = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
}
