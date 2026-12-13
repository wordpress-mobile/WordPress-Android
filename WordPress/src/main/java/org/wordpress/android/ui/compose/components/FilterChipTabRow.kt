package org.wordpress.android.ui.compose.components

import android.content.res.Configuration.UI_MODE_NIGHT_YES
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.CollectionItemInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.collectionItemInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.wordpress.android.ui.compose.theme.AppThemeM3
import org.wordpress.android.ui.compose.unit.Margin

/**
 * A tab row drawn as a horizontally scrolling row of Material 3 filter chips.
 *
 * @param labels the tab labels in order; a label's index is its selection value
 * @param selectedIndex index of the selected tab, or out of range for no selection
 * @param onSelect called with the index of the tapped tab
 * @param modifier applied to the row itself
 * @param contentPadding padding around the row, so callers can line the chips up with their content
 * @param enabled whether the chips respond to taps; disabled chips are drawn and announced as disabled
 * @param trailingContent pinned after the chips, outside the tabs, so it stays visible as they scroll under it,
 * such as an action that adds a tab
 */
@Composable
fun FilterChipTabRow(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = FilterChipTabRowDefaults.ContentPadding,
    enabled: Boolean = true,
    trailingContent: (@Composable () -> Unit)? = null
) {
    val listState = rememberLazyListState()

    // Keeps the selected chip on screen when a pager swipe drives the selection
    LaunchedEffect(selectedIndex, labels.size) {
        if (selectedIndex !in labels.indices) return@LaunchedEffect
        if (listState.layoutInfo.visibleItemsInfo.isEmpty()) {
            // Not measured yet, so visibility can't be judged; place it at the next measurement.
            listState.requestScrollToItem(selectedIndex)
        } else if (!listState.isItemFullyVisible(selectedIndex)) {
            listState.animateScrollToItem(selectedIndex)
        }
    }

    val layoutDirection = LocalLayoutDirection.current
    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        LazyRow(
            state = listState,
            // with trailing content, the chips only take the width they need, so it follows the last one when
            // they fit, and they fade out under it when they don't
            modifier = Modifier
                .weight(1f, fill = trailingContent == null)
                .then(if (trailingContent != null) Modifier.fadingEndEdge { listState.canScrollForward } else Modifier)
                .semantics {
                    collectionInfo = CollectionInfo(rowCount = 1, columnCount = labels.size)
                },
            contentPadding = if (trailingContent == null) {
                contentPadding
            } else {
                PaddingValues(
                    start = contentPadding.calculateStartPadding(layoutDirection),
                    top = contentPadding.calculateTopPadding(),
                    end = Margin.Medium.value,
                    bottom = contentPadding.calculateBottomPadding()
                )
            },
            horizontalArrangement = Arrangement.spacedBy(Margin.Medium.value)
        ) {
            itemsIndexed(labels) { index, label ->
                val selected = index == selectedIndex
                FilterChip(
                    selected = selected,
                    onClick = { onSelect(index) },
                    label = { Text(label) },
                    enabled = enabled,
                    // FilterChip announces as a checkbox; this is a tab strip
                    modifier = Modifier.semantics {
                        role = Role.Tab
                        collectionItemInfo = CollectionItemInfo(
                            rowIndex = 0,
                            rowSpan = 1,
                            columnIndex = index,
                            columnSpan = 1
                        )
                    },
                    shape = MaterialTheme.shapes.large,
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = enabled,
                        selected = selected,
                        borderColor = MaterialTheme.colorScheme.outlineVariant
                    )
                )
            }
        }
        trailingContent?.let {
            Box(modifier = Modifier.padding(end = contentPadding.calculateEndPadding(layoutDirection))) { it() }
        }
    }
}

/**
 * Fades the end edge out while [isFaded] is true, so content scrolling under something pinned after it shows
 * there's more
 */
private fun Modifier.fadingEndEdge(isFaded: () -> Boolean) = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        if (!isFaded()) return@drawWithContent
        val width = FadeWidth.toPx().coerceAtMost(size.width)
        val isRtl = layoutDirection == LayoutDirection.Rtl
        val left = if (isRtl) 0f else size.width - width
        val colors = if (isRtl) listOf(Color.Transparent, Color.Black) else listOf(Color.Black, Color.Transparent)
        drawRect(
            brush = Brush.horizontalGradient(colors, startX = left, endX = left + width),
            topLeft = Offset(left, 0f),
            size = Size(width, size.height),
            blendMode = BlendMode.DstIn
        )
    }

private val FadeWidth = 24.dp

object FilterChipTabRowDefaults {
    /** Lines the chips up with a list padded by [Margin.Medium] */
    val ContentPadding = PaddingValues(
        horizontal = Margin.Medium.value,
        vertical = Margin.Small.value
    )
}

/**
 * Whether [index] is laid out and entirely inside the viewport, so only a clipped chip is scrolled
 * to and the row doesn't jump on every selection change
 */
private fun LazyListState.isItemFullyVisible(index: Int): Boolean {
    val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index } ?: return false
    return item.offset >= layoutInfo.viewportStartOffset &&
            item.offset + item.size <= layoutInfo.viewportEndOffset
}

@Preview(name = "Light Mode", showBackground = true)
@Preview(name = "Dark Mode", showBackground = true, uiMode = UI_MODE_NIGHT_YES)
@Composable
private fun FilterChipTabRowPreview() {
    // More labels than fit, so the scroll-into-view shows here.
    val labels = listOf("All", "Pending", "Unreplied", "Approved", "Spam", "Trashed")
    var selectedIndex by remember { mutableIntStateOf(0) }
    AppThemeM3 {
        FilterChipTabRow(
            labels = labels,
            selectedIndex = selectedIndex,
            onSelect = { selectedIndex = it }
        )
    }
}
