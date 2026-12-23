package org.wordpress.android.ui.reader.views.compose

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt

/**
 * A Reader feed whose list drives the top bar, which lifts while the list is scrolled and only hides if it can scroll
 */
interface ReaderScrollingFeed {
    /** The list the feed is showing, if any; reads of it are observable */
    val feedListState: ScrollableState?
}

/** Key of a Reader feed's empty state item, which fills the viewport and so is never cut off by the top bar */
const val READER_EMPTY_STATE_KEY = "empty"

/** Whether the list's last item ends in the bottom [hiddenHeight] px of its viewport, below the screen */
internal fun ScrollableState.endsBelow(hiddenHeight: Float): Boolean {
    val (itemsEnd, viewportEnd) = when (this) {
        is LazyListState -> layoutInfo.run {
            visibleItemsInfo.filterNot { it.key == READER_EMPTY_STATE_KEY }
                .maxOfOrNull { it.offset + it.size } to viewportEndOffset
        }
        is LazyStaggeredGridState -> layoutInfo.run {
            visibleItemsInfo.filterNot { it.key == READER_EMPTY_STATE_KEY }
                .maxOfOrNull { it.offset.y + it.size.height } to viewportEndOffset
        }
        else -> return false
    }
    return itemsEnd != null && itemsEnd > viewportEnd - hiddenHeight
}

/**
 * Hides the Reader's top bar as the content scrolls down and shows it again as soon as it scrolls up, as
 * AppBarLayout's `scroll|enterAlways` did. [canScroll] keeps the bar in place when the content can't scroll; it's
 * passed the height the shown bar pushes below the screen, as content reaching into that strip can be scrolled to.
 */
class ReaderTopBarScrollConnection(
    private val canScroll: (hiddenHeight: Float) -> Boolean
) : NestedScrollConnection {
    /** How far the top bar is pushed up, from 0 (shown) to -its height (hidden) */
    var offset by mutableFloatStateOf(0f)
        private set

    internal var topBarHeight = 0f

    /** The offset [ReaderShellLayout] last placed the content at */
    private var placedOffset = 0

    /**
     * Moves the content at once by its distance from where it was last placed, as a drag moves the bar, so a scrolling
     * View in it sees the move during the nested scroll rather than counting it as part of the next drag; the next
     * layout clears it. Only drags: a fling's scrolls arrive while the content is drawn, after the bar is placed.
     */
    var translateContent: ((Float) -> Unit)? = null

    /** Where the content goes, rounded to pixels, and not above the top while the bar isn't composed */
    internal fun placementOffset() = offset.roundToInt().coerceAtLeast(-topBarHeight.roundToInt())

    internal fun onContentPlaced(offset: Int) {
        placedOffset = offset
        moveContent()
    }

    private fun moveContent() {
        translateContent?.invoke((placementOffset() - placedOffset).toFloat())
    }

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (offset == 0f && !canScroll(topBarHeight)) return Offset.Zero
        val newOffset = (offset + available.y).coerceIn(-topBarHeight, 0f)
        val consumed = newOffset - offset
        offset = newOffset
        if (source == NestedScrollSource.UserInput) moveContent()
        return Offset(0f, consumed)
    }

    fun reset() {
        offset = 0f
    }

    fun hide() {
        offset = -topBarHeight
    }

    /** How far the top bar is hidden, from 0 (shown) to 1 (hidden) */
    val hiddenFraction: Float
        get() = if (topBarHeight > 0f) -offset / topBarHeight else 0f
}

/**
 * Places [topBar] above [content], offset by [scrollConnection]. Like AppBarLayout's scrolling view behavior, the
 * content is as tall as this layout and moves with the top bar, rather than being resized as the bar hides.
 */
@Composable
fun ReaderShellLayout(
    scrollConnection: ReaderTopBarScrollConnection,
    topBar: @Composable () -> Unit,
    content: @Composable () -> Unit,
    modifier: Modifier = Modifier
) {
    Layout(
        contents = listOf(topBar, content),
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .nestedScroll(scrollConnection)
    ) { (topBarMeasurables, contentMeasurables), constraints ->
        val looseConstraints = constraints.copy(minHeight = 0)
        val topBarPlaceables = topBarMeasurables.map { it.measure(looseConstraints) }
        val topBarHeight = topBarPlaceables.maxOfOrNull { it.height } ?: 0
        scrollConnection.topBarHeight = topBarHeight.toFloat()
        val contentConstraints = Constraints.fixed(constraints.maxWidth, constraints.maxHeight)
        val contentPlaceables = contentMeasurables.map { it.measure(contentConstraints) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            val offset = scrollConnection.placementOffset()
            contentPlaceables.forEach { it.place(0, topBarHeight + offset) }
            scrollConnection.onContentPlaced(offset)
            // placed last so it's drawn above the content, and its shadow falls on it
            topBarPlaceables.forEach { it.place(0, offset) }
        }
    }
}
