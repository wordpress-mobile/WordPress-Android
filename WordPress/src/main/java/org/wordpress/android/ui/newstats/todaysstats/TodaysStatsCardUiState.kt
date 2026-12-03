package org.wordpress.android.ui.newstats.todaysstats

/**
 * UI State for the Today's Stats card in the new stats screen.
 */
sealed class TodaysStatsCardUiState {
    data object Loading : TodaysStatsCardUiState()

    data class Loaded(
        val views: Long,
        val visitors: Long,
        val likes: Long,
        val comments: Long,
        val chartData: ChartData
    ) : TodaysStatsCardUiState()

    data class Error(
        val message: String,
        val onRetry: () -> Unit
    ) : TodaysStatsCardUiState()
}

/**
 * Data for the sparkline chart showing views over time.
 * Contains both current period and previous period for comparison.
 */
data class ChartData(
    val currentPeriod: List<ViewsDataPoint>,
    val previousPeriod: List<ViewsDataPoint>
)

/**
 * A single data point for the chart.
 *
 * Views only: this is a sparkline with no axes, so the hour each point stands for is never written
 * anywhere. It used to carry a label as well, formatted under a hardcoded `Locale.US` — dead text
 * that would have read "2pm" to a French or Japanese reader the day anything rendered it (CMM-2870).
 * An hour label added back here belongs in `StatsDateSkeleton.hour`, which follows the device's
 * clock setting.
 *
 * @param views The number of views for this period
 */
data class ViewsDataPoint(
    val views: Long
)
