package org.wordpress.android.ui.reader.views.compose

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.fillMaxSize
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

/**
 * Hides the Reader's top bar as the content scrolls down and shows it again as soon as it scrolls up, as
 * AppBarLayout's `scroll|enterAlways` did. [canScroll] keeps the bar in place when the content can't scroll.
 */
class ReaderTopBarScrollConnection(private val canScroll: () -> Boolean) : NestedScrollConnection {
    private var offsetState by mutableFloatStateOf(0f)

    /** How far the top bar is pushed up, from 0 (shown) to -its height (hidden) */
    var offset: Float
        get() = offsetState
        private set(value) {
            offsetState = value
            translateContent?.invoke((placementOffset() - placedOffset).toFloat())
        }

    internal var topBarHeight = 0f

    /** The offset [ReaderShellLayout] last placed the content at */
    private var placedOffset = 0

    /**
     * Moves the content by how far it is from where [ReaderShellLayout] last placed it, as soon as the bar moves,
     * until the next layout places it there. A scrolling View in the content needs that: it works out each drag from
     * touch positions relative to itself, and only allows for its own movement if it happens during the nested scroll,
     * as it did under CoordinatorLayout. Moved only by the next layout, the View counts its own movement as part of
     * the next drag, which bounces the content up and down while the bar is partly hidden.
     */
    var translateContent: ((Float) -> Unit)? = null

    /** Where the content goes, rounded to pixels, and not above the top while the bar isn't composed */
    internal fun placementOffset() = offset.roundToInt().coerceAtLeast(-topBarHeight.roundToInt())

    internal fun onContentPlaced(offset: Int) {
        placedOffset = offset
        translateContent?.invoke(0f)
    }

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (offset == 0f && !canScroll()) return Offset.Zero
        val newOffset = (offset + available.y).coerceIn(-topBarHeight, 0f)
        val consumed = newOffset - offset
        offset = newOffset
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
