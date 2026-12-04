package org.wordpress.android.ui.newstats.viewsstats

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import org.wordpress.android.ui.newstats.StatsColors
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.os.ConfigurationCompat
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.CartesianDrawingContext
import com.patrykandpatrick.vico.compose.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.VerticalAxis
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianChartModelProducer
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianLayerRangeProvider
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.compose.cartesian.data.ColumnCartesianLayerModel
import com.patrykandpatrick.vico.compose.cartesian.data.columnModel
import com.patrykandpatrick.vico.compose.cartesian.data.lineModel
import com.patrykandpatrick.vico.compose.cartesian.decoration.HorizontalLine
import com.patrykandpatrick.vico.compose.cartesian.layer.ColumnCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.LineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberColumnCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.marker.CartesianMarker
import com.patrykandpatrick.vico.compose.cartesian.marker.CartesianMarkerVisibilityListener
import com.patrykandpatrick.vico.compose.cartesian.marker.DefaultCartesianMarker
import com.patrykandpatrick.vico.compose.cartesian.marker.rememberDefaultCartesianMarker
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoScrollState
import com.patrykandpatrick.vico.compose.common.Fill
import com.patrykandpatrick.vico.compose.common.Insets
import com.patrykandpatrick.vico.compose.common.component.LineComponent
import com.patrykandpatrick.vico.compose.common.data.ExtraStore
import com.patrykandpatrick.vico.compose.common.component.rememberShapeComponent
import com.patrykandpatrick.vico.compose.common.component.rememberTextComponent
import org.wordpress.android.R
import org.wordpress.android.ui.compose.theme.AppThemeM3
import org.wordpress.android.ui.compose.utils.horizontalFadingEdges
import org.wordpress.android.ui.newstats.components.CardPosition
import org.wordpress.android.ui.newstats.components.StatsCardMenu
import org.wordpress.android.ui.newstats.datasource.StatsUnit
import org.wordpress.android.ui.newstats.util.formatStatValue
import org.wordpress.android.ui.newstats.util.ShimmerBox
import org.wordpress.android.ui.newstats.util.rememberShimmerBrush
import java.util.Locale
import kotlin.math.abs

private val CardCornerRadius = 10.dp
private val CardPadding = 16.dp
private val CardMargin = 16.dp
private val ChartHeight = 180.dp
// Width of each bar in the views-over-time bar chart. With scroll disabled and fillMaxWidth,
// Vico scales the column collection to fit, so this sets the bars' width relative to the spacing.
private val ChartBarThickness = 24.dp
// Vertical space the loaded header occupies: headlineLarge line height (40dp) + 4dp + the difference
// row's bodyMedium line height (20dp). Reserved in the Unavailable state so a metric switch on a
// single-day period doesn't resize the card.
private val ChartHeaderHeight = 64.dp
// Size of the drill-down arrow shown inline next to the title for a soft-selected bar. Kept compact
// so it fits on the title row without growing it.
private val SelectedBarArrowSize = 28.dp
private val StatItemWidth = 100.dp
private val StatItemIndicatorHeight = 3.dp
private val BadgeCornerRadius = 4.dp

// Preview sample data constants
private const val SAMPLE_CURRENT_VIEWS = 7467L
private const val SAMPLE_PREVIOUS_VIEWS = 8289L
private const val SAMPLE_VIEWS_DIFFERENCE = -822L
private const val SAMPLE_VIEWS_PERCENTAGE = -9.9
private const val SAMPLE_VISITORS = 2000L
private const val SAMPLE_VISITORS_PERCENTAGE = 5.6
private const val SAMPLE_POSTS = 5L
private const val SAMPLE_POSTS_PERCENTAGE = 25.0
private const val SAMPLE_PERIOD_AVERAGE = 1066L
private val SAMPLE_CURRENT_PERIOD_DATA = listOf(800L, 1200L, 950L, 1100L, 1300L, 1017L, 1100L)
private val SAMPLE_PREVIOUS_PERIOD_DATA = listOf(1000L, 1400L, 1150L, 1200L, 1350L, 1089L, 1100L)

@Composable
fun ViewsStatsCard(
    uiState: ViewsStatsCardUiState,
    onChartTypeChanged: (ChartType) -> Unit,
    onChartIntervalSelected: (StatsUnit) -> Unit,
    onMetricSelected: (StatsMetric) -> Unit,
    onBarTapped: (Int) -> Unit,
    onRetry: () -> Unit,
    onRemoveCard: () -> Unit,
    modifier: Modifier = Modifier,
    onDrillIntoSelectedBar: () -> Unit = {},
    cardPosition: CardPosition? = null,
    onMoveUp: (() -> Unit)? = null,
    onMoveToTop: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    onMoveToBottom: (() -> Unit)? = null
) {
    val borderColor = MaterialTheme.colorScheme.outlineVariant

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = CardMargin, vertical = 8.dp)
            .clip(RoundedCornerShape(CardCornerRadius))
            .border(
                width = 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(CardCornerRadius)
            )
            .background(MaterialTheme.colorScheme.surface)
    ) {
        when (uiState) {
            is ViewsStatsCardUiState.Loading -> LoadingContent()
            is ViewsStatsCardUiState.Content -> ContentCard(
                uiState, onChartTypeChanged, onChartIntervalSelected, onMetricSelected, onBarTapped,
                onRetry, onRemoveCard, onDrillIntoSelectedBar, cardPosition, onMoveUp, onMoveToTop,
                onMoveDown, onMoveToBottom
            )
            is ViewsStatsCardUiState.Error -> ErrorContent(
                uiState, onRetry, onRemoveCard,
                cardPosition, onMoveUp, onMoveToTop, onMoveDown, onMoveToBottom
            )
        }
    }
}

@Composable
private fun LoadingContent() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(CardPadding)
    ) {
        // Header shimmer
        ShimmerBox(
            modifier = Modifier
                .width(60.dp)
                .height(24.dp)
        )
        Spacer(modifier = Modifier.height(12.dp))
        ChartRegionPlaceholder()
        Spacer(modifier = Modifier.height(16.dp))
        BottomStatsPlaceholder()
    }
}

/**
 * Placeholder for the chart region (totals row + chart area) while the chart calls are in flight.
 */
@Composable
private fun ChartRegionPlaceholder() {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Column {
                ShimmerBox(modifier = Modifier.width(80.dp).height(32.dp))
                Spacer(modifier = Modifier.height(4.dp))
                ShimmerBox(modifier = Modifier.width(100.dp).height(16.dp))
            }
            Spacer(modifier = Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.End) {
                ShimmerBox(modifier = Modifier.width(80.dp).height(16.dp))
                Spacer(modifier = Modifier.height(4.dp))
                ShimmerBox(modifier = Modifier.width(80.dp).height(16.dp))
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(ChartHeight)
                .clip(RoundedCornerShape(8.dp))
                .background(rememberShimmerBrush())
        )
    }
}

/** Placeholder for the bottom-stats row while the dedicated bottom call is in flight. */
@Composable
private fun BottomStatsPlaceholder() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        repeat(4) {
            ShimmerBox(
                modifier = Modifier
                    .width(70.dp)
                    .height(60.dp)
            )
        }
    }
}

@Composable
@Suppress("LongParameterList")
private fun ContentCard(
    state: ViewsStatsCardUiState.Content,
    onChartTypeChanged: (ChartType) -> Unit,
    onChartIntervalSelected: (StatsUnit) -> Unit,
    onMetricSelected: (StatsMetric) -> Unit,
    onBarTapped: (Int) -> Unit,
    onRetry: () -> Unit,
    onRemoveCard: () -> Unit,
    onDrillIntoSelectedBar: () -> Unit,
    cardPosition: CardPosition?,
    onMoveUp: (() -> Unit)?,
    onMoveToTop: (() -> Unit)?,
    onMoveDown: (() -> Unit)?,
    onMoveToBottom: (() -> Unit)?
) {
    val chart = state.chart
    Box(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(CardPadding)
                .alpha(if (state.isLoadingNewPeriod) 0.5f else 1f)
        ) {
            // Title + menu are always shown so the card controls stay reachable in every state.
            // Chart-type options only make sense once the chart has loaded; the interval is offered
            // alongside an unavailable chart too, since choosing Hours on a non-views metric is one
            // of the ways to land there and the menu is the way back out. The soft-selected bar's
            // date sits inline next to the title, so selecting a bar doesn't add a row or resize card.
            CardTitleRow(
                title = stringResource(state.selectedMetric.labelRes),
                selectedBar = state.selectedBar,
                onDrillIntoSelectedBar = onDrillIntoSelectedBar,
                chartMenu = { dismiss ->
                    ChartIntervalMenuItem(state.interval) {
                        onChartIntervalSelected(it)
                        dismiss()
                    }
                    if (chart is ChartUiState.Loaded) {
                        ChartTypeMenuItems(chart.chartType, onChartTypeChanged)
                    }
                },
                onRemoveCard = onRemoveCard,
                cardPosition = cardPosition,
                onMoveUp = onMoveUp,
                onMoveToTop = onMoveToTop,
                onMoveDown = onMoveDown,
                onMoveToBottom = onMoveToBottom
            )
            Spacer(modifier = Modifier.height(8.dp))
            // Chart region — loads independently of the bottom row
            when (chart) {
                is ChartUiState.Loading -> ChartRegionPlaceholder()
                is ChartUiState.Loaded -> {
                    HeaderStats(chart, selectedMetric = state.selectedMetric)
                    Spacer(modifier = Modifier.height(8.dp))
                    ViewsStatsChart(
                        chartData = chart.chartData,
                        periodAverage = chart.periodAverage,
                        chartType = chart.chartType,
                        selectedMetric = state.selectedMetric,
                        onBarTapped = onBarTapped,
                        selectedBarIndex = state.selectedBar?.index
                    )
                }
                is ChartUiState.Unavailable -> {
                    // Reserve the header's height (kept empty — an hourly response has no totals to
                    // summarise) so switching to an unavailable metric doesn't resize the card.
                    Spacer(modifier = Modifier.height(ChartHeaderHeight))
                    Spacer(modifier = Modifier.height(8.dp))
                    ChartUnavailableBox(onShowViews = { onMetricSelected(StatsMetric.VIEWS) })
                }
                is ChartUiState.Error -> ChartErrorBox(onRetry = onRetry)
            }
            // Bottom Stats Row — loads independently; hidden when its dedicated call failed
            when (val bottom = state.bottomStats) {
                is BottomStatsUiState.Loading -> {
                    Spacer(modifier = Modifier.height(16.dp))
                    BottomStatsPlaceholder()
                }
                is BottomStatsUiState.Loaded -> {
                    Spacer(modifier = Modifier.height(16.dp))
                    BottomStatsRow(
                        stats = bottom.stats,
                        selectedMetric = state.selectedMetric,
                        onMetricSelected = onMetricSelected
                    )
                }
                is BottomStatsUiState.Hidden -> Unit
            }
        }
        if (state.isLoadingNewPeriod) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun CardTitleRow(
    title: String,
    selectedBar: SelectedBar?,
    onDrillIntoSelectedBar: () -> Unit,
    chartMenu: @Composable ((dismiss: () -> Unit) -> Unit)?,
    onRemoveCard: () -> Unit,
    cardPosition: CardPosition?,
    onMoveUp: (() -> Unit)?,
    onMoveToTop: (() -> Unit)?,
    onMoveDown: (() -> Unit)?,
    onMoveToBottom: (() -> Unit)?
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            // The soft-selected bar's date is shown inline after the title (plus a drill-down arrow,
            // hidden for hourly buckets that have no narrower period). Inline placement avoids adding
            // a row, so selecting/clearing a bar never changes the card height.
            if (selectedBar != null) {
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = selectedBar.label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (selectedBar.canDrillDown) {
                    IconButton(
                        onClick = onDrillIntoSelectedBar,
                        modifier = Modifier.size(SelectedBarArrowSize)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = stringResource(
                                R.string.stats_view_selected_period_content_description
                            ),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
        StatsCardMenu(
            onRemoveClick = onRemoveCard,
            cardPosition = cardPosition,
            onMoveUp = onMoveUp,
            onMoveToTop = onMoveToTop,
            onMoveDown = onMoveDown,
            onMoveToBottom = onMoveToBottom,
            additionalContent = chartMenu
        )
    }
}

/**
 * Resolves a metric's chart accent color, falling back to the theme primary for Views so the default
 * chart keeps its familiar blue in both light and dark themes.
 */
@Composable
private fun metricColor(metric: StatsMetric): Color = metric.color ?: MaterialTheme.colorScheme.primary

@Composable
private fun HeaderStats(chart: ChartUiState.Loaded, selectedMetric: StatsMetric) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        // Left: Current and previous period totals with difference
        Column {
            Row {
                Text(
                    text = formatStatValue(chart.currentPeriodTotal),
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.alignByBaseline()
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = formatStatValue(chart.previousPeriodTotal),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.alignByBaseline()
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            DifferenceRow(
                difference = chart.difference,
                percentageChange = chart.percentageChange
            )
        }
        // Right: Date ranges with colored dots and average
        Column(horizontalAlignment = Alignment.End) {
            DateRangeWithDot(
                dateRange = chart.currentPeriodDateRange,
                dotColor = metricColor(selectedMetric)
            )
            Spacer(modifier = Modifier.height(4.dp))
            DateRangeWithDot(
                dateRange = chart.previousPeriodDateRange,
                dotColor = MaterialTheme.colorScheme.outline
            )
            Spacer(modifier = Modifier.height(4.dp))
            AverageRow(average = chart.periodAverage)
        }
    }
}

/**
 * Compact error shown in place of the header + chart when the chart calls fail. The bottom-stats
 * row is rendered separately, so it stays visible even while this is shown.
 */
@Composable
private fun ChartErrorBox(onRetry: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(ChartHeight)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = stringResource(R.string.stats_error_api),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error
            )
            Spacer(modifier = Modifier.height(12.dp))
            Button(onClick = onRetry) {
                Text(text = stringResource(R.string.retry))
            }
        }
    }
}

/**
 * Shown in place of the chart when the user picked a metric with no series for the current period (a
 * single-day/hourly response only carries views). The header is dropped too — there is nothing to
 * summarise — but its height is reserved by the caller so the card keeps the same size, while the
 * bottom row keeps showing all five values from its dedicated call.
 */
@Composable
private fun ChartUnavailableBox(onShowViews: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(ChartHeight)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)),
        contentAlignment = Alignment.Center
    ) {
        // Text + CTA both sit inside the fixed-height box, so the card size is unaffected. The CTA is a
        // one-tap escape back to Views, the one metric with an hourly series.
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = stringResource(R.string.stats_hourly_data_not_available),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(12.dp))
            Button(onClick = onShowViews) {
                Text(text = stringResource(R.string.stats_show_views))
            }
        }
    }
}

/**
 * The chart's interval, as a row that opens a sub-menu of the widths this period can draw.
 *
 * The row names the width the bars are at and the sub-menu ticks it, so the derived default needs
 * no Automatic entry to explain — it simply reads as "Interval — Days" with the tick on Days.
 * Hidden when there is nothing to choose between.
 *
 * Nested the way "Move card" is in [StatsCardMenu]; picking closes both levels, since a
 * [DropdownMenuItem] dismisses neither on its own.
 */
@Composable
private fun ChartIntervalMenuItem(
    state: ChartIntervalUiState,
    onIntervalSelected: (StatsUnit) -> Unit
) {
    if (state.offered.size < 2) return
    var expanded by remember { mutableStateOf(false) }

    Box {
        DropdownMenuItem(
            text = { Text(text = stringResource(R.string.stats_chart_interval)) },
            onClick = { expanded = true },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Outlined.CalendarMonth,
                    contentDescription = null
                )
            },
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(state.effectiveUnit.labelRes()),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = stringResource(R.string.stats_chart_interval_submenu)
                    )
                }
            }
        )

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            state.offered.forEach { unit ->
                DropdownMenuItem(
                    text = { Text(text = stringResource(unit.labelRes())) },
                    onClick = {
                        expanded = false
                        onIntervalSelected(unit)
                    },
                    trailingIcon = {
                        if (unit == state.effectiveUnit) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                )
            }
        }
    }
}

@StringRes
private fun StatsUnit.labelRes(): Int = when (this) {
    StatsUnit.HOUR -> R.string.stats_timeframe_hours
    StatsUnit.DAY -> R.string.stats_timeframe_days
    StatsUnit.WEEK -> R.string.stats_timeframe_weeks
    StatsUnit.MONTH -> R.string.stats_timeframe_months
    StatsUnit.YEAR -> R.string.stats_timeframe_years
}

/**
 * Menu items for chart type selection. Used as additionalContent in StatsCardMenu.
 */
@Composable
private fun ChartTypeMenuItems(
    currentChartType: ChartType,
    onChartTypeSelected: (ChartType) -> Unit
) {
    DropdownMenuItem(
        text = { Text(text = stringResource(R.string.stats_chart_type_lines)) },
        onClick = { onChartTypeSelected(ChartType.LINE) },
        enabled = currentChartType != ChartType.LINE,
        leadingIcon = {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.ShowChart,
                contentDescription = null
            )
        }
    )
    DropdownMenuItem(
        text = { Text(text = stringResource(R.string.stats_chart_type_bars)) },
        onClick = { onChartTypeSelected(ChartType.BAR) },
        enabled = currentChartType != ChartType.BAR,
        leadingIcon = {
            Icon(
                imageVector = Icons.Outlined.BarChart,
                contentDescription = null
            )
        }
    )
}

@Composable
private fun DifferenceRow(difference: Long, percentageChange: Double) {
    val isNegative = difference < 0
    val arrowText = if (isNegative) "↘" else if (difference > 0) "↗" else "↔"
    val color = when {
        difference < 0 -> MaterialTheme.colorScheme.error
        difference > 0 -> StatsColors.ChangeBadgePositive
        else -> MaterialTheme.colorScheme.outline
    }
    val locale = ConfigurationCompat.getLocales(LocalConfiguration.current)[0] ?: Locale.ROOT

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = formatDifference(difference),
            style = MaterialTheme.typography.bodyMedium,
            color = color
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = arrowText,
            style = MaterialTheme.typography.bodyMedium,
            color = color
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = String.format(locale, "%.1f%%", abs(percentageChange)),
            style = MaterialTheme.typography.bodyMedium,
            color = color
        )
    }
}

@Composable
private fun DateRangeWithDot(dateRange: String, dotColor: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = dateRange,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.outline
        )
        Spacer(modifier = Modifier.width(6.dp))
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
    }
}

@Composable
private fun AverageRow(average: Long) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = stringResource(R.string.stats_weekly_average, formatStatValue(average)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.outline
        )
        Spacer(modifier = Modifier.width(6.dp))
        Box(
            modifier = Modifier
                .width(8.dp)
                .height(1.dp)
                .background(MaterialTheme.colorScheme.outline)
        )
    }
}

@Composable
private fun ViewsStatsChart(
    chartData: ViewsStatsChartData,
    periodAverage: Long,
    chartType: ChartType,
    selectedMetric: StatsMetric,
    onBarTapped: (Int) -> Unit = {},
    selectedBarIndex: Int? = null
) {
    // Key the model producer on chartType so it gets recreated when chart type changes
    val modelProducer = remember(chartType) { CartesianChartModelProducer() }

    // Use both lists as keys to ensure LaunchedEffect re-runs when either changes
    LaunchedEffect(chartData.currentPeriod, chartData.previousPeriod, chartType) {
        if (chartData.currentPeriod.isNotEmpty()) {
            // Check hasPreviousPeriod inside the effect to avoid capturing stale values
            val hasPreviousPeriod = chartData.previousPeriod.isNotEmpty()
            // The two series can differ in length -- an unfinished calendar period compares its whole
            // span against a previous period of a different bucket count (March's 31 days against
            // February's 28). The bars align on the current period's slots and read the comparison by
            // index, leaving the tail without one at zero; the line instead keeps each series at its
            // own length, so neither dives to the axis over buckets it simply has no data for.
            val currentValues = chartData.currentPeriod.map { it.value }
            val previousValues = chartData.currentPeriod.indices.map {
                chartData.previousPeriod.getOrNull(it)?.value ?: 0L
            }
            when (chartType) {
                ChartType.LINE -> modelProducer.runTransaction {
                    lineModel {
                        // The line stops at the last elapsed bucket rather than dropping to zero over
                        // the part of the period that hasn't happened yet.
                        val elapsedValues = chartData.currentPeriod
                            .dropLastWhile { it.isUpcoming }
                            .map { it.value }
                        series(elapsedValues.ifEmpty { currentValues })
                        if (hasPreviousPeriod) {
                            // Clamped to the current period's slots but never padded out to them: a
                            // shorter previous period (February against March) ends where its own data
                            // ends, instead of reading as three days of zero views.
                            series(chartData.previousPeriod.take(currentValues.size).map { it.value })
                        }
                    }
                }
                ChartType.BAR -> modelProducer.runTransaction {
                    columnModel {
                        if (hasPreviousPeriod) {
                            // Series 1: current value when no
                            // delta (rounded top)
                            series(
                                currentValues.zip(previousValues) { current, previous ->
                                    if (previous <= current) current else 0L
                                }
                            )
                            // Series 2: current value when there
                            // is a delta (flat top)
                            series(
                                currentValues.zip(previousValues) { current, previous ->
                                    if (previous > current) current else 0L
                                }
                            )
                            // Series 3: delta (rounded top)
                            series(
                                currentValues.zip(previousValues) { current, previous ->
                                    maxOf(0L, previous - current)
                                }
                            )
                        } else {
                            series(currentValues)
                        }
                    }
                }
            }
        }
    }

    if (chartData.currentPeriod.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(ChartHeight)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.stats_no_data_yet),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    // The current-period series recolours to the selected metric; the previous period stays muted.
    val primaryColor = metricColor(selectedMetric)
    val secondaryColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)

    // The x axis is the current period's own slots, one label each, in both chart types: the comparison
    // series is read by index into those slots and never extends past them (see the model above). A
    // previous period with more buckets therefore has its tail drawn nowhere — February against January
    // shows no bar for Jan 29-31 — while the header's previous total, which is the whole preceding
    // calendar period, still counts them. That is deliberate: those buckets have no slot of their own to
    // sit in, and hanging "Jan 29-31" off the end of a February axis would read as February days.
    val dateLabels = chartData.currentPeriod.map { it.label }
    val axisLabels = chartData.axis.labels ?: dateLabels
    val bottomAxisValueFormatter = CartesianValueFormatter { _, value, _ ->
        axisLabels.getOrElse(value.toInt()) { value.toInt().toString() }
    }
    // Vico draws the slots where (slot - offset) is a multiple of the stride, and scales that stride
    // up by whole multiples until the labels fit -- so a stride of a whole day stays a whole day
    // however few labels there is room for, and the offset holds them on the hour the view model
    // aligned them to. See [ChartAxis.spacing] and [ChartAxis.offset].
    val axisSpacing = chartData.axis.spacing
    val axisOffset = chartData.axis.offset
    val bottomAxisItemPlacer = remember(axisSpacing, axisOffset) {
        HorizontalAxis.ItemPlacer.aligned(spacing = { axisSpacing }, offset = { axisOffset })
    }
    // Both series are shorter than the period whenever it hasn't finished: the current one stops at the
    // last elapsed bucket in LINE mode, and the comparison one stops wherever its own data ends. Vico
    // would then size the axis to the longer of the two and cut the chart short of the period -- on 5
    // March, February's 28 points would end "This Month" at the 28th and hide 29-31 entirely. Pin the
    // range to the slots instead, so the chart always spans the whole period.
    val slotRangeProvider = remember(dateLabels.size) { SlotCountRangeProvider(dateLabels.size) }

    // Marker value formatter to show date and views on touch
    val markerValueFormatter = remember(chartData) {
        ChartMarkerValueFormatter(
            currentPeriodData = chartData.currentPeriod,
            previousPeriodData = chartData.previousPeriod
        )
    }

    // Marker that shows on touch
    val marker = rememberDefaultCartesianMarker(
        label = rememberTextComponent(
            style = MaterialTheme.typography.bodySmall.copy(
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 12.sp
            ),
            lineCount = 3,
            padding = Insets(horizontal = 12.dp, vertical = 8.dp),
            background = rememberShapeComponent(
                fill = Fill(MaterialTheme.colorScheme.surfaceContainer),
                shape = RoundedCornerShape(25)
            )
        ),
        labelPosition = DefaultCartesianMarker.LabelPosition.AroundPoint,
        guideline = LineComponent(
            fill = Fill(MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
            thickness = 1.dp
        ),
        valueFormatter = markerValueFormatter
    )

    // Horizontal line for period average
    val averageLine = HorizontalLine(
        y = { periodAverage.toDouble() },
        line = LineComponent(
            fill = Fill(MaterialTheme.colorScheme.outline),
            thickness = 1.dp
        )
    )

    when (chartType) {
        ChartType.LINE -> {
            val areaGradient = Brush.verticalGradient(
                colors = listOf(
                    primaryColor.copy(alpha = 0.3f),
                    primaryColor.copy(alpha = 0f)
                )
            )

            CartesianChartHost(
                chart = rememberCartesianChart(
                    rememberLineCartesianLayer(
                        lineProvider = LineCartesianLayer.LineProvider.series(
                            LineCartesianLayer.Line(
                                fill = LineCartesianLayer.LineFill.single(Fill(primaryColor)),
                                areaFill = LineCartesianLayer.AreaFill.single(Fill(areaGradient)),
                                interpolator = LineCartesianLayer.Interpolator.Sharp
                            ),
                            LineCartesianLayer.Line(
                                fill = LineCartesianLayer.LineFill.single(Fill(secondaryColor)),
                                stroke = LineCartesianLayer.LineStroke.Dashed(),
                                interpolator = LineCartesianLayer.Interpolator.Sharp
                            )
                        ),
                        rangeProvider = slotRangeProvider
                    ),
                    startAxis = VerticalAxis.rememberStart(line = null),
                    bottomAxis = HorizontalAxis.rememberBottom(
                        valueFormatter = bottomAxisValueFormatter,
                        itemPlacer = bottomAxisItemPlacer
                    ),
                    marker = marker,
                    decorations = listOf(averageLine)
                ),
                modelProducer = modelProducer,
                scrollState = rememberVicoScrollState(scrollEnabled = false),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(ChartHeight)
            )
        }
        ChartType.BAR -> {
            // The marker shows on pointer-down and hides on pointer-up, so its visibility
            // callbacks cannot tell a tap from the start of a scroll. Track which bar the
            // pointer is over here, and drill down only once detectTapGestures confirms the
            // gesture was a tap -- an enclosing scroll consumes the drag, which cancels it.
            // Hit-testing is horizontal only, so a tap anywhere in this box selects the
            // nearest bar, matching the marker's existing behavior.
            var pressedIndex by remember { mutableIntStateOf(-1) }
            val barTapListener = remember {
                object : CartesianMarkerVisibilityListener {
                    override fun onShown(
                        marker: CartesianMarker,
                        targets: List<CartesianMarker.Target>
                    ) {
                        pressedIndex = targets.firstOrNull()?.x?.toInt() ?: -1
                    }

                    override fun onUpdated(
                        marker: CartesianMarker,
                        targets: List<CartesianMarker.Target>
                    ) {
                        pressedIndex = targets.firstOrNull()?.x?.toInt() ?: -1
                    }

                    override fun onHidden(marker: CartesianMarker) {
                        pressedIndex = -1
                    }
                }
            }
            // Build the base (full-color) and dimmed columns inside remember, keyed on the stable
            // inputs. LineComponent/List aren't stable keys, so keying on the freshly-allocated lists
            // would miss every recomposition and rebuild the provider on this hot path.
            val columnProvider = remember(primaryColor, secondaryColor, selectedBarIndex) {
                val roundedTop = RoundedCornerShape(topStartPercent = 20, topEndPercent = 20)
                val baseColumns = listOf(
                    LineComponent(fill = Fill(primaryColor), thickness = ChartBarThickness, shape = roundedTop),
                    LineComponent(fill = Fill(primaryColor), thickness = ChartBarThickness),
                    LineComponent(fill = Fill(secondaryColor), thickness = ChartBarThickness, shape = roundedTop)
                )
                val dimPrimary = dimColor(primaryColor)
                val dimSecondary = dimColor(secondaryColor)
                val dimmedColumns = listOf(
                    LineComponent(fill = Fill(dimPrimary), thickness = ChartBarThickness, shape = roundedTop),
                    LineComponent(fill = Fill(dimPrimary), thickness = ChartBarThickness),
                    LineComponent(fill = Fill(dimSecondary), thickness = ChartBarThickness, shape = roundedTop)
                )
                HighlightColumnProvider(baseColumns, dimmedColumns, selectedBarIndex)
            }
            CartesianChartHost(
                chart = rememberCartesianChart(
                    rememberColumnCartesianLayer(
                        columnProvider = columnProvider,
                        stackKeyProvider = ColumnCartesianLayer.StackKeyProvider.Stacked
                    ),
                    startAxis = VerticalAxis.rememberStart(
                        line = null
                    ),
                    bottomAxis = HorizontalAxis.rememberBottom(
                        valueFormatter = bottomAxisValueFormatter,
                        itemPlacer = bottomAxisItemPlacer
                    ),
                    marker = marker,
                    markerVisibilityListener = barTapListener,
                    decorations = listOf(averageLine)
                ),
                modelProducer = modelProducer,
                scrollState = rememberVicoScrollState(
                    scrollEnabled = false
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(ChartHeight)
                    .pointerInput(onBarTapped) {
                        detectTapGestures {
                            if (pressedIndex >= 0) onBarTapped(pressedIndex)
                        }
                    }
            )
        }
    }
}

@Composable
private fun BottomStatsRow(
    stats: List<StatItem>,
    selectedMetric: StatsMetric,
    onMetricSelected: (StatsMetric) -> Unit
) {
    // A plain scrollable Row plus the shared fading-edges modifier hints at off-screen items. The
    // modifier erases content with BlendMode.DstOut (background-agnostic) and is already RTL-aware,
    // and it grows/shrinks the fade with the actual scroll offset. The items act like a tab strip:
    // each is a metric selector (tapping it re-plots the chart, or shows the hourly-unavailable
    // state), and the selected one shows a bottom indicator line.
    val scrollState = rememberScrollState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(scrollState)
            .horizontalFadingEdges(scrollState),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        stats.forEach { stat ->
            StatItemCard(
                stat = stat,
                isSelected = stat.metric == selectedMetric,
                onClick = { onMetricSelected(stat.metric) }
            )
        }
    }
}

@Composable
private fun StatItemCard(stat: StatItem, isSelected: Boolean, onClick: () -> Unit) {
    val label = stringResource(stat.metric.labelRes)
    // The selected tab's indicator uses the metric's accent color so it matches the recoloured chart.
    val indicatorColor = if (isSelected) metricColor(stat.metric) else Color.Transparent

    Column(
        modifier = Modifier
            .width(StatItemWidth)
            .clickable(onClick = onClick)
            .semantics {
                role = Role.Tab
                selected = isSelected
            },
        horizontalAlignment = Alignment.Start
    ) {
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = formatStatValue(stat.value),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(4.dp))
        ChangeBadge(change = stat.change)
        // Tab-style bottom indicator; always laid out (transparent when unselected) so the row height
        // stays constant as the selection moves.
        Spacer(modifier = Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(StatItemIndicatorHeight)
                .clip(RoundedCornerShape(percent = 50))
                .background(indicatorColor)
        )
    }
}

@Composable
private fun ChangeBadge(change: StatChange) {
    val locale = ConfigurationCompat.getLocales(LocalConfiguration.current)[0] ?: Locale.ROOT
    val (text, backgroundColor, textColor) = when (change) {
        is StatChange.Positive -> Triple(
            "↗ ${String.format(locale, "%.1f%%", change.percentage)}",
            StatsColors.ChangeBadgePositive.copy(alpha = 0.15f),
            StatsColors.ChangeBadgePositive
        )
        is StatChange.Negative -> Triple(
            "↘ ${String.format(locale, "%.1f%%", change.percentage)}",
            StatsColors.ChangeBadgeNegative.copy(alpha = 0.15f),
            StatsColors.ChangeBadgeNegative
        )
        is StatChange.NoChange -> Triple(
            "↔ 0%",
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(BadgeCornerRadius))
            .background(backgroundColor)
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = textColor,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun ErrorContent(
    state: ViewsStatsCardUiState.Error,
    onRetry: () -> Unit,
    onRemoveCard: () -> Unit,
    cardPosition: CardPosition?,
    onMoveUp: (() -> Unit)?,
    onMoveToTop: (() -> Unit)?,
    onMoveDown: (() -> Unit)?,
    onMoveToBottom: (() -> Unit)?
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(CardPadding)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.stats_views),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            StatsCardMenu(
                onRemoveClick = onRemoveCard,
                cardPosition = cardPosition,
                onMoveUp = onMoveUp,
                onMoveToTop = onMoveToTop,
                onMoveDown = onMoveDown,
                onMoveToBottom = onMoveToBottom
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(ChartHeight)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.stats_no_data_yet),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = state.message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error
            )
            Spacer(modifier = Modifier.height(16.dp))
            Button(onClick = onRetry) {
                Text(text = stringResource(R.string.retry))
            }
        }
    }
}

private fun formatDifference(difference: Long): String {
    val formattedValue = formatStatValue(abs(difference))
    return if (difference < 0) "-$formattedValue" else "+$formattedValue"
}

// Alpha applied to non-selected bars while a bar is soft-selected, scaling the color's own alpha so
// the already-muted previous-period series stays proportionally faded.
private const val DIM_ALPHA_FACTOR = 0.3f

private fun dimColor(color: Color): Color = color.copy(alpha = color.alpha * DIM_ALPHA_FACTOR)

/**
 * A Vico [ColumnCartesianLayer.ColumnProvider] that renders the bar at [selectedIndex] in full color
 * and every other bar dimmed, across all three stacked series. When [selectedIndex] is null (no soft
 * selection) every bar uses the base color, matching the default appearance. [base] and [dimmed] each
 * hold one [LineComponent] per series, indexed by `seriesIndex`.
 */
private class HighlightColumnProvider(
    private val base: List<LineComponent>,
    private val dimmed: List<LineComponent>,
    private val selectedIndex: Int?
) : ColumnCartesianLayer.ColumnProvider {
    override fun getColumn(
        entry: ColumnCartesianLayerModel.Entry,
        extraStore: ExtraStore
    ): LineComponent {
        val useDimmed = selectedIndex != null && entry.x.toInt() != selectedIndex
        return (if (useDimmed) dimmed else base)[entry.seriesIndex]
    }

    override fun getWidestSeriesColumn(
        seriesKey: Any,
        seriesIndex: Int,
        extraStore: ExtraStore
    ): LineComponent = base[seriesIndex]
}

/**
 * Holds the x axis at [slotCount] slots however short the plotted series are.
 *
 * An unfinished calendar period plots fewer points than it spans — the current line stops at the last
 * elapsed bucket, and the comparison series stops wherever its own data ends — and Vico's intrinsic
 * range would shrink the chart to the longer of the two, dropping the rest of the period off the axis.
 *
 * The y range is delegated to [CartesianLayerRangeProvider.auto], whose dynamic rounding picks the
 * axis's top value; overriding x alone via `fixed()` would silently swap that for the plain unrounded
 * maximum and change every chart's vertical scale.
 */
private class SlotCountRangeProvider(private val slotCount: Int) : CartesianLayerRangeProvider {
    private val yRange = CartesianLayerRangeProvider.auto()

    override fun getMaxX(minX: Double, maxX: Double, extraStore: ExtraStore): Double =
        (slotCount - 1).toDouble().coerceAtLeast(maxX)

    override fun getMinY(minY: Double, maxY: Double, extraStore: ExtraStore): Double =
        yRange.getMinY(minY, maxY, extraStore)

    override fun getMaxY(minY: Double, maxY: Double, extraStore: ExtraStore): Double =
        yRange.getMaxY(minY, maxY, extraStore)
}

@Preview(showBackground = true)
@Composable
private fun ViewsStatsCardLoadingPreview() {
    AppThemeM3 {
        ViewsStatsCard(
            uiState = ViewsStatsCardUiState.Loading,
            onChartTypeChanged = {},
            onChartIntervalSelected = {},
            onMetricSelected = {},
            onBarTapped = {},
            onRetry = {},
            onRemoveCard = {}
        )
    }
}

private fun sampleLoadedState(chartType: ChartType): ViewsStatsCardUiState.Content {
    val currentPeriodLabels = listOf("Jan 14", "Jan 15", "Jan 16", "Jan 17", "Jan 18", "Jan 19", "Jan 20")
    val previousPeriodLabels = listOf("Jan 7", "Jan 8", "Jan 9", "Jan 10", "Jan 11", "Jan 12", "Jan 13")

    return ViewsStatsCardUiState.Content(
        chart = ChartUiState.Loaded(
            currentPeriodTotal = SAMPLE_CURRENT_VIEWS,
            previousPeriodTotal = SAMPLE_PREVIOUS_VIEWS,
            difference = SAMPLE_VIEWS_DIFFERENCE,
            percentageChange = SAMPLE_VIEWS_PERCENTAGE,
            currentPeriodDateRange = "14-20 Jan",
            previousPeriodDateRange = "7-13 Jan",
            chartData = ViewsStatsChartData(
                currentPeriod = currentPeriodLabels.zip(SAMPLE_CURRENT_PERIOD_DATA) { label, views ->
                    ChartDataPoint(label, views)
                },
                previousPeriod = previousPeriodLabels.zip(SAMPLE_PREVIOUS_PERIOD_DATA) { label, views ->
                    ChartDataPoint(label, views)
                }
            ),
            periodAverage = SAMPLE_PERIOD_AVERAGE,
            chartType = chartType
        ),
        bottomStats = BottomStatsUiState.Loaded(
            listOf(
                StatItem(
                    StatsMetric.VIEWS, SAMPLE_CURRENT_VIEWS,
                    StatChange.Negative(SAMPLE_VIEWS_PERCENTAGE)
                ),
                StatItem(
                    StatsMetric.VISITORS, SAMPLE_VISITORS,
                    StatChange.Negative(SAMPLE_VISITORS_PERCENTAGE)
                ),
                StatItem(StatsMetric.LIKES, 0, StatChange.NoChange),
                StatItem(StatsMetric.COMMENTS, 0, StatChange.NoChange),
                StatItem(
                    StatsMetric.POSTS, SAMPLE_POSTS,
                    StatChange.Positive(SAMPLE_POSTS_PERCENTAGE)
                )
            )
        ),
        interval = ChartIntervalUiState(
            offered = listOf(StatsUnit.DAY, StatsUnit.WEEK),
            effectiveUnit = StatsUnit.DAY
        )
    )
}

@Preview(showBackground = true)
@Composable
private fun ViewsStatsCardLoadedPreview() {
    AppThemeM3 {
        ViewsStatsCard(
            uiState = sampleLoadedState(ChartType.BAR),
            onChartTypeChanged = {},
            onChartIntervalSelected = {},
            onMetricSelected = {},
            onBarTapped = {},
            onRetry = {},
            onRemoveCard = {}
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun ViewsStatsCardLoadedLineChartPreview() {
    AppThemeM3 {
        ViewsStatsCard(
            uiState = sampleLoadedState(ChartType.LINE),
            onChartTypeChanged = {},
            onChartIntervalSelected = {},
            onMetricSelected = {},
            onBarTapped = {},
            onRetry = {},
            onRemoveCard = {}
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun ViewsStatsCardErrorPreview() {
    AppThemeM3 {
        ViewsStatsCard(
            uiState = ViewsStatsCardUiState.Error(
                message = stringResource(R.string.stats_error_api)
            ),
            onChartTypeChanged = {},
            onChartIntervalSelected = {},
            onMetricSelected = {},
            onBarTapped = {},
            onRetry = {},
            onRemoveCard = {}
        )
    }
}

@Preview(showBackground = true, uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ViewsStatsCardLoadedDarkPreview() {
    AppThemeM3 {
        ViewsStatsCard(
            uiState = sampleLoadedState(ChartType.BAR),
            onChartTypeChanged = {},
            onChartIntervalSelected = {},
            onMetricSelected = {},
            onBarTapped = {},
            onRetry = {},
            onRemoveCard = {}
        )
    }
}

// RTL preview to verify the bottom-stats fading edges mirror correctly.
@Preview(showBackground = true, locale = "ar")
@Composable
private fun ViewsStatsCardLoadedRtlPreview() {
    AppThemeM3 {
        ViewsStatsCard(
            uiState = sampleLoadedState(ChartType.BAR),
            onChartTypeChanged = {},
            onChartIntervalSelected = {},
            onMetricSelected = {},
            onBarTapped = {},
            onRetry = {},
            onRemoveCard = {}
        )
    }
}

/**
 * Custom marker value formatter that displays the date label and views count
 * for both current and previous period data points at the touched x-coordinate.
 */
private class ChartMarkerValueFormatter(
    private val currentPeriodData: List<ChartDataPoint>,
    private val previousPeriodData: List<ChartDataPoint>
) : DefaultCartesianMarker.ValueFormatter {
    override fun format(
        context: CartesianDrawingContext,
        targets: List<CartesianMarker.Target>
    ): CharSequence {
        val target = targets.firstOrNull() ?: return ""
        val x = target.x.toInt()
        return formatBothPeriods(x)
    }

    private fun formatBothPeriods(x: Int): String {
        // A bucket that hasn't happened yet has no value to report -- only the previous period's.
        val hasCurrent = x in currentPeriodData.indices && !currentPeriodData[x].isUpcoming
        val hasPrevious = x in previousPeriodData.indices

        if (!hasCurrent && !hasPrevious) return ""

        return buildString {
            // Show current period with date and the selected metric's value
            if (hasCurrent) {
                val current = currentPeriodData[x]
                append("● ${current.label}: ${formatStatValue(current.value)}")
            }
            // Show previous period with date and the selected metric's value
            if (hasPrevious) {
                if (hasCurrent) append("\n")
                val previous = previousPeriodData[x]
                append("○ ${previous.label}: ${formatStatValue(previous.value)}")
            }
        }
    }
}
