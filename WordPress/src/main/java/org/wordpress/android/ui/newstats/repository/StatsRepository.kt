package org.wordpress.android.ui.newstats.repository

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.wordpress.android.R
import org.wordpress.android.ui.newstats.datasource.CityViewsDataResult
import org.wordpress.android.ui.newstats.datasource.ArchiveEntryDataItem
import org.wordpress.android.ui.newstats.datasource.ArchiveSectionDataItem
import org.wordpress.android.ui.newstats.datasource.ArchivesDataResult
import org.wordpress.android.ui.newstats.datasource.ClicksDataResult
import org.wordpress.android.ui.newstats.datasource.CountryViewsDataResult
import org.wordpress.android.ui.newstats.datasource.DevicesDataResult
import org.wordpress.android.ui.newstats.datasource.FileDownloadsDataResult
import org.wordpress.android.ui.newstats.datasource.PostEmailStatsData
import org.wordpress.android.ui.newstats.datasource.PostEmailStatsDataResult
import org.wordpress.android.ui.newstats.datasource.PostViewsData
import org.wordpress.android.ui.newstats.datasource.PostViewsDataResult
import org.wordpress.android.ui.newstats.datasource.ReferrersDataResult
import org.wordpress.android.ui.newstats.datasource.RegionViewsDataResult
import org.wordpress.android.ui.newstats.datasource.SearchTermsDataResult
import org.wordpress.android.ui.newstats.datasource.StatsDataSource
import org.wordpress.android.ui.newstats.datasource.StatsInsightsData
import org.wordpress.android.ui.newstats.datasource.StatsInsightsDataResult
import org.wordpress.android.ui.newstats.datasource.StatsTagsData
import org.wordpress.android.ui.newstats.datasource.StatsTagsDataResult
import org.wordpress.android.ui.newstats.datasource.StatsSummaryDataResult
import org.wordpress.android.ui.newstats.datasource.StatsSummaryData
import org.wordpress.android.ui.newstats.datasource.StatsDateRange
import org.wordpress.android.ui.newstats.datasource.StatsUnit
import org.wordpress.android.ui.newstats.datasource.StatsVisitField
import org.wordpress.android.ui.newstats.datasource.StatsVisitsData
import org.wordpress.android.ui.newstats.datasource.StatsVisitsDataResult
import org.wordpress.android.ui.newstats.datasource.TopAuthorItem
import org.wordpress.android.ui.newstats.datasource.TopAuthorsDataResult
import org.wordpress.android.ui.newstats.datasource.TopPostsDataResult
import org.wordpress.android.ui.newstats.datasource.VideoPlaysDataResult
import org.wordpress.android.ui.newstats.datasource.StatsSubscribersDataResult
import org.wordpress.android.ui.newstats.datasource.SubscribersByUserTypeDataResult
import org.wordpress.android.ui.newstats.datasource.StatsEmailsSummaryDataResult
import org.wordpress.android.ui.newstats.datasource.UtmDataResult
import org.wordpress.android.ui.newstats.mostviewed.MostViewedDataSource
import kotlinx.coroutines.withContext
import org.wordpress.android.fluxc.utils.AppLogWrapper
import org.wordpress.android.modules.IO_THREAD
import org.wordpress.android.ui.newstats.ChartInterval
import org.wordpress.android.ui.newstats.StatsPeriod
import androidx.annotation.StringRes
import org.wordpress.android.ui.newstats.datasource.StatsErrorType
import org.wordpress.android.util.AppLog
import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale
import javax.inject.Inject
import javax.inject.Named
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs

private const val HOURLY_QUANTITY = 24
// Hourly queries end at an exact hour. "<day> 23:00:00" makes the 24-hour window cover that calendar
// day's 00:00–23:00 buckets; a date-only value (00:00) shifts the window back an hour and drops the
// day's 00:00 bucket.
private const val HOURLY_END_TIME = "23:00:00"
// The last hour bucket of a day, which is where an hourly window's elapsed series stops.
private const val LAST_HOUR_OF_DAY = 23
// An hour bucket's `period` carries the hour as well as the day ("2026-11-15 14:00:00"), the same
// shape [HOURLY_END_TIME] builds the window end from.
private const val HOUR_PERIOD_DATE_PATTERN = "yyyy-MM-dd HH:mm:ss"
private const val DAILY_QUANTITY = 1
private const val WEEKLY_QUANTITY = 7
private const val DAYS_BEFORE_END_DATE = -6
private const val DAYS_IN_7_DAYS = 7
private const val DAYS_IN_30_DAYS = 30
private const val MONTHS_IN_12_MONTHS = 12
private const val YEARS_IN_3_YEARS = 3
// A week bucket's `period` is not an ISO date: the API keys it as year, then the month and the day
// of the week's Monday, each separated by a literal "W" ("2013W07W22" is 22 July 2013). The same
// pattern the old Stats date formatter and the Weekly Roundup worker parse.
private const val WEEK_PERIOD_DATE_PATTERN = "yyyy'W'MM'W'dd"
// Stands in for a previous-period bucket the current window has no counterpart for, so the two
// series stay index-aligned past it. Deliberately not a parseable bucket key: nothing should read a
// date off it, and a key the formatters recognise would invite one.
private const val UNPAIRED_BUCKET_PERIOD = ""
private const val MAX_DAYS_IN_MONTH = 31
// The bar counts a chosen chart interval is offered between. One bar is not a chart, and much past
// the upper bound the bars are thinner than the gaps between them at phone width.
private const val MIN_CHART_BUCKETS = 2
private const val MAX_CHART_BUCKETS = 400
private const val MAX_DAYS_IN_2_YEARS = 731
// The most a month/year step can lose to a short month (31 Jan + 1 month = 28 Feb). A forward step
// landing within this of the present edge is that same window, not the neighbouring step.
private const val MAX_SHORT_MONTH_DRIFT_DAYS = 3L
// Backward paging stops once the window's start would reach this year, matching iOS's floor.
private const val NAVIGATION_FLOOR_YEAR = 2000
// The metrics the Views card needs from a stats/visits call: `views` drives the chart line and the
// header total; the rest fill the bottom-row totals. For non-hourly periods a single [fetchStatsForPeriod]
// call returns all of them, so the card needs no separate bottom-row request. Hourly (single-day)
// responses only populate `views`, so those periods fetch the bottom row from a dedicated day-level call.
private val CARD_STAT_FIELDS = listOf(
    StatsVisitField.VIEWS,
    StatsVisitField.VISITORS,
    StatsVisitField.LIKES,
    StatsVisitField.COMMENTS,
    StatsVisitField.POSTS
)
private const val PERCENTAGE_MULTIPLIER = 100.0
private const val PERCENTAGE_NO_CHANGE = 0.0

/**
 * Calculates the percentage change between a current and previous value.
 * Returns [PERCENTAGE_MULTIPLIER] (100%) when previous is 0 but current > 0,
 * and [PERCENTAGE_NO_CHANGE] (0%) when both are 0.
 */
internal fun calculateItemChangePercent(
    current: Long,
    previous: Long
): Double {
    val change = current - previous
    return if (previous > 0) {
        (change.toDouble() / previous.toDouble()) *
            PERCENTAGE_MULTIPLIER
    } else if (current > 0) {
        PERCENTAGE_MULTIPLIER
    } else {
        PERCENTAGE_NO_CHANGE
    }
}
private const val NUM_DAYS_TODAY = 1
private const val SUBSCRIBERS_DEFAULT_MAX = 10

// Number of referrers requested for the card. The detail screen requests all of them (max = 0,
// which the server treats as "unlimited").
private const val REFERRERS_CARD_MAX = 10
private const val REFERRERS_DETAIL_MAX = 0

// Number of archive entries requested for the card: 10, which is what Calypso's Traffic page asks
// for, deliberately, so the card reports the same numbers as the web for the same period.
//
// The server applies the cap as a SQL LIMIT per day table, across all archive types at once, and
// then caps the number of archive types to the same 10. A group's total is therefore the sum of
// whatever survived that per-day cap, not the group's true total: the card can read lower than the
// "show all" screen, which asks for everything (max = 0, "unlimited"). That divergence is the
// price of web parity on the card and is accepted -- the alternative is a card that disagrees with
// Calypso instead.
private const val ARCHIVES_CARD_MAX = 10
private const val ARCHIVES_DETAIL_MAX = 0

/** The calendar unit a calendar-aligned period pages by. */
private enum class CalendarUnit { WEEK, MONTH, YEAR }

/**
 * Repository for fetching stats data using the wordpress-rs API.
 * Handles hourly visits/views data for the Today's Stats card chart.
 */
@Suppress("LargeClass")
class StatsRepository @Inject constructor(
    private val statsDataSource: StatsDataSource,
    private val statsResultCache: StatsResultCache,
    private val appLogWrapper: AppLogWrapper,
    private val clock: Clock,
    @Named(IO_THREAD) private val ioDispatcher: CoroutineDispatcher,
) {
    private val dateFormatter = DateTimeFormatter.ISO_LOCAL_DATE
    private val weekPeriodFormatter = DateTimeFormatter.ofPattern(WEEK_PERIOD_DATE_PATTERN, Locale.ROOT)
    private val hourlyPeriodFormatter = DateTimeFormatter.ofPattern(HOUR_PERIOD_DATE_PATTERN, Locale.ROOT)

    /**
     * The current date, read through the injected [clock] so every window this class derives — and the
     * navigation built on top of them — can be tested on fixed calendar days (a week's last day, the
     * 30th, a leap day) instead of on whatever day the test happens to run.
     */
    private fun today(): LocalDate = LocalDate.now(clock)

    /**
     * Marks a result that must not be stored even though it is a [Success][StatsCacheKey]. A
     * comparison endpoint still reports success when only its previous-period request failed, and
     * every item then carries `previousViews = 0` and a +100% change; caching that would freeze the
     * wrong comparison in place instead of recomputing it on the next visit. [cached] also prefers
     * an existing entry over a result marked this way, so a partial comparison can't replace a
     * complete one the card is already showing.
     */
    private class CacheGate {
        var isComplete = true
            private set

        fun markIncomplete() {
            isComplete = false
        }
    }

    /**
     * Serves [key] from the in-memory cache when it holds it, otherwise runs [fetch] and caches the
     * result if [isCacheable] accepts it and [fetch] did not mark its [CacheGate] incomplete —
     * successes only, so an error or a thrown call always refetches. [forceRefresh] skips the
     * lookup, for a pull-to-refresh or a background revalidation.
     *
     * A gate-rejected result is not just left uncached: when the cache still holds this key, that
     * entry is returned in its place. Only complete results are ever stored, so the cached one is
     * strictly better than a partial comparison, and the caller never has to paint +100% over
     * numbers it already had. The entry stays stale, so the next load retries.
     *
     * Deliberately not wrapped in `withContext(ioDispatcher)`: a cache hit then returns without
     * suspending at all, so a card that already has its data repaints within the same frame.
     */
    private suspend fun <T : Any> cached(
        key: StatsCacheKey,
        forceRefresh: Boolean,
        isCacheable: (T) -> Boolean,
        fetch: suspend (CacheGate) -> T
    ): T {
        if (!forceRefresh) {
            statsResultCache.get<T>(key)?.let { return it }
        }
        // Read before the fetch: if the cache is emptied while this one is in flight — a
        // pull-to-refresh, or a sign-out — the result belongs to a cache that no longer exists and
        // put() drops it instead of writing it back.
        val generation = statsResultCache.currentGeneration
        val gate = CacheGate()
        val result = fetch(gate)
        return if (gate.isComplete) {
            result.also { if (isCacheable(it)) statsResultCache.put(key, it, generation) }
        } else {
            statsResultCache.get<T>(key) ?: result
        }
    }

    /**
     * The cache key for one request. Stamped with [today] so a window resolved on an earlier day —
     * or in another timezone — can never be served for this one.
     */
    private fun cacheKey(
        bucket: StatsCacheBucket,
        siteId: Long,
        period: StatsPeriod? = null,
        variant: String? = null
    ) = StatsCacheKey(bucket, siteId, today(), period, variant)

    /**
     * Whether [bucket]'s result for [period] can be served from memory. Cards check this before
     * loading, so a cache hit doesn't flash a loading placeholder.
     */
    fun isCached(
        bucket: StatsCacheBucket,
        siteId: Long,
        period: StatsPeriod? = null,
        variant: String? = null
    ): Boolean = statsResultCache.isCached(cacheKey(bucket, siteId, period, variant))

    /**
     * Whether the cached result for [bucket]/[period] predates this visit to the stats screen, and so
     * should be refreshed once in the background. False when nothing is cached, and false again once a
     * refresh has stored a fresh result.
     */
    fun needsRevalidation(
        bucket: StatsCacheBucket,
        siteId: Long,
        period: StatsPeriod? = null,
        variant: String? = null
    ): Boolean = statsResultCache.needsRevalidation(cacheKey(bucket, siteId, period, variant))

    /**
     * The cache queries for [fetchMostViewed], [fetchUtm] and [fetchHourlyViews], whose keys carry a
     * variant. They live here, next to the fetchers that write those keys, because a card deriving
     * the variant itself would silently stop matching if either side's encoding changed — the cache
     * would then look permanently empty and never revalidate, with nothing failing.
     */
    fun isMostViewedCached(siteId: Long, period: StatsPeriod, dataSource: MostViewedDataSource) =
        isCached(StatsCacheBucket.MOST_VIEWED, siteId, period, variant = dataSource.name)

    fun mostViewedNeedsRevalidation(
        siteId: Long,
        period: StatsPeriod,
        dataSource: MostViewedDataSource
    ) = needsRevalidation(StatsCacheBucket.MOST_VIEWED, siteId, period, variant = dataSource.name)

    /**
     * The chart's key carries its bucket width, so switching the interval can't be answered from the
     * bars drawn at the previous one — see [chartVariant] for why it is the resolved unit and not the
     * interval that goes into the key.
     *
     * The bottom row needs no equivalent: once it routes on the resolved unit, the only thing that
     * still reaches [fetchBottomStats] is an hourly chart, and that call derives its own unit from
     * the period ([calculateBottomStatsRange]) rather than from the chart's.
     */
    fun isChartCached(siteId: Long, period: StatsPeriod, interval: ChartInterval) =
        isCached(StatsCacheBucket.CHART, siteId, period, variant = chartVariant(period, interval))

    fun chartNeedsRevalidation(siteId: Long, period: StatsPeriod, interval: ChartInterval) =
        needsRevalidation(StatsCacheBucket.CHART, siteId, period, variant = chartVariant(period, interval))

    /**
     * Keyed on the unit the chart will be drawn at, not on the interval that asked for it: an explicit
     * pick that lands on the unit the window would have derived anyway produces a byte-identical
     * request, and keying it separately would answer it with a second fetch and a flash of
     * placeholders over the bars already on screen.
     *
     * The derived unit encodes as no variant at all, which is the key every chart request wrote before
     * the interval existed, so [ChartInterval.AUTOMATIC] keeps using it.
     */
    private fun chartVariant(period: StatsPeriod, interval: ChartInterval): String? {
        val resolved = chartUnitFor(period, interval)
        return ChartInterval.of(resolved).storageKey
            .takeIf { resolved != chartUnitFor(period, ChartInterval.AUTOMATIC) }
    }

    fun isUtmCached(siteId: Long, period: StatsPeriod, keys: List<String>) =
        isCached(StatsCacheBucket.UTM, siteId, period, variant = utmVariant(keys))

    fun utmNeedsRevalidation(siteId: Long, period: StatsPeriod, keys: List<String>) =
        needsRevalidation(StatsCacheBucket.UTM, siteId, period, variant = utmVariant(keys))

    fun isHourlyViewsCached(siteId: Long, offsetDays: Int) =
        isCached(StatsCacheBucket.HOURLY_VIEWS, siteId, variant = offsetDays.toString())

    fun hourlyViewsNeedsRevalidation(siteId: Long, offsetDays: Int) =
        needsRevalidation(StatsCacheBucket.HOURLY_VIEWS, siteId, variant = offsetDays.toString())

    private fun utmVariant(keys: List<String>) = keys.joinToString(",")

    /**
     * The concrete range immediately before [period], stepped by the period's own length.
     *
     * The step is the window measured in its natural bucket unit ([unitAndQuantityFor]): Today steps
     * one day, Last 7 Days seven days, Last 12 Months twelve months. Both endpoints shift by the same
     * calendar amount so the span is preserved, and the result is always a concrete
     * [StatsPeriod.Custom] — navigating away from a preset drops the preset (matching iOS), and a
     * single-day result renders hourly exactly as Today does.
     *
     * The calendar-aligned periods ([StatsPeriod.ThisWeek]/[StatsPeriod.ThisMonth]/[StatsPeriod.ThisYear],
     * and any full-calendar-unit Custom range they page onto) instead step to the *full* previous
     * calendar week/month/year via [calendarShift]: from a partial "this week" (Mon..today) back steps
     * to the whole previous week, not to a same-length mirror.
     *
     * [origin] is the period the user picked; it decides which of the two rhythms applies, so a rolling
     * preset keeps its fixed span even when a paged window happens to line up with a whole calendar
     * month (page back twice from Last 30 Days on the 29th and the intermediate window is exactly
     * November, which would otherwise start stepping — and coming back — as calendar months).
     */
    fun previousPeriod(period: StatsPeriod, origin: StatsPeriod? = null): StatsPeriod =
        stepPeriod(period, direction = -1, origin = origin)

    /**
     * The range immediately after [period], stepped by the period's own length. Clamped so the window
     * never ends after today; callers gate the control with [canNavigateForward]. When the result
     * lands exactly on a preset's own window it is returned as that preset (see [snapToPreset]), so
     * paging forward onto the present edge restores the original label — Today → back → forward shows
     * "Today", not today's date, and a full week → forward onto the present shows "This Week".
     *
     * [origin] is the period the user actually picked, carried by the caller across the intermediate
     * ranges that paging produces. Several presets can share one window — on the last day of the week
     * "Last 7 Days" and "This Week" are the same seven days — so without it the label the user chose
     * can silently turn into another one, which paging then steps differently.
     */
    fun nextPeriod(period: StatsPeriod, origin: StatsPeriod? = null): StatsPeriod {
        val shifted = stepPeriod(period, direction = 1, origin = origin)
        // Windows generated by navigation always end on a step boundary from today, so forward lands
        // exactly on the present edge. Clamp defensively in case a manually-picked range that isn't
        // aligned to today overshoots. Calendar steps already clamp their end to today.
        val today = today()
        val result = if (shifted.endDate > today) {
            val span = ChronoUnit.DAYS.between(shifted.startDate, shifted.endDate)
            StatsPeriod.Custom(today.minusDays(span), today)
        } else {
            shifted
        }
        if (origin != null && isShortMonthDriftOf(result, origin, today)) return origin
        return snapToPreset(result, source = period, origin = origin)
    }

    /**
     * Whether [range] is [origin]'s own present-edge window, missed by a day or three because a
     * month/year step clamped an endpoint to a shorter month on the way out and back.
     *
     * Paging back from Last 12 Months on 29 Feb, for instance, moves the end to 28 Feb (2027 has no
     * 29th) and paging forward can no longer recover the leap day: the window returns one day short of
     * the present, so it matches no preset and the forward arrow stays enabled at the present edge.
     * Only month- and year-granular windows can drift this way ([MAX_SHORT_MONTH_DRIFT_DAYS] is the
     * worst case, 31 Jan → 28 Feb), and their steps are a month or more apart, so a window this close
     * to the origin's is always the same window rather than the neighbouring one.
     */
    private fun isShortMonthDriftOf(range: StatsPeriod.Custom, origin: StatsPeriod, today: LocalDate): Boolean {
        val (unit, _) = unitAndQuantityFor(range.startDate, range.endDate)
        // A custom origin has no canonical present-edge window to drift from, and a day-granular
        // window steps by a fixed number of days, so neither can be left short by a month clamp.
        if (origin is StatsPeriod.Custom || unit == StatsUnit.DAY) return false
        val (originStart, originEnd) = currentPeriodWindow(origin)
        return range.endDate <= today &&
            daysApart(range.startDate, originStart) <= MAX_SHORT_MONTH_DRIFT_DAYS &&
            daysApart(range.endDate, originEnd) <= MAX_SHORT_MONTH_DRIFT_DAYS
    }

    private fun daysApart(first: LocalDate, second: LocalDate): Long =
        abs(ChronoUnit.DAYS.between(first, second))

    /**
     * Returns the preset whose canonical window exactly equals [range], or [range] itself when none
     * matches. Lets forward navigation that lands back on the present edge restore the preset label
     * instead of an equivalent Custom range. Only forward can match — every preset window ends today.
     * Day-based presets match exactly; a month preset whose window drifted by a short-month clamp is
     * recognised earlier, by [isShortMonthDriftOf], and otherwise stays Custom — a safe fallback
     * (identical data, shown as dates rather than the preset name).
     *
     * Several presets can describe the same window: on the last day of the week "Last 7 Days" and
     * "This Week" are the same seven days, and on a calendar-unit boundary day a "This week/month/
     * year" window collapses to the single day Today covers. The [origin] preset — the one the user
     * picked before paging away — wins those ties, so the label they chose is the one that comes back.
     * Failing that we prefer the preset whose calendar unit matches the navigated [source], keeping
     * "This Week" (and its whole-unit stepping) rather than switching to Today's daily stepping.
     */
    private fun snapToPreset(
        range: StatsPeriod.Custom,
        source: StatsPeriod,
        origin: StatsPeriod? = null
    ): StatsPeriod {
        val window = range.startDate to range.endDate
        val matches = StatsPeriod.presets().filter { currentPeriodWindow(it) == window }
        val sourceUnit = calendarUnitOf(source)
        return matches.firstOrNull { it == origin }
            ?: matches.firstOrNull { calendarUnitOf(it) == sourceUnit }
            ?: matches.firstOrNull()
            ?: range
    }

    /** Whether paging backward stays above the year-[NAVIGATION_FLOOR_YEAR] floor. */
    fun canNavigateBackward(period: StatsPeriod): Boolean {
        val (start, _) = currentPeriodWindow(period)
        return start.year > NAVIGATION_FLOOR_YEAR
    }

    /** Whether paging forward stays at or before today (the present edge). */
    fun canNavigateForward(period: StatsPeriod): Boolean {
        val (_, end) = currentPeriodWindow(period)
        return end < today()
    }

    /**
     * Shifts [period]'s concrete window by its own length in [direction] (-1 = back, +1 = forward),
     * returning a concrete [StatsPeriod.Custom]. The shift amount is `quantity × direction` in the
     * window's own bucket unit, so the span is preserved and month/year windows step by whole
     * calendar months/years rather than by a fixed number of days.
     */
    private fun shiftPeriod(period: StatsPeriod, direction: Int): StatsPeriod.Custom {
        val (start, end) = currentPeriodWindow(period)
        val (unit, quantity) = unitAndQuantityFor(start, end)
        val amount = quantity.toLong() * direction
        val (newStart, newEnd) = when (unit) {
            StatsUnit.YEAR -> start.plusYears(amount) to end.plusYears(amount)
            StatsUnit.MONTH -> start.plusMonths(amount) to end.plusMonths(amount)
            else -> start.plusDays(amount) to end.plusDays(amount)
        }
        return StatsPeriod.Custom(newStart, newEnd)
    }

    /**
     * [period]'s window moved by [config]'s whole span in [direction], the same shape as
     * [shiftPeriod] but with the step read off the preset instead of off the window's day count.
     */
    private fun shiftByConfig(period: StatsPeriod, config: PeriodConfig, direction: Int): StatsPeriod.Custom {
        val (start, end) = currentPeriodWindow(period)
        val amount = (config.quantity * direction).toLong()
        val (newStart, newEnd) = when (config.dateUnit) {
            DateUnit.YEAR -> start.plusYears(amount) to end.plusYears(amount)
            DateUnit.MONTH -> start.plusMonths(amount) to end.plusMonths(amount)
            DateUnit.DAY -> start.plusDays(amount) to end.plusDays(amount)
        }
        return StatsPeriod.Custom(newStart, newEnd)
    }

    /**
     * The step a fixed-span rolling preset pages by, or null when the rhythm has to be read off the
     * window instead — the calendar presets ([calendarUnitOf]), Today, and hand-picked Custom ranges,
     * none of which [getPeriodConfig] describes.
     *
     * Taking the step from the preset rather than from the window's day span is what keeps a
     * year-bucketed window paging by whole years: [unitFor] classifies by day count, and three whole
     * year buckets running 1 Jan → 1 Jan measure exactly [MAX_DAYS_IN_2_YEARS] days whenever neither
     * year between them is a leap year. On 1 January, Last 3 Years would otherwise be read as 25
     * months and stepped a month at a time — the back arrow landing on 1 Dec..1 Dec, three bars still
     * labelled as whole years with only December in the first, and the forward arrow unable to find
     * its way back to the preset. The three day-unit and month-unit presets step identically either
     * way; their windows can't reach the boundary.
     */
    private fun rollingStepOf(period: StatsPeriod): PeriodConfig? = when (period) {
        is StatsPeriod.Last7Days,
        is StatsPeriod.Last30Days,
        is StatsPeriod.Last12Months,
        is StatsPeriod.Last3Years -> getPeriodConfig(period)
        else -> null
    }

    /**
     * Steps [period] one position in [direction], using calendar-unit steps for the calendar-aligned
     * periods ([calendarUnitOf]), the preset's own span for the rolling ones ([rollingStepOf]) and the
     * span-preserving [shiftPeriod] for everything else.
     *
     * The rhythm comes from [origin] — the period the user picked — when the caller knows it, and from
     * the window's own shape otherwise. Paging produces concrete ranges, and a range's shape alone
     * can't tell a rolling period from a calendar one: thirty days ending on the 30th look exactly
     * like a calendar month.
     */
    private fun stepPeriod(period: StatsPeriod, direction: Int, origin: StatsPeriod? = null): StatsPeriod.Custom {
        val rhythm = origin ?: period
        val calendarUnit = calendarUnitOf(rhythm)
        if (calendarUnit != null) return calendarShift(period, calendarUnit, direction)
        return rollingStepOf(rhythm)?.let { shiftByConfig(period, it, direction) }
            ?: shiftPeriod(period, direction)
    }

    /**
     * The calendar unit a period pages by, or null for the rolling presets (Today, Last 7/30 days,
     * Last 12 months) that page by a fixed span. The three calendar presets map to their unit
     * directly; a Custom range maps only when it is exactly a full calendar week/month/year, so a
     * period paged onto a whole previous week/month/year keeps stepping in whole calendar units while
     * an arbitrary hand-picked range keeps its span-preserving step.
     */
    private fun calendarUnitOf(period: StatsPeriod): CalendarUnit? = when (period) {
        is StatsPeriod.ThisWeek -> CalendarUnit.WEEK
        is StatsPeriod.ThisMonth -> CalendarUnit.MONTH
        is StatsPeriod.ThisYear -> CalendarUnit.YEAR
        is StatsPeriod.Custom -> when {
            isFullCalendarYear(period.startDate, period.endDate) -> CalendarUnit.YEAR
            isFullCalendarMonth(period.startDate, period.endDate) -> CalendarUnit.MONTH
            isFullCalendarWeek(period.startDate, period.endDate) -> CalendarUnit.WEEK
            else -> null
        }
        else -> null
    }

    /**
     * Steps [period]'s window to the adjacent *full* calendar week/month/year in [direction],
     * returning a concrete [StatsPeriod.Custom]. Back always yields a whole calendar unit; forward
     * yields a whole unit too, except that landing on the present unit clamps the end to today (so it
     * matches the partial "this week/month/year" window and [snapToPreset] can restore the preset).
     */
    private fun calendarShift(period: StatsPeriod, unit: CalendarUnit, direction: Int): StatsPeriod.Custom {
        val (start, _) = currentPeriodWindow(period)
        val step = direction.toLong()
        val (newStart, fullEnd) = when (unit) {
            CalendarUnit.WEEK -> {
                val weekStart = start.with(TemporalAdjusters.previousOrSame(firstDayOfWeek())).plusWeeks(step)
                weekStart to weekStart.plusDays((DAYS_IN_7_DAYS - 1).toLong())
            }
            CalendarUnit.MONTH -> {
                val monthStart = start.withDayOfMonth(1).plusMonths(step)
                monthStart to monthStart.withDayOfMonth(monthStart.lengthOfMonth())
            }
            CalendarUnit.YEAR -> {
                val yearStart = start.withDayOfYear(1).plusYears(step)
                yearStart to yearStart.withDayOfYear(yearStart.lengthOfYear())
            }
        }
        val today = today()
        val end = if (fullEnd > today) today else fullEnd
        return StatsPeriod.Custom(newStart, end)
    }

    private fun firstDayOfWeek() = WeekFields.of(Locale.getDefault()).firstDayOfWeek

    private fun isFullCalendarWeek(start: LocalDate, end: LocalDate): Boolean =
        start == start.with(TemporalAdjusters.previousOrSame(firstDayOfWeek())) &&
            ChronoUnit.DAYS.between(start, end) == (DAYS_IN_7_DAYS - 1).toLong()

    private fun isFullCalendarMonth(start: LocalDate, end: LocalDate): Boolean =
        start.dayOfMonth == 1 && end == start.withDayOfMonth(start.lengthOfMonth())

    private fun isFullCalendarYear(start: LocalDate, end: LocalDate): Boolean =
        start == start.withDayOfYear(1) && end == start.withDayOfYear(start.lengthOfYear())

    /**
     * Fetches today's aggregated stats (views, visitors, likes, comments).
     *
     * @param siteId The WordPress.com site ID
     * @param forceRefresh Refetches instead of serving the cached result
     * @return Today's aggregated stats or error
     */
    suspend fun fetchTodayAggregates(
        siteId: Long,
        forceRefresh: Boolean = false
    ): TodayAggregatesResult = cached(
        key = cacheKey(StatsCacheBucket.TODAY_AGGREGATES, siteId),
        forceRefresh = forceRefresh,
        isCacheable = { it is TodayAggregatesResult.Success }
    ) {
        fetchTodayAggregatesFromNetwork(siteId)
    }

    private suspend fun fetchTodayAggregatesFromNetwork(
        siteId: Long
    ): TodayAggregatesResult = withContext(ioDispatcher) {
        val dateString = today().format(dateFormatter)

        val result = statsDataSource.fetchStatsVisits(
            siteId = siteId,
            unit = StatsUnit.DAY,
            quantity = DAILY_QUANTITY,
            endDate = dateString
        )

        when (result) {
            is StatsVisitsDataResult.Success -> {
                val data = result.data
                val views = data.visits.firstOrNull()?.visits ?: 0L
                val visitors = data.visitors.firstOrNull()?.visitors ?: 0L
                val likes = data.likes.firstOrNull()?.likes ?: 0L
                val comments = data.comments.firstOrNull()?.comments ?: 0L

                val aggregates = TodayAggregates(
                    views = views,
                    visitors = visitors,
                    likes = likes,
                    comments = comments
                )
                TodayAggregatesResult.Success(aggregates)
            }

            is StatsVisitsDataResult.Error -> {
                appLogWrapper.e(
                    AppLog.T.STATS,
                    "API Error fetching today aggregates: ${result.errorType}"
                )
                TodayAggregatesResult.Error(result.errorType.name)
            }
        }
    }

    /**
     * Fetches hourly views data for the specified date.
     *
     * The window ends at the target day itself ([formatApiEndDate] appends "23:00:00"), so its 24
     * buckets cover that calendar day's 00:00–23:00. Passing the next day's date instead would end the
     * window at 00:00, shifting it back an hour: the day's own 00:00 bucket would be dropped in favour
     * of the following day's.
     *
     * @param siteId The WordPress.com site ID
     * @param offsetDays Number of days to offset from today (0 = today, 1 = yesterday, etc.)
     * @param forceRefresh Refetches instead of serving the cached result
     * @return List of hourly views data points, or empty list if fetch fails
     */
    suspend fun fetchHourlyViews(
        siteId: Long,
        offsetDays: Int = 0,
        forceRefresh: Boolean = false
    ): HourlyViewsResult = cached(
        key = cacheKey(StatsCacheBucket.HOURLY_VIEWS, siteId, variant = offsetDays.toString()),
        forceRefresh = forceRefresh,
        isCacheable = { it is HourlyViewsResult.Success }
    ) {
        fetchHourlyViewsFromNetwork(siteId, offsetDays)
    }

    private suspend fun fetchHourlyViewsFromNetwork(
        siteId: Long,
        offsetDays: Int
    ): HourlyViewsResult = withContext(ioDispatcher) {
        val day = today().minusDays(offsetDays.toLong())

        val result = statsDataSource.fetchStatsVisits(
            siteId = siteId,
            unit = StatsUnit.HOUR,
            quantity = HOURLY_QUANTITY,
            endDate = formatApiEndDate(day, StatsUnit.HOUR)
        )

        when (result) {
            is StatsVisitsDataResult.Success -> {
                val dataPoints = result.data.visits.map { dataPoint ->
                    HourlyViewsDataPoint(period = dataPoint.period, views = dataPoint.visits)
                }
                HourlyViewsResult.Success(dataPoints)
            }

            is StatsVisitsDataResult.Error -> {
                appLogWrapper.e(
                    AppLog.T.STATS,
                    "API Error fetching hourly views: ${result.errorType}"
                )
                HourlyViewsResult.Error(result.errorType.name)
            }
        }
    }

    /**
     * Fetches aggregated weekly stats (views, visitors, likes, comments, posts).
     *
     * @param siteId The WordPress.com site ID
     * @param weeksAgo Number of weeks to go back (0 = current week ending today, 1 = previous week)
     * @return Weekly aggregated stats or error
     */
    suspend fun fetchWeeklyStats(siteId: Long, weeksAgo: Int = 0): WeeklyStatsResult =
        withContext(ioDispatcher) {
            val (startDate, endDate) = calculateWeekDateRange(weeksAgo)
            val endDateString = endDate.format(dateFormatter)

            val result = statsDataSource.fetchStatsVisits(
                siteId = siteId,
                unit = StatsUnit.DAY,
                quantity = WEEKLY_QUANTITY,
                endDate = endDateString
            )

            when (result) {
                is StatsVisitsDataResult.Success -> {
                    val data = result.data
                    val totalViews = data.visits.sumOf { it.visits }
                    val totalVisitors = data.visitors.sumOf { it.visitors }
                    val totalLikes = data.likes.sumOf { it.likes }
                    val totalComments = data.comments.sumOf { it.comments }
                    val totalPosts = data.posts.sumOf { it.posts }

                    val startDateFormatted = startDate.format(dateFormatter)

                    val aggregates = PeriodAggregates(
                        views = totalViews,
                        visitors = totalVisitors,
                        likes = totalLikes,
                        comments = totalComments,
                        posts = totalPosts,
                        startDate = startDateFormatted,
                        endDate = endDateString
                    )
                    WeeklyStatsResult.Success(aggregates)
                }

                is StatsVisitsDataResult.Error -> {
                    appLogWrapper.e(
                        AppLog.T.STATS,
                        "API Error fetching weekly stats: ${result.errorType}"
                    )
                    WeeklyStatsResult.Error(result.errorType.name)
                }
            }
        }

    /**
     * Fetches daily views data for a specific week.
     *
     * @param siteId The WordPress.com site ID
     * @param weeksAgo Number of weeks to go back (0 = current week ending today, 1 = previous week)
     * @return List of daily views data points or error
     */
    suspend fun fetchDailyViewsForWeek(siteId: Long, weeksAgo: Int = 0): DailyViewsResult =
        withContext(ioDispatcher) {
            val (_, endDate) = calculateWeekDateRange(weeksAgo)
            val endDateString = endDate.format(dateFormatter)

            val result = statsDataSource.fetchStatsVisits(
                siteId = siteId,
                unit = StatsUnit.DAY,
                quantity = WEEKLY_QUANTITY,
                endDate = endDateString
            )

            when (result) {
                is StatsVisitsDataResult.Success -> {
                    val dataPoints = result.data.toMetricDataPoints()
                    DailyViewsResult.Success(dataPoints)
                }

                is StatsVisitsDataResult.Error -> {
                    appLogWrapper.e(
                        AppLog.T.STATS,
                        "API Error fetching daily views: ${result.errorType}"
                    )
                    DailyViewsResult.Error(result.errorType.name)
                }
            }
        }

    /**
     * Fetches both aggregated weekly stats AND daily data points in a single API call.
     * This is more efficient than calling fetchWeeklyStats and fetchDailyViewsForWeek separately.
     *
     * @param siteId The WordPress.com site ID
     * @param weeksAgo Number of weeks to go back (0 = current week ending today, 1 = previous week)
     * @return Combined weekly stats with daily data points or error
     */
    suspend fun fetchWeeklyStatsWithDailyData(
        siteId: Long,
        weeksAgo: Int = 0
    ): WeeklyStatsWithDailyDataResult = withContext(ioDispatcher) {
        val (startDate, endDate) = calculateWeekDateRange(weeksAgo)
        val endDateString = endDate.format(dateFormatter)

        val result = statsDataSource.fetchStatsVisits(
            siteId = siteId,
            unit = StatsUnit.DAY,
            quantity = WEEKLY_QUANTITY,
            endDate = endDateString
        )

        when (result) {
            is StatsVisitsDataResult.Success -> {
                val data = result.data

                // Build aggregates
                val totalViews = data.visits.sumOf { it.visits }
                val totalVisitors = data.visitors.sumOf { it.visitors }
                val totalLikes = data.likes.sumOf { it.likes }
                val totalComments = data.comments.sumOf { it.comments }
                val totalPosts = data.posts.sumOf { it.posts }
                val startDateFormatted = startDate.format(dateFormatter)

                val aggregates = PeriodAggregates(
                    views = totalViews,
                    visitors = totalVisitors,
                    likes = totalLikes,
                    comments = totalComments,
                    posts = totalPosts,
                    startDate = startDateFormatted,
                    endDate = endDateString
                )

                // Build daily data points
                val dailyDataPoints = data.toMetricDataPoints()

                WeeklyStatsWithDailyDataResult.Success(aggregates, dailyDataPoints)
            }

            is StatsVisitsDataResult.Error -> {
                appLogWrapper.e(
                    AppLog.T.STATS,
                    "API Error fetching weekly stats with daily data: " +
                        "${result.errorType}"
                )
                WeeklyStatsWithDailyDataResult.Error(result.errorType.name)
            }
        }
    }

    /**
     * Fetches the chart data for a specific period with comparison to the previous period.
     *
     * Only the two chart windows (current + previous) are fetched here. The bottom-row totals load
     * separately via [fetchBottomStats] so the chart can render as soon as its own calls return,
     * independently of the bottom row (a slow or failed bottom call never blocks the chart).
     *
     * @param siteId The WordPress.com site ID
     * @param period The stats period to fetch
     * @param forceRefresh Refetches instead of serving the cached result
     * @return Chart stats for current and previous periods or error
     */
    suspend fun fetchStatsForPeriod(
        siteId: Long,
        period: StatsPeriod,
        interval: ChartInterval = ChartInterval.DEFAULT,
        forceRefresh: Boolean = false
    ): PeriodStatsResult = cached(
        key = cacheKey(StatsCacheBucket.CHART, siteId, period, variant = chartVariant(period, interval)),
        forceRefresh = forceRefresh,
        isCacheable = { it is PeriodStatsResult.Success }
    ) {
        fetchStatsForPeriodFromNetwork(siteId, period, interval)
    }

    private suspend fun fetchStatsForPeriodFromNetwork(
        siteId: Long,
        period: StatsPeriod,
        interval: ChartInterval
    ): PeriodStatsResult = withContext(ioDispatcher) {
        val periodRange = calculatePeriodDates(period, interval)

        val currentEndString = formatApiEndDate(periodRange.currentEnd, periodRange.unit)
        val previousEndString = formatApiEndDate(periodRange.previousEnd, periodRange.unit)

        // Fetch the current and previous chart periods in parallel. Both request [CARD_STAT_FIELDS] so
        // a single call powers the chart (views) and, for non-hourly periods, the bottom-row totals
        // too — letting the card avoid a separate bottom-row request. Hourly responses only populate
        // `views`; those (single-day) periods source the bottom row from a dedicated day-level call.
        val (currentResult, previousResult) = coroutineScope {
            val currentDeferred = async {
                statsDataSource.fetchStatsVisits(
                    siteId = siteId,
                    unit = periodRange.unit,
                    quantity = periodRange.currentQuantity,
                    endDate = currentEndString,
                    startDate = apiStartDateOrNull(periodRange.currentStart, periodRange.unit),
                    statFields = CARD_STAT_FIELDS
                )
            }
            val previousDeferred = async {
                statsDataSource.fetchStatsVisits(
                    siteId = siteId,
                    unit = periodRange.unit,
                    quantity = periodRange.previousQuantity,
                    endDate = previousEndString,
                    startDate = apiStartDateOrNull(periodRange.previousStart, periodRange.unit),
                    statFields = CARD_STAT_FIELDS
                )
            }
            currentDeferred.await() to previousDeferred.await()
        }

        if (currentResult is StatsVisitsDataResult.Success &&
            previousResult is StatsVisitsDataResult.Success
        ) {
            buildPeriodStatsSuccess(currentResult.data, previousResult.data, periodRange)
        } else {
            buildPeriodStatsError(currentResult, previousResult)
        }
    }

    /**
     * Formats the API `date` (window end) for [date] at [unit]. Hourly windows end at an exact hour
     * ("<day> 23:00:00") so the 24 buckets cover that calendar day's 00:00–23:00; all coarser units use
     * the plain date. See [HOURLY_END_TIME].
     */
    private fun formatApiEndDate(date: LocalDate, unit: StatsUnit): String {
        val dateString = date.format(dateFormatter)
        return if (unit == StatsUnit.HOUR) "$dateString $HOURLY_END_TIME" else dateString
    }

    /**
     * The API `start_date` for a window starting at [start] at [unit], or null when the window must not
     * send one.
     *
     * Every unit coarser than a day sends it; this is what the web app does
     * (`unit=month&date=<end>&start_date=<start>&quantity=<n>`), and for the same two reasons.
     *
     * It anchors the buckets: without a start the API does not tie its year buckets to the requested
     * window, so a range over two years comes back with the wrong buckets and every number on the card
     * — chart, header total, % change and bottom row alike — is wrong.
     *
     * It also truncates the window's first bucket to the range actually asked for. A Custom range
     * picked as 11 Feb – 7 Oct is nine month buckets either way, but without a start the February
     * bucket arrives whole and the card silently reports from the 1st — ten days the user did not ask
     * for, and ten days the list cards (which always send their own start) exclude. The same
     * truncation is what keeps the current and previous totals comparable: each then covers exactly
     * its own day span.
     *
     * The caveat is that truncating a bucket is exact for additive metrics (`views`) but not for
     * per-bucket uniques (`visitors`), which can come back at their full-bucket value. The web app
     * requests `views` and `visitors` together with a mid-bucket start and accepts the same, so this
     * matches rather than diverges from it.
     *
     * DAY and HOUR windows send none: their buckets are never partial, so unit + quantity + endDate
     * already pins the window exactly.
     *
     * Both reasons apply to any bucket wider than a day, which is why this is a test on the unit
     * rather than a list of two: a user-chosen chart interval can put a WEEK, MONTH or YEAR bucket on
     * a window far shorter than the one that unit would be derived from, and without a start the API
     * would answer with the whole bucket — all of November for a window of seven days.
     */
    private fun apiStartDateOrNull(start: LocalDate, unit: StatsUnit): String? =
        if (unit == StatsUnit.DAY || unit == StatsUnit.HOUR) null else start.format(dateFormatter)

    /**
     * Fetches the bottom-row totals from a dedicated call, for the single-day periods only: Today and a
     * Custom range whose start and end are the same day. Their chart is hourly and an hourly response
     * only populates `views`, so the row can't be derived from [fetchStatsForPeriod].
     *
     * Every other period fills the row straight from the chart's own [fetchStatsForPeriod] response —
     * it requests the same unit, quantity and windows — and never calls this. The routing lives in the
     * view model's `fillsBottomFromChart`.
     *
     * Returns [BottomStatsResult.Error] (the row is hidden) only when a call errors or throws; a
     * successful-but-empty response is summed to a legitimate all-zero row so a genuine zero-traffic
     * period still shows totals.
     *
     * @param siteId The WordPress.com site ID
     * @param period The stats period to fetch
     * @param forceRefresh Refetches instead of serving the cached result
     * @return Bottom-row totals for current and previous periods, or error
     */
    suspend fun fetchBottomStats(
        siteId: Long,
        period: StatsPeriod,
        forceRefresh: Boolean = false
    ): BottomStatsResult = cached(
        key = cacheKey(StatsCacheBucket.BOTTOM_STATS, siteId, period),
        forceRefresh = forceRefresh,
        isCacheable = { it is BottomStatsResult.Success }
    ) {
        fetchBottomStatsFromNetwork(siteId, period)
    }

    private suspend fun fetchBottomStatsFromNetwork(
        siteId: Long,
        period: StatsPeriod
    ): BottomStatsResult = withContext(ioDispatcher) {
        val bottomRange = calculateBottomStatsRange(period)

        val (currentResult, previousResult) = coroutineScope {
            val currentDeferred = async {
                fetchBottomStatsVisits(
                    siteId = siteId,
                    unit = bottomRange.unit,
                    quantity = bottomRange.currentQuantity,
                    startDate = bottomRange.currentStart,
                    endDate = bottomRange.currentEnd
                )
            }
            val previousDeferred = async {
                fetchBottomStatsVisits(
                    siteId = siteId,
                    unit = bottomRange.unit,
                    quantity = bottomRange.previousQuantity,
                    startDate = bottomRange.previousStart,
                    endDate = bottomRange.previousEnd
                )
            }
            currentDeferred.await() to previousDeferred.await()
        }

        val current = bottomAggregatesOrNull(currentResult)
        val previous = bottomAggregatesOrNull(previousResult)
        if (current != null && previous != null) {
            BottomStatsResult.Success(current, previous)
        } else {
            BottomStatsResult.Error
        }
    }

    /**
     * Fetches the dedicated bottom-row stats for the [startDate]..[endDate] window, restricting the
     * response to the metrics shown in the bottom row.
     *
     * Takes the window explicitly rather than a [PeriodDateRange] so the current and previous calls
     * cannot accidentally share one window's quantity — they can span different bucket counts.
     *
     * The request mirrors the chart's [fetchStatsForPeriod] exactly, [apiStartDateOrNull] included: a
     * DAY or HOUR window is defined by unit + quantity + endDate alone, while a MONTH or YEAR window
     * must send its start so the API anchors and truncates its buckets to the window asked for.
     */
    @Suppress("TooGenericExceptionCaught")
    private suspend fun fetchBottomStatsVisits(
        siteId: Long,
        unit: StatsUnit,
        quantity: Int,
        startDate: LocalDate,
        endDate: LocalDate
    ): StatsVisitsDataResult? {
        return try {
            statsDataSource.fetchStatsVisits(
                siteId = siteId,
                unit = unit,
                quantity = quantity,
                endDate = endDate.format(dateFormatter),
                startDate = apiStartDateOrNull(startDate, unit),
                statFields = CARD_STAT_FIELDS
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A bottom-stats failure must not cancel the sibling chart fetches or fail the whole
            // card; swallow it here and let the bottom row be hidden instead.
            appLogWrapper.e(AppLog.T.STATS, "Exception fetching bottom stats: ${e.message}")
            null
        }
    }

    private fun buildPeriodStatsSuccess(
        currentData: StatsVisitsData,
        previousData: StatsVisitsData,
        periodRange: PeriodDateRange
    ): PeriodStatsResult.Success {
        val currentDisplayDateString = periodRange.currentDisplayDate.format(dateFormatter)
        val previousDisplayDateString = periodRange.previousDisplayDate.format(dateFormatter)

        val currentAggregates = buildPeriodAggregates(
            currentData,
            periodRange.currentStart.format(dateFormatter),
            currentDisplayDateString
        )
        val previousAggregates = buildPeriodAggregates(
            previousData,
            periodRange.previousStart.format(dateFormatter),
            previousDisplayDateString
        )
        val currentBuckets = currentData.toMetricDataPoints()
        // An unfinished calendar period is charted over its whole span, so the current series is padded
        // out to the end of the week/month/year; the previous window is the whole preceding period, so
        // the buckets that haven't happened yet still have a comparison drawn over them.
        val currentPeriodData = currentBuckets + upcomingPoints(periodRange)
        val previousPeriodData = alignedPreviousBuckets(
            currentBuckets,
            previousData.toMetricDataPoints(),
            periodRange
        )

        return PeriodStatsResult.Success(
            currentAggregates = currentAggregates,
            previousAggregates = previousAggregates,
            currentPeriodData = currentPeriodData,
            previousPeriodData = previousPeriodData,
            unit = periodRange.unit
        )
    }

    /**
     * [previous] realigned to [current] when the two windows cut their leading bucket differently.
     *
     * The chart pairs the two series by index, which holds as long as both open on a bucket boundary.
     * The API truncates a leading bucket at the window's `start_date` rather than dropping it, so a
     * window that begins mid-bucket opens with a sliver — on a Monday-anchored week bucket, as little
     * as a single day. Under AUTOMATIC the window is always built from bucket boundaries, but a chosen
     * interval fixes the bucket width independently of the window, and the two windows sit a whole
     * period apart, so one can open mid-bucket while the other does not: "Last 12 months" in weeks
     * starts on a Monday this year and on a Sunday last year, which paired a full week against one day
     * and drew it as a +1637% rise.
     *
     * Dropping the extra leading bucket pairs whole bucket against whole bucket from there on, at the
     * cost of shifting the comparison by the days that sliver held. The current series is never
     * trimmed: a sliver at the start of the *current* window is the user's own data for a day they are
     * looking at, so the chart has to draw it. Where it has no counterpart the previous series gains
     * an empty slot instead ([UNPAIRED_BUCKET_PERIOD]), so the comparison resumes at the first bucket
     * both windows hold whole rather than sliding onto the wrong one.
     *
     * Three shapes reach here, and only the leading bucket is ever affected:
     *
     * - The previous window alone opens mid-bucket. Its sliver is dropped (the +1637% case above).
     * - The current window alone opens mid-bucket. Nothing in the previous window corresponds to it —
     *   "Last 30 days" in months on 29 November asks for a one-day October bucket and a whole
     *   November one, while the previous window is wholly inside October and comes back as a single
     *   bucket — so without a slot the November bar paired against nothing and read as +100%.
     * - Both open mid-bucket, on offsets that are unrelated because the windows sit a whole period
     *   apart. Equal slivers pair honestly; unequal ones ("This Month" in weeks beginning on a Sunday
     *   against an October beginning on a Thursday: one day against four) take the empty slot too.
     */
    private fun alignedPreviousBuckets(
        current: List<ViewsDataPoint>,
        previous: List<ViewsDataPoint>,
        periodRange: PeriodDateRange
    ): List<ViewsDataPoint> {
        val previousLeadingDays = leadingBucketDays(previous, periodRange.previousStart, periodRange.unit)
        val currentLeadingDays = leadingBucketDays(current, periodRange.currentStart, periodRange.unit)
        return when {
            previousLeadingDays != null && currentLeadingDays == null -> previous.drop(1)
            previousLeadingDays == null && currentLeadingDays != null -> unpairedBucket() + previous
            previousLeadingDays != null && previousLeadingDays != currentLeadingDays ->
                unpairedBucket() + previous.drop(1)
            else -> previous
        }
    }

    /**
     * How many days [data]'s leading bucket covers when the API truncated it at [windowStart], or null
     * when the window opens on a bucket boundary and the bucket is therefore whole.
     *
     * Checks the returned key as well as the date arithmetic, so that a response which omits the
     * partial bucket (or starts somewhere else entirely) is left alone rather than losing a whole one.
     * The count is what makes two slivers comparable: a window's offset into its leading bucket says
     * nothing about the other window's, so "both are partial" is not the same as "both are alike".
     */
    private fun leadingBucketDays(data: List<ViewsDataPoint>, windowStart: LocalDate, unit: StatsUnit): Int? {
        val start = windowStart.atStartOfDay()
        val bucketStart = bucketStart(start, unit)
        if (bucketStart == start || data.firstOrNull()?.period != bucketKey(bucketStart, unit)) return null
        val bucketEnd = advanceBuckets(bucketStart, 1, unit)
        return ChronoUnit.DAYS.between(start, bucketEnd).toInt()
    }

    /**
     * The empty slot a current bucket with no counterpart is paired against, holding its place on the
     * axis so every later bar reads the bucket the other window actually holds. It carries no values,
     * so the chart draws no comparison over that bar at all.
     */
    private fun unpairedBucket() = listOf(ViewsDataPoint(period = UNPAIRED_BUCKET_PERIOD, views = 0L))

    /**
     * Builds the bottom-row totals from a dedicated call result, or null when the row should be
     * hidden. Only a failed or thrown call (null result or error) hides the row; a successful
     * response is summed as-is, so a successful-but-empty response yields a legitimate all-zero row.
     */
    private fun bottomAggregatesOrNull(
        result: StatsVisitsDataResult?
    ): BottomStatsAggregates? = if (result is StatsVisitsDataResult.Success) {
        BottomStatsAggregates(
            views = result.data.visits.sumOf { it.visits },
            visitors = result.data.visitors.sumOf { it.visitors },
            likes = result.data.likes.sumOf { it.likes },
            comments = result.data.comments.sumOf { it.comments },
            posts = result.data.posts.sumOf { it.posts }
        )
    } else {
        null
    }

    private fun buildPeriodStatsError(
        currentResult: StatsVisitsDataResult,
        previousResult: StatsVisitsDataResult
    ): PeriodStatsResult.Error {
        val errorType = when {
            currentResult is StatsVisitsDataResult.Error ->
                currentResult.errorType
            previousResult is StatsVisitsDataResult.Error ->
                previousResult.errorType
            else -> StatsErrorType.UNKNOWN
        }
        appLogWrapper.e(
            AppLog.T.STATS,
            "API Error fetching period stats: $errorType"
        )
        return PeriodStatsResult.Error(errorType.name)
    }

    /**
     * Combines the parallel per-bucket lists in [StatsVisitsData] into one [ViewsDataPoint] per
     * bucket, so the chart can plot any of the five metrics from a single response. The metrics are
     * matched by their `period` key (rather than by list position) to stay correct even if a metric
     * omits a bucket; a metric with no entry for a bucket defaults to 0. The [visits] list drives the
     * bucket set, mirroring how it drives the chart's views series today.
     */
    private fun StatsVisitsData.toMetricDataPoints(): List<ViewsDataPoint> {
        val visitorsByPeriod = visitors.associate { it.period to it.visitors }
        val likesByPeriod = likes.associate { it.period to it.likes }
        val commentsByPeriod = comments.associate { it.period to it.comments }
        val postsByPeriod = posts.associate { it.period to it.posts }
        return visits.map { dataPoint ->
            ViewsDataPoint(
                period = dataPoint.period,
                views = dataPoint.visits,
                visitors = visitorsByPeriod[dataPoint.period] ?: 0L,
                likes = likesByPeriod[dataPoint.period] ?: 0L,
                comments = commentsByPeriod[dataPoint.period] ?: 0L,
                posts = postsByPeriod[dataPoint.period] ?: 0L
            )
        }
    }

    /** Sums [data] into the totals shown in the header and the bottom row. */
    private fun buildPeriodAggregates(
        data: StatsVisitsData,
        startDate: String,
        endDate: String
    ): PeriodAggregates {
        return PeriodAggregates(
            views = data.visits.sumOf { it.visits },
            visitors = data.visitors.sumOf { it.visitors },
            likes = data.likes.sumOf { it.likes },
            comments = data.comments.sumOf { it.comments },
            posts = data.posts.sumOf { it.posts },
            startDate = startDate,
            endDate = endDate
        )
    }

    /** The current series' trailing placeholders for [periodRange], or empty when it is complete. */
    private fun upcomingPoints(periodRange: PeriodDateRange): List<ViewsDataPoint> =
        periodRange.upcomingEnd?.let { upcomingDataPoints(periodRange.currentEnd, it, periodRange.unit) }.orEmpty()

    /**
     * The two windows a card region compares, and the API bucket [unit] both are fetched at.
     *
     * Each window carries its own quantity, and the two are *not* interchangeable — never send
     * [currentQuantity] on the previous request. Two kinds of period make them differ:
     *
     * - An unfinished calendar period ([calculateCalendarPeriodDates]): the current window stops at
     *   today while the previous one is the whole preceding week/month/year, so on a Wednesday
     *   "This Week" asks for 4 buckets and 7. Reusing the current quantity would truncate the
     *   comparison window and skew every % change on the card.
     * - A Custom range coarsened to MONTH or YEAR: the previous window mirrors the current one's exact
     *   *day* span (see [previousWindowMirror]), which always resolves to the same unit but not always
     *   to the same number of calendar buckets. Reusing the current quantity would make the API return
     *   an extra leading bucket and fold it into the previous total.
     */
    private data class PeriodDateRange(
        val currentStart: LocalDate,
        val currentEnd: LocalDate,
        val previousStart: LocalDate,
        val previousEnd: LocalDate,
        val currentQuantity: Int,
        val previousQuantity: Int,
        val unit: StatsUnit,
        // Display dates for the legend (may differ from API dates for hourly queries)
        val currentDisplayDate: LocalDate = currentEnd,
        val previousDisplayDate: LocalDate = previousEnd,
        /**
         * The end of the whole calendar period when it runs past [currentEnd], or null when the window
         * is already complete. The buckets between [currentEnd] and it have not happened yet; they are
         * appended to the current series as empty placeholders so the chart spans the whole period.
         */
        val upcomingEnd: LocalDate? = null
    )

    private enum class DateUnit { DAY, MONTH, YEAR }

    private data class PeriodConfig(val quantity: Int, val unit: StatsUnit, val dateUnit: DateUnit)

    /**
     * Computes the date range and API unit for a dedicated bottom-row fetch, coarsening the unit as the
     * span grows (day up to a month, month up to two years, year beyond) so the API de-duplicates
     * visitor uniques per bucket before the totals are summed. Each window's quantity is derived from
     * its own span — the two can cover a different number of buckets.
     *
     * The previous window is taken from the chart's own range rather than re-derived here, so the
     * header's and the bottom row's Views % change compare against identical windows and never
     * disagree. Deriving it independently is what made an hourly chart on an unfinished calendar
     * period show two different percentages for one metric: the chart compares This Week against the
     * whole of last week, while a mirror of the elapsed span compares it against the few days before
     * the week began. Which periods reach here depends on the chosen interval (see
     * `fillsBottomFromChart`), so this cannot assume a single-day window.
     */
    private fun calculateBottomStatsRange(period: StatsPeriod): PeriodDateRange {
        val (currentStart, currentEnd) = currentPeriodWindow(period)
        val (unit, currentQuantity) = unitAndQuantityFor(currentStart, currentEnd)
        val chartRange = calculatePeriodDates(period, ChartInterval.AUTOMATIC)
        val previousStart = chartRange.previousStart
        val previousEnd = chartRange.previousEnd
        val (_, previousQuantity) = unitAndQuantityFor(previousStart, previousEnd)
        return PeriodDateRange(
            currentStart = currentStart,
            currentEnd = currentEnd,
            previousStart = previousStart,
            previousEnd = previousEnd,
            currentQuantity = currentQuantity,
            previousQuantity = previousQuantity,
            unit = unit
        )
    }

    /**
     * Chooses the API [StatsUnit] and its quantity for the inclusive real-calendar [start]..[end]
     * window, coarsening the bucket as the span grows: day up to a full month, month up to two years,
     * year beyond that. Shared by the bottom-row range and the custom-period chart window so the
     * thresholds and the quantity rule live in one place and the two always agree.
     *
     * Call it once per window — the quantity describes the window it was given, and a window and its
     * [previousWindowMirror] can span different numbers of buckets.
     *
     * The quantity counts the calendar buckets the window *spans*, not the whole units elapsed
     * between its endpoints: the API returns `quantity` buckets ending at the bucket holding the end
     * date, so counting elapsed units drops the window's first bucket whenever the end's day-of-month
     * falls before the start's (Jan 15..Mar 5 elapses 1 whole month but spans 3: Jan, Feb, Mar).
     */
    private fun unitAndQuantityFor(start: LocalDate, end: LocalDate): Pair<StatsUnit, Int> {
        val unit = unitFor(start, end)
        return unit to quantityFor(start, end, unit)
    }

    /**
     * The bucket [StatsUnit] the inclusive [start]..[end] window is charted at. See
     * [unitAndQuantityFor].
     *
     * The year threshold is inclusive because three whole year buckets running 1 Jan → 1 Jan measure
     * exactly [MAX_DAYS_IN_2_YEARS] days whenever no leap year falls between them, and that is the
     * window Last 3 Years pages onto every 1 January. An exclusive test charted it as 25 month bars
     * directly below a selector still naming three years. The cliff itself is not new — a window one
     * day longer has always been year-bucketed — so this moves it by a day rather than reshaping how
     * hand-picked ranges are charted.
     */
    private fun unitFor(start: LocalDate, end: LocalDate): StatsUnit {
        val daysBetween = ChronoUnit.DAYS.between(start, end).toInt() + 1
        return when {
            daysBetween <= MAX_DAYS_IN_MONTH -> StatsUnit.DAY
            daysBetween >= MAX_DAYS_IN_2_YEARS -> StatsUnit.YEAR
            else -> StatsUnit.MONTH
        }
    }

    /**
     * How many [unit] buckets the inclusive [start]..[end] window spans. Split from [unitFor] so a
     * window can be measured at a unit chosen elsewhere — the calendar-aligned periods pick their unit
     * from the whole calendar week/month/year but request only the buckets up to today.
     */
    private fun quantityFor(start: LocalDate, end: LocalDate, unit: StatsUnit): Int = when (unit) {
        StatsUnit.MONTH ->
            (ChronoUnit.MONTHS.between(start.withDayOfMonth(1), end.withDayOfMonth(1)).toInt() + 1)
                .coerceAtLeast(1)
        StatsUnit.YEAR -> (end.year - start.year + 1).coerceAtLeast(1)
        // Counted between the two buckets' Mondays, for the same reason the month branch counts
        // between the two 1sts: a window that starts on a Friday and ends on the next Tuesday elapses
        // less than a week but spans two of the API's buckets.
        StatsUnit.WEEK ->
            (ChronoUnit.WEEKS.between(apiWeekStart(start), apiWeekStart(end)).toInt() + 1)
                .coerceAtLeast(1)
        StatsUnit.HOUR ->
            ((ChronoUnit.DAYS.between(start, end).toInt() + 1) * HOURLY_QUANTITY).coerceAtLeast(1)
        StatsUnit.DAY -> (ChronoUnit.DAYS.between(start, end).toInt() + 1).coerceAtLeast(1)
    }

    /**
     * The Monday the API's week bucket holding [date] starts on.
     *
     * Deliberately not [firstDayOfWeek], which is the *locale's* first day (Sunday in the US) and
     * drives how a calendar week is presented. The API's week buckets are Monday-anchored whatever
     * the device locale, so mixing the two would mis-count buckets for half the world.
     */
    private fun apiWeekStart(date: LocalDate): LocalDate =
        date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    /**
     * How the API keys the [unit] bucket starting at [date]. DAY, MONTH and YEAR buckets are keyed by
     * a plain ISO date; WEEK has its own W-separated form (see [WEEK_PERIOD_DATE_PATTERN]) and HOUR
     * carries the hour as well, since a date alone cannot tell two buckets of the same day apart.
     */
    private fun bucketKey(date: LocalDateTime, unit: StatsUnit): String = when (unit) {
        StatsUnit.WEEK -> date.format(weekPeriodFormatter)
        StatsUnit.HOUR -> date.format(hourlyPeriodFormatter)
        else -> date.format(dateFormatter)
    }

    /**
     * The immediately-preceding window that mirrors [start]..[end]'s exact day span, ending the day
     * before [start]. Used only where the chart itself compares against an exact day span (Today and
     * Custom): for those paths the day boundaries line up with the chart, so the Views % change stays
     * consistent. The fixed-span presets instead step both endpoints back by whole bucket units via
     * [previousWindowForConfig] — the same day span, but aligned to the buckets the chart plots.
     *
     * The mirror preserves the day span, so [unitAndQuantityFor] always resolves it to the same unit as
     * the window it mirrors — but not necessarily to the same bucket count, so its quantity must be
     * derived from the mirror itself (2023-12-31..2026-01-01 spans 4 years; its mirror spans 3).
     */
    private fun previousWindowMirror(start: LocalDate, end: LocalDate): Pair<LocalDate, LocalDate> {
        val daysBetween = ChronoUnit.DAYS.between(start, end).toInt() + 1
        val previousEnd = start.minusDays(1)
        val previousStart = previousEnd.minusDays((daysBetween - 1).toLong())
        return previousStart to previousEnd
    }

    /**
     * The window immediately before [currentStart]..[currentEnd], stepped back by the period's whole
     * span — `quantity` [PeriodConfig.dateUnit] steps — at *both* endpoints. Shared with
     * [calculateComparisonDateRanges] so the chart and the list cards derive it identically.
     *
     * Moving both endpoints by the same amount is what keeps the two totals comparable: the previous
     * window then covers the same number of days as the current one, and its last bucket is cut at the
     * same day of the month. Anchoring the end to [currentStart] instead — the day before it, or a
     * whole unit before it — makes a month-granular previous window a full twelve months against a
     * current window that only reaches today, so a site with flat traffic reads a steady loss (−8% on
     * the 1st of a month, falling to 0% on its last day) on the Views card and on every list card.
     *
     * Day-unit windows are untouched by the choice: `currentEnd − quantity days` and
     * `currentStart − 1 day` are the same date when the window spans `quantity` days.
     */
    private fun previousWindowForConfig(
        currentStart: LocalDate,
        currentEnd: LocalDate,
        config: PeriodConfig
    ): Pair<LocalDate, LocalDate> {
        val previousStart = subtractFromDate(currentStart, config.quantity, config.dateUnit)
        val previousEnd = subtractFromDate(currentEnd, config.quantity, config.dateUnit)
        return previousStart to previousEnd
    }

    /**
     * The two windows, their bucket unit and their bucket counts for [period], drawn at [interval].
     *
     * [interval] re-slices the windows; it never moves them. Each fork resolves
     * `interval.unit ?: <its own derivation>` and then measures both of its windows at whatever unit
     * came out, which is why the quantities all go through [quantityFor]: under
     * [ChartInterval.AUTOMATIC] that is the derivation the fork already did, and under an override it
     * is the same windows counted in different buckets.
     */
    @Suppress("ReturnCount")
    private fun calculatePeriodDates(period: StatsPeriod, interval: ChartInterval): PeriodDateRange {
        if (period is StatsPeriod.Today) return calculateTodayPeriodDates(interval)
        if (period is StatsPeriod.Custom) {
            return calculateCustomPeriodDates(period.startDate, period.endDate, interval)
        }

        // One read of today() for the whole computation. The calendar path derives both the elapsed end
        // and the whole period's span from it, and reading the clock twice lets a load that straddles
        // midnight pair a window from one day with an end from the next (an 8-bucket "This Week").
        val currentWindow = currentPeriodWindow(period)
        fullCalendarWindow(period, currentWindow)?.let {
            return calculateCalendarPeriodDates(period, currentWindow.second, it, interval)
        }

        val config = getPeriodConfig(period)
        val unit = interval.unit ?: config.unit
        val (currentStart, currentEnd) = currentWindow
        val (previousStart, previousEnd) = previousWindowForConfig(currentStart, currentEnd, config)

        // [previousWindowForConfig] steps both endpoints exactly config.quantity units back, so both
        // windows request the same number of buckets, and cover the same day span, by construction.
        // Measuring each window rather than reusing config.quantity is a no-op under AUTOMATIC: a
        // rolling preset only ever reaches here on its own canonical window, where
        // quantityFor(window, config.unit) == config.quantity by construction (a paged range is a
        // Custom and takes the fork above). StatsRepositoryTest pins that for all four presets.
        return PeriodDateRange(
            currentStart = currentStart,
            currentEnd = currentEnd,
            previousStart = previousStart,
            previousEnd = previousEnd,
            currentQuantity = quantityFor(currentStart, currentEnd, unit),
            previousQuantity = quantityFor(previousStart, previousEnd, unit),
            unit = unit
        )
    }

    /** The bucket unit the chart will actually request for [period] at [interval]. */
    fun chartUnitFor(period: StatsPeriod, interval: ChartInterval): StatsUnit =
        calculatePeriodDates(period, interval).unit

    /**
     * The bucket units worth offering for [period]: every one that would give the charted window
     * between [MIN_CHART_BUCKETS] and [MAX_CHART_BUCKETS] bars. One bar is not a chart, and several
     * hundred are indistinguishable from each other at phone width.
     *
     * Measured on the *charted* span — the upcoming part of an unfinished calendar period included —
     * so the menu doesn't quietly change its contents as the week fills up, for the same reason
     * [calculateCalendarPeriodDates] takes its unit from the whole calendar period.
     *
     * The unit [ChartInterval.AUTOMATIC] resolves to is always among the results, since a derived
     * unit is by construction one that fits the window. The menu leans on that: it has no Automatic
     * entry, and ticks the unit the chart is drawn at.
     */
    fun offeredUnits(period: StatsPeriod): List<StatsUnit> {
        val range = calculatePeriodDates(period, ChartInterval.AUTOMATIC)
        val chartEnd = range.upcomingEnd ?: range.currentEnd
        return StatsUnit.entries.filter { unit ->
            quantityFor(range.currentStart, chartEnd, unit) in MIN_CHART_BUCKETS..MAX_CHART_BUCKETS
        }
    }

    /**
     * The chart windows for an unfinished calendar period ([StatsPeriod.ThisWeek]/[StatsPeriod.ThisMonth]/
     * [StatsPeriod.ThisYear]), whose whole calendar week/month/year is [fullWindow] and whose elapsed
     * part ends at [currentEnd] (today). Both are passed in, from one read of the clock.
     *
     * The chart spans the *whole* period rather than stopping at today — matching iOS — so on a
     * Wednesday "This Week" plots Monday through Sunday, with the days still to come carrying only the
     * previous period's bars. Three things follow from that:
     *
     * - The bucket unit comes from the whole period, not from the part of it that has elapsed, so the
     *   granularity doesn't change as the period fills up: "This Year" is twelve month buckets on 5
     *   January just as it is in December, rather than five day buckets.
     * - The current window is still only fetched up to today (the API has nothing for days that haven't
     *   happened); [PeriodDateRange.upcomingEnd] carries the rest of the period so
     *   [buildPeriodStatsSuccess] can append the empty buckets the chart draws.
     * - The previous window is the *whole* preceding calendar week/month/year, untrimmed, so the part
     *   of the period that hasn't happened yet still has a comparison drawn over it. The totals compare
     *   whole period against whole period, which is what iOS does: on a Wednesday "This Week" reads
     *   this week so far against all of last week. See [calculateComparisonDateRanges], which derives
     *   the same window for every other card so one screen never mixes two baselines.
     *
     * The elapsed part is deliberately *not* carved out of the previous window. Doing so is only exact
     * while a bucket is a day — at a coarser unit the last elapsed bucket is a month that has only
     * partly happened — and the obvious repair, re-requesting the previous window ending at its
     * equivalent day, does not work either: the API truncates a bucket's additive metrics at the
     * requested end date but returns whole-bucket visitor uniques, so the comparison would be right for
     * views and wrong for visitors. Matching iOS avoids the question entirely.
     */
    private fun calculateCalendarPeriodDates(
        period: StatsPeriod,
        currentEnd: LocalDate,
        fullWindow: Pair<LocalDate, LocalDate>,
        interval: ChartInterval
    ): PeriodDateRange {
        val (currentStart, fullEnd) = fullWindow
        val unit = interval.unit ?: unitFor(currentStart, fullEnd)

        val (previousStart, previousEnd) = previousCalendarWindow(currentStart, calendarUnitOf(period))

        return PeriodDateRange(
            currentStart = currentStart,
            currentEnd = currentEnd,
            previousStart = previousStart,
            previousEnd = previousEnd,
            currentQuantity = quantityFor(currentStart, currentEnd, unit),
            previousQuantity = quantityFor(previousStart, previousEnd, unit),
            unit = unit,
            upcomingEnd = fullEnd.takeIf { it > currentEnd }
        )
    }

    /**
     * The whole calendar week/month/year a calendar-aligned period belongs to — the future part of it
     * included — or null for every other period. [currentWindow] (from [currentPeriodWindow]) stops at
     * today; this is the window the chart spans. Takes the current window rather than re-deriving it so
     * the whole computation rests on a single read of the clock.
     */
    private fun fullCalendarWindow(
        period: StatsPeriod,
        currentWindow: Pair<LocalDate, LocalDate>
    ): Pair<LocalDate, LocalDate>? {
        val (start, _) = currentWindow
        return when (period) {
            is StatsPeriod.ThisWeek -> start to start.plusDays((DAYS_IN_7_DAYS - 1).toLong())
            is StatsPeriod.ThisMonth -> start to start.withDayOfMonth(start.lengthOfMonth())
            is StatsPeriod.ThisYear -> start to start.withDayOfYear(start.lengthOfYear())
            else -> null
        }
    }

    /**
     * The whole calendar [unit] immediately before the one starting at [start] — last week, last month,
     * last year. This is the window a calendar-aligned period compares against, for the Views card
     * ([calculateCalendarPeriodDates]) and every other card ([calculateComparisonDateRanges]) alike.
     */
    private fun previousCalendarWindow(start: LocalDate, unit: CalendarUnit?): Pair<LocalDate, LocalDate> {
        val previousStart = when (unit) {
            CalendarUnit.WEEK -> start.minusWeeks(1)
            CalendarUnit.MONTH -> start.minusMonths(1)
            CalendarUnit.YEAR -> start.minusYears(1)
            null -> start.minusDays(1)
        }
        return previousStart to start.minusDays(1)
    }

    /**
     * [start] moved forward by [buckets] whole [unit] buckets.
     *
     * Exhaustive on purpose: an HOUR bucket falling through to a day-wide step is what made an hourly
     * chart pad a week with a handful of day-wide bars instead of the hours it was drawn in.
     */
    private fun advanceBuckets(start: LocalDateTime, buckets: Int, unit: StatsUnit): LocalDateTime {
        val amount = buckets.toLong()
        return when (unit) {
            StatsUnit.YEAR -> start.plusYears(amount)
            StatsUnit.MONTH -> start.plusMonths(amount)
            StatsUnit.WEEK -> start.plusWeeks(amount)
            StatsUnit.DAY -> start.plusDays(amount)
            StatsUnit.HOUR -> start.plusHours(amount)
        }
    }

    /**
     * The empty buckets between [currentEnd] and [upcomingEnd] — the part of a calendar period that
     * hasn't happened yet. Appended to the current series so the chart spans the whole period, with
     * only the previous period's bars drawn over the days still to come.
     *
     * The placeholders are keyed by their own bucket start date in the API's own format for that unit
     * ([bucketKey]), so they label themselves exactly like the buckets the API returns.
     */
    private fun upcomingDataPoints(
        currentEnd: LocalDate,
        upcomingEnd: LocalDate,
        unit: StatsUnit
    ): List<ViewsDataPoint> {
        val points = mutableListOf<ViewsDataPoint>()
        // Where the elapsed series actually stops. An hourly window covers whole days, so its last
        // bucket is [currentEnd]'s 23:00 and the first placeholder is the next day's 00:00; every
        // coarser unit stops at the bucket holding [currentEnd].
        val elapsedEnd = if (unit == StatsUnit.HOUR) {
            currentEnd.atTime(LAST_HOUR_OF_DAY, 0)
        } else {
            currentEnd.atStartOfDay()
        }
        // The upcoming part runs to the end of [upcomingEnd]'s own day, which for the date-granular
        // units is the same bound as "bucket starts on or before [upcomingEnd]".
        val endExclusive = upcomingEnd.plusDays(1).atStartOfDay()
        var bucket = advanceBuckets(bucketStart(elapsedEnd, unit), 1, unit)
        while (bucket.isBefore(endExclusive)) {
            points.add(ViewsDataPoint(period = bucketKey(bucket, unit), views = 0L, isUpcoming = true))
            bucket = advanceBuckets(bucket, 1, unit)
        }
        return points
    }

    /** The start of the [unit] bucket holding [date]. */
    private fun bucketStart(date: LocalDateTime, unit: StatsUnit): LocalDateTime = when (unit) {
        StatsUnit.YEAR -> date.toLocalDate().withDayOfYear(1).atStartOfDay()
        StatsUnit.MONTH -> date.toLocalDate().withDayOfMonth(1).atStartOfDay()
        StatsUnit.WEEK -> apiWeekStart(date.toLocalDate()).atStartOfDay()
        StatsUnit.DAY -> date.toLocalDate().atStartOfDay()
        StatsUnit.HOUR -> date.truncatedTo(ChronoUnit.HOURS)
    }

    /**
     * The inclusive real-calendar current window (start..end) for a period. Shared by both the chart
     * window ([calculatePeriodDates]) and the bottom-row window ([calculateBottomStatsRange]) so the
     * current window is never derived from two different code paths.
     *
     * Note: [calculatePeriodDates] handles the hourly cases (Today and single-day Custom) separately
     * before reaching here, so those build their own window ending at "<day> 23:00:00".
     */
    /**
     * The window a period covers, for callers that need to *show* the dates a preset resolves to
     * (the Traffic selector's label) rather than fetch them. Delegates to the same
     * [currentPeriodWindow] every request is built from, so a label can never name a different
     * window from the one the cards below it loaded.
     */
    fun periodWindow(period: StatsPeriod): Pair<LocalDate, LocalDate> = currentPeriodWindow(period)

    /**
     * The whole calendar [year], clamped so the window never runs past today — the current year covers
     * the year so far, exactly as the year-to-date presets do. Lives here because [today] is the one
     * read of the injected clock, and because a full 1 Jan..31 Dec range is what [calendarUnitOf]
     * recognises as a calendar year, so a completed year drilled into from the chart then pages and
     * charts as one whole year.
     */
    fun calendarYearWindow(year: Int): Pair<LocalDate, LocalDate> {
        val firstDay = LocalDate.of(year, 1, 1)
        return firstDay to minOf(firstDay.with(TemporalAdjusters.lastDayOfYear()), today())
    }

    private fun currentPeriodWindow(period: StatsPeriod): Pair<LocalDate, LocalDate> {
        val today = today()
        return when (period) {
            is StatsPeriod.Today -> today to today
            is StatsPeriod.Last7Days -> today.minusDays((DAYS_IN_7_DAYS - 1).toLong()) to today
            is StatsPeriod.Last30Days -> today.minusDays((DAYS_IN_30_DAYS - 1).toLong()) to today
            // Twelve whole month buckets ending with the current month. That is what the API returns
            // for the chart's `unit=month&quantity=12&date=<today>` request, and the window web and iOS
            // ask for explicitly (`start_date` = the 1st of the month eleven months back). Starting it
            // eleven months back *from today* instead would describe a window nobody fetches, and the
            // list cards — which do send their own start — would cover a different range from the chart.
            is StatsPeriod.Last12Months ->
                today.minusMonths((MONTHS_IN_12_MONTHS - 1).toLong()).withDayOfMonth(1) to today
            // The same shape one unit coarser: whole year buckets ending with the current one, so
            // "Last 3 years" is 2024, 2025 and 2026 charted side by side rather than three years
            // measured back from today. iOS builds its `last3Years` the same way, offset from the
            // end of the current calendar year.
            is StatsPeriod.Last3Years ->
                today.minusYears((YEARS_IN_3_YEARS - 1).toLong()).withDayOfYear(1) to today
            // Calendar-aligned windows run from the start of the current week/month/year up to today.
            is StatsPeriod.ThisWeek ->
                today.with(TemporalAdjusters.previousOrSame(firstDayOfWeek())) to today
            is StatsPeriod.ThisMonth -> today.withDayOfMonth(1) to today
            is StatsPeriod.ThisYear -> today.withDayOfYear(1) to today
            is StatsPeriod.Custom -> period.startDate to period.endDate
        }
    }

    private fun subtractFromDate(date: LocalDate, amount: Int, unit: DateUnit): LocalDate {
        return when (unit) {
            DateUnit.DAY -> date.minusDays(amount.toLong())
            DateUnit.MONTH -> date.minusMonths(amount.toLong())
            DateUnit.YEAR -> date.minusYears(amount.toLong())
        }
    }

    /**
     * The fixed-span presets' window shape. The calendar-aligned periods never reach here — they take
     * their unit and windows from the whole calendar period, in [calculateCalendarPeriodDates].
     */
    private fun getPeriodConfig(period: StatsPeriod): PeriodConfig = when (period) {
        is StatsPeriod.Last7Days -> PeriodConfig(DAYS_IN_7_DAYS, StatsUnit.DAY, DateUnit.DAY)
        is StatsPeriod.Last30Days -> PeriodConfig(DAYS_IN_30_DAYS, StatsUnit.DAY, DateUnit.DAY)
        is StatsPeriod.Last12Months -> PeriodConfig(MONTHS_IN_12_MONTHS, StatsUnit.MONTH, DateUnit.MONTH)
        is StatsPeriod.Last3Years -> PeriodConfig(YEARS_IN_3_YEARS, StatsUnit.YEAR, DateUnit.YEAR)
        else -> PeriodConfig(DAYS_IN_7_DAYS, StatsUnit.DAY, DateUnit.DAY) // Fallback to 7 days
    }

    /**
     * Calculates period dates for TODAY (hourly data). The hourly window ends at the day itself
     * ([formatApiEndDate] appends "23:00:00"), so the 24 buckets cover today's 00:00–23:00 and the
     * previous window covers yesterday's — matching the day-level totals shown in the bottom row.
     */
    private fun calculateTodayPeriodDates(interval: ChartInterval): PeriodDateRange {
        val today = today()
        val yesterday = today.minusDays(1)
        val unit = interval.unit ?: StatsUnit.HOUR
        return PeriodDateRange(
            currentStart = today,
            currentEnd = today,
            previousStart = yesterday,
            previousEnd = yesterday,
            currentQuantity = quantityFor(today, today, unit),
            previousQuantity = quantityFor(yesterday, yesterday, unit),
            unit = unit,
            currentDisplayDate = today,
            previousDisplayDate = yesterday
        )
    }

    private fun calculateCustomPeriodDates(
        startDate: LocalDate,
        endDate: LocalDate,
        interval: ChartInterval
    ): PeriodDateRange {
        val daysBetween = ChronoUnit.DAYS.between(startDate, endDate).toInt() + 1

        // A single day is hourly (like Today), and otherwise: daily up to a full month (31 days),
        // monthly up to two years, yearly beyond. Coarsening the chart to YEAR past two years (the
        // same rule the bottom-row totals use) keeps the chart and the bottom row on one unit, so the
        // header's Views and the bottom row's Views — and their visitor de-duplication — always agree
        // for long Custom ranges. A coarsened window also sends its own start to the API, so it still
        // covers the picked days and not whole buckets (see [apiStartDateOrNull]).
        //
        // An hourly window ends at the day itself ([formatApiEndDate] appends "23:00:00"), so its
        // buckets cover 00:00–23:00 of each day in the window.
        val unit = interval.unit
            ?: if (daysBetween == 1) StatsUnit.HOUR else unitFor(startDate, endDate)
        val (previousStart, previousEnd) = previousWindowMirror(startDate, endDate)

        // The display dates fall out of the defaults: a single-day window's end *is* its start, and
        // every other window shows its own end.
        return PeriodDateRange(
            currentStart = startDate,
            currentEnd = endDate,
            previousStart = previousStart,
            previousEnd = previousEnd,
            currentQuantity = quantityFor(startDate, endDate, unit),
            previousQuantity = quantityFor(previousStart, previousEnd, unit),
            unit = unit
        )
    }

    /**
     * Calculates the start and end dates for a given week.
     *
     * @param weeksAgo Number of weeks to go back (0 = current week, 1 = previous week)
     * @return Pair of (startDate, endDate) LocalDates representing the 7-day period
     */
    private fun calculateWeekDateRange(weeksAgo: Int): Pair<LocalDate, LocalDate> {
        val endDate = today().minusWeeks(weeksAgo.toLong())
        val startDate = endDate.plusDays(DAYS_BEFORE_END_DATE.toLong())
        return startDate to endDate
    }

    /**
     * Fetches most viewed items based on the selected data source and period.
     * Also fetches the previous period data to calculate change comparisons.
     *
     * @param siteId The WordPress.com site ID
     * @param period The stats period to fetch
     * @param dataSource The data source type (posts and pages or referrers)
     * @param forceRefresh Refetches instead of serving the cached result
     * @return Most viewed items with comparison data or error
     */
    suspend fun fetchMostViewed(
        siteId: Long,
        period: StatsPeriod,
        dataSource: MostViewedDataSource,
        forceRefresh: Boolean = false
    ): MostViewedResult = cached(
        key = cacheKey(StatsCacheBucket.MOST_VIEWED, siteId, period, variant = dataSource.name),
        forceRefresh = forceRefresh,
        isCacheable = { it is MostViewedResult.Success }
    ) { gate ->
        fetchMostViewedFromNetwork(siteId, period, dataSource, gate)
    }

    @Suppress("ReturnCount")
    private suspend fun fetchMostViewedFromNetwork(
        siteId: Long,
        period: StatsPeriod,
        dataSource: MostViewedDataSource,
        gate: CacheGate
    ): MostViewedResult = withContext(ioDispatcher) {
        val (currentDateRange, previousDateRange) = calculateComparisonDateRanges(period)

        when (dataSource) {
            MostViewedDataSource.POSTS_AND_PAGES -> {
                fetchTopPostsWithComparison(siteId, currentDateRange, previousDateRange, gate)
            }
            MostViewedDataSource.REFERRERS -> {
                fetchReferrersWithComparison(
                    siteId, currentDateRange, previousDateRange, REFERRERS_CARD_MAX, gate
                )
            }
        }
    }

    /**
     * Fetches the full referrer list (max = 0 = unlimited) for the referrers detail screen. Kept
     * separate from [fetchMostViewed] (which bounds the card to [REFERRERS_CARD_MAX]) so the detail
     * screen can show more entries than the card without inflating the card request.
     */
    suspend fun fetchReferrersDetail(
        siteId: Long,
        period: StatsPeriod,
        forceRefresh: Boolean = false
    ): MostViewedResult = cached(
        key = cacheKey(StatsCacheBucket.REFERRERS_DETAIL, siteId, period),
        forceRefresh = forceRefresh,
        isCacheable = { it is MostViewedResult.Success }
    ) { gate ->
        fetchReferrersDetailFromNetwork(siteId, period, gate)
    }

    private suspend fun fetchReferrersDetailFromNetwork(
        siteId: Long,
        period: StatsPeriod,
        gate: CacheGate
    ): MostViewedResult = withContext(ioDispatcher) {
        val (currentDateRange, previousDateRange) = calculateComparisonDateRanges(period)
        fetchReferrersWithComparison(
            siteId, currentDateRange, previousDateRange, REFERRERS_DETAIL_MAX, gate
        )
    }

    private suspend fun fetchTopPostsWithComparison(
        siteId: Long,
        currentDateRange: StatsDateRange,
        previousDateRange: StatsDateRange,
        gate: CacheGate
    ): MostViewedResult = coroutineScope {
        appLogWrapper.d(
            AppLog.T.STATS,
            "StatsRepository: fetchTopPostsWithComparison - siteId=$siteId, " +
                "currentDateRange=$currentDateRange, previousDateRange=$previousDateRange"
        )

        val currentDeferred = async { statsDataSource.fetchTopPostsAndPages(siteId, currentDateRange) }
        val previousDeferred = async { statsDataSource.fetchTopPostsAndPages(siteId, previousDateRange) }

        val currentResult = currentDeferred.await()
        val previousResult = previousDeferred.await()

        appLogWrapper.d(
            AppLog.T.STATS,
            "StatsRepository: fetchTopPostsWithComparison results - " +
                "currentResult=${currentResult::class.simpleName}, previousResult=${previousResult::class.simpleName}"
        )

        if (currentResult is TopPostsDataResult.Success) {
            val previousItemsMap = if (previousResult is TopPostsDataResult.Success) {
                previousResult.items.associateBy { it.id }
            } else {
                gate.markIncomplete()
                emptyMap()
            }

            val totalViews = currentResult.items.sumOf { it.views }
            val previousTotalViews = previousItemsMap.values.sumOf { it.views }
            val totalChange = totalViews - previousTotalViews
            val totalChangePercent = if (previousTotalViews > 0) {
                (totalChange.toDouble() / previousTotalViews.toDouble()) * PERCENTAGE_MULTIPLIER
            } else if (totalViews > 0) PERCENTAGE_MULTIPLIER else PERCENTAGE_NO_CHANGE

            MostViewedResult.Success(
                items = currentResult.items.mapIndexed { index, item ->
                    val previousViews = previousItemsMap[item.id]?.views ?: 0L
                    MostViewedItemData(
                        id = item.id,
                        title = item.title,
                        views = item.views,
                        previousViews = previousViews,
                        isFirst = index == 0,
                        url = item.url,
                        postType = item.postType
                    )
                },
                totalViews = totalViews,
                totalViewsChange = totalChange,
                totalViewsChangePercent = totalChangePercent
            )
        } else {
            val error = currentResult as TopPostsDataResult.Error
            appLogWrapper.e(
                AppLog.T.STATS,
                "Error fetching top posts: ${error.errorType}"
            )
            MostViewedResult.Error(error.errorType.name)
        }
    }

    @Suppress("LongParameterList")
    private suspend fun fetchReferrersWithComparison(
        siteId: Long,
        currentDateRange: StatsDateRange,
        previousDateRange: StatsDateRange,
        max: Int,
        gate: CacheGate
    ): MostViewedResult = coroutineScope {
        // The card requests REFERRERS_CARD_MAX items; the detail screen requests all of them by
        // passing max = 0 (the server treats 0 as "unlimited", vs. an unset max that defaults to 10).
        // Fetching all only when the detail screen opens keeps the card request small and avoids
        // passing a large list across the process boundary.
        val currentDeferred = async { statsDataSource.fetchReferrers(siteId, currentDateRange, max = max) }
        val previousDeferred = async { statsDataSource.fetchReferrers(siteId, previousDateRange, max = max) }

        val currentResult = currentDeferred.await()
        val previousResult = previousDeferred.await()

        if (currentResult is ReferrersDataResult.Success) {
            val previousItemsMap = if (previousResult is ReferrersDataResult.Success) {
                previousResult.items.associateBy { it.name }
            } else {
                gate.markIncomplete()
                emptyMap()
            }

            val totalViews = currentResult.items.sumOf { it.views }
            val previousTotalViews = previousItemsMap.values.sumOf { it.views }
            val totalChange = totalViews - previousTotalViews
            val totalChangePercent = if (previousTotalViews > 0) {
                (totalChange.toDouble() / previousTotalViews.toDouble()) * PERCENTAGE_MULTIPLIER
            } else if (totalViews > 0) PERCENTAGE_MULTIPLIER else PERCENTAGE_NO_CHANGE

            MostViewedResult.Success(
                items = currentResult.items.mapIndexed { index, item ->
                    val previousViews = previousItemsMap[item.name]?.views ?: 0L
                    MostViewedItemData(
                        id = item.name.hashCode().toLong(),
                        title = item.name,
                        views = item.views,
                        previousViews = previousViews,
                        isFirst = index == 0,
                        children = item.children.map { child ->
                            MostViewedChildData(
                                name = child.name,
                                url = child.url,
                                views = child.views,
                                iconUrl = child.iconUrl
                            )
                        },
                        url = item.url,
                        iconUrl = item.iconUrl
                    )
                },
                totalViews = totalViews,
                totalViewsChange = totalChange,
                totalViewsChangePercent = totalChangePercent
            )
        } else {
            val error = currentResult as ReferrersDataResult.Error
            appLogWrapper.e(
                AppLog.T.STATS,
                "Error fetching referrers: ${error.errorType}"
            )
            MostViewedResult.Error(error.errorType.name)
        }
    }

    /**
     * Calculates current and previous date ranges for comparison stats.
     * Used by multiple stats types (MostViewed, Countries, etc.)
     */
    private fun calculateCurrentDateRange(period: StatsPeriod): StatsDateRange {
        val today = today()
        val todayString = today.format(dateFormatter)
        return when (period) {
            is StatsPeriod.Today ->
                StatsDateRange.Preset(num = NUM_DAYS_TODAY, date = todayString)
            is StatsPeriod.Last7Days ->
                StatsDateRange.Preset(num = DAYS_IN_7_DAYS, date = todayString)
            is StatsPeriod.Last30Days ->
                StatsDateRange.Preset(num = DAYS_IN_30_DAYS, date = todayString)
            // The month- and year-bucketed presets send their window rather than a day count: they
            // are whole month or year buckets, which no `num` describes. See [currentPeriodWindow].
            is StatsPeriod.Last12Months,
            is StatsPeriod.Last3Years,
            is StatsPeriod.ThisWeek,
            is StatsPeriod.ThisMonth,
            is StatsPeriod.ThisYear -> {
                val (start, end) = currentPeriodWindow(period)
                StatsDateRange.Custom(
                    startDate = start.format(dateFormatter),
                    date = end.format(dateFormatter)
                )
            }
            is StatsPeriod.Custom ->
                StatsDateRange.Custom(
                    startDate = period.startDate.format(dateFormatter),
                    date = period.endDate.format(dateFormatter)
                )
        }
    }

    private fun calculateComparisonDateRanges(period: StatsPeriod): Pair<StatsDateRange, StatsDateRange> {
        val today = today()
        val todayString = today.format(dateFormatter)

        return when (period) {
            is StatsPeriod.Today -> {
                val yesterdayString = today.minusDays(NUM_DAYS_TODAY.toLong()).format(dateFormatter)
                StatsDateRange.Preset(num = NUM_DAYS_TODAY, date = todayString) to
                    StatsDateRange.Preset(num = NUM_DAYS_TODAY, date = yesterdayString)
            }
            is StatsPeriod.Last7Days -> {
                val previousEndString = today.minusDays(DAYS_IN_7_DAYS.toLong()).format(dateFormatter)
                StatsDateRange.Preset(num = DAYS_IN_7_DAYS, date = todayString) to
                    StatsDateRange.Preset(num = DAYS_IN_7_DAYS, date = previousEndString)
            }
            is StatsPeriod.Last30Days -> {
                val previousEndString = today.minusDays(DAYS_IN_30_DAYS.toLong()).format(dateFormatter)
                StatsDateRange.Preset(num = DAYS_IN_30_DAYS, date = todayString) to
                    StatsDateRange.Preset(num = DAYS_IN_30_DAYS, date = previousEndString)
            }
            // Whole month or year buckets, compared against the same window a whole span earlier —
            // the windows the chart fetches, derived from the chart's own rules ([currentPeriodWindow]
            // and [previousWindowForConfig]) so the two cannot drift apart. A rolling `num=365` would
            // put Last 12 Months on a window three weeks longer than the chart above it, and longer
            // than the one web and iOS report.
            is StatsPeriod.Last12Months,
            is StatsPeriod.Last3Years -> {
                val (start, end) = currentPeriodWindow(period)
                val (previousStart, previousEnd) =
                    previousWindowForConfig(start, end, getPeriodConfig(period))
                StatsDateRange.Custom(
                    startDate = start.format(dateFormatter),
                    date = end.format(dateFormatter)
                ) to StatsDateRange.Custom(
                    startDate = previousStart.format(dateFormatter),
                    date = previousEnd.format(dateFormatter)
                )
            }
            is StatsPeriod.ThisWeek,
            is StatsPeriod.ThisMonth,
            is StatsPeriod.ThisYear -> {
                // The whole preceding calendar week/month/year, the same window the Views card compares
                // against (see [calculateCalendarPeriodDates]). A same-length mirror of the elapsed days
                // would put this card on a different baseline from the chart above it — on a Wednesday,
                // Most Viewed would compare against last Thursday-to-Saturday while the chart compared
                // against the whole of last week.
                val (start, end) = currentPeriodWindow(period)
                val (previousStart, previousEnd) = previousCalendarWindow(start, calendarUnitOf(period))
                StatsDateRange.Custom(
                    startDate = start.format(dateFormatter),
                    date = end.format(dateFormatter)
                ) to StatsDateRange.Custom(
                    startDate = previousStart.format(dateFormatter),
                    date = previousEnd.format(dateFormatter)
                )
            }
            is StatsPeriod.Custom -> {
                val (previousStart, previousEnd) = previousWindowMirror(period.startDate, period.endDate)
                StatsDateRange.Custom(
                    startDate = period.startDate.format(dateFormatter),
                    date = period.endDate.format(dateFormatter)
                ) to StatsDateRange.Custom(
                    startDate = previousStart.format(dateFormatter),
                    date = previousEnd.format(dateFormatter)
                )
            }
        }
    }

    /**
     * Fetches country views stats for a specific site and period with comparison data.
     *
     * @param siteId The WordPress.com site ID
     * @param period The stats period to fetch
     * @param forceRefresh Refetches instead of serving the cached result
     * @return Country views data with comparison or error
     */
    suspend fun fetchCountryViews(
        siteId: Long,
        period: StatsPeriod,
        forceRefresh: Boolean = false
    ): CountryViewsResult = cached(
        key = cacheKey(StatsCacheBucket.COUNTRIES, siteId, period),
        forceRefresh = forceRefresh,
        isCacheable = { it is CountryViewsResult.Success }
    ) { gate ->
        fetchCountryViewsFromNetwork(siteId, period, gate)
    }

    private suspend fun fetchCountryViewsFromNetwork(
        siteId: Long,
        period: StatsPeriod,
        gate: CacheGate
    ): CountryViewsResult = withContext(ioDispatcher) {
        val (currentDateRange, previousDateRange) = calculateComparisonDateRanges(period)

        // Fetch both periods in parallel
        val (currentResult, previousResult) = coroutineScope {
            val currentDeferred = async { statsDataSource.fetchCountryViews(siteId, currentDateRange) }
            val previousDeferred = async { statsDataSource.fetchCountryViews(siteId, previousDateRange) }
            currentDeferred.await() to previousDeferred.await()
        }

        when (currentResult) {
            is CountryViewsDataResult.Success -> {
                val previousCountriesMap = if (previousResult is CountryViewsDataResult.Success) {
                    previousResult.data.countries.associateBy { it.countryCode }
                } else {
                    gate.markIncomplete()
                    emptyMap()
                }

                // Calculate totalViews from countries list (API summary.totalViews may be null/0)
                val totalViews = currentResult.data.countries.sumOf { it.views }
                val previousTotalViews = if (previousResult is CountryViewsDataResult.Success) {
                    previousResult.data.countries.sumOf { it.views }
                } else {
                    0L
                }
                val totalChange = totalViews - previousTotalViews
                val totalChangePercent = if (previousTotalViews > 0) {
                    (totalChange.toDouble() / previousTotalViews.toDouble()) * PERCENTAGE_MULTIPLIER
                } else if (totalViews > 0) PERCENTAGE_MULTIPLIER else PERCENTAGE_NO_CHANGE

                CountryViewsResult.Success(
                    countries = currentResult.data.countries.map { country ->
                        val previousViews = previousCountriesMap[country.countryCode]?.views ?: 0L
                        CountryViewItemData(
                            countryCode = country.countryCode,
                            countryName = country.countryName,
                            views = country.views,
                            flagIconUrl = country.flagIconUrl,
                            previousViews = previousViews
                        )
                    },
                    totalViews = totalViews,
                    otherViews = currentResult.data.otherViews,
                    totalViewsChange = totalChange,
                    totalViewsChangePercent = totalChangePercent
                )
            }
            is CountryViewsDataResult.Error -> {
                appLogWrapper.e(
                    AppLog.T.STATS,
                    "Error fetching country views: " +
                        "${currentResult.errorType}"
                )
                CountryViewsResult.Error(
                    currentResult.errorType.messageResId,
                    currentResult.errorType == StatsErrorType.AUTH_ERROR,
                    currentResult.errorType == StatsErrorType.PLAN_GATED
                )
            }
        }
    }

    /**
     * Fetches region views stats for a specific site and period with comparison data.
     *
     * @param siteId The WordPress.com site ID
     * @param period The stats period to fetch
     * @param forceRefresh Refetches instead of serving the cached result
     * @return Region views data with comparison or error
     */
    suspend fun fetchRegionViews(
        siteId: Long,
        period: StatsPeriod,
        forceRefresh: Boolean = false
    ): RegionViewsResult = cached(
        key = cacheKey(StatsCacheBucket.REGIONS, siteId, period),
        forceRefresh = forceRefresh,
        isCacheable = { it is RegionViewsResult.Success }
    ) { gate ->
        fetchRegionViewsFromNetwork(siteId, period, gate)
    }

    private suspend fun fetchRegionViewsFromNetwork(
        siteId: Long,
        period: StatsPeriod,
        gate: CacheGate
    ): RegionViewsResult = withContext(ioDispatcher) {
        val (currentDateRange, previousDateRange) =
            calculateComparisonDateRanges(period)

        val (currentResult, previousResult) = coroutineScope {
            val currentDeferred = async {
                statsDataSource.fetchRegionViews(siteId, currentDateRange)
            }
            val previousDeferred = async {
                statsDataSource.fetchRegionViews(siteId, previousDateRange)
            }
            currentDeferred.await() to previousDeferred.await()
        }

        when (currentResult) {
            is RegionViewsDataResult.Success -> {
                buildRegionViewsSuccess(currentResult, previousResult, gate)
            }
            is RegionViewsDataResult.Error -> {
                appLogWrapper.e(
                    AppLog.T.STATS,
                    "Error fetching region views: " +
                        "${currentResult.errorType}"
                )
                RegionViewsResult.Error(
                    currentResult.errorType.messageResId,
                    currentResult.errorType == StatsErrorType.AUTH_ERROR,
                    currentResult.errorType == StatsErrorType.PLAN_GATED
                )
            }
        }
    }

    private fun buildRegionViewsSuccess(
        currentResult: RegionViewsDataResult.Success,
        previousResult: RegionViewsDataResult,
        gate: CacheGate
    ): RegionViewsResult {
        val previousMap =
            if (previousResult is RegionViewsDataResult.Success) {
                previousResult.data.regions.associateBy { it.location }
            } else {
                gate.markIncomplete()
                emptyMap()
            }

        val totalViews = currentResult.data.regions.sumOf { it.views }
        val previousTotalViews =
            if (previousResult is RegionViewsDataResult.Success) {
                previousResult.data.regions.sumOf { it.views }
            } else {
                0L
            }
        val totalChange = totalViews - previousTotalViews
        val totalChangePercent = calculateChangePercent(
            totalViews, previousTotalViews, totalChange
        )

        return RegionViewsResult.Success(
            regions = currentResult.data.regions.map { region ->
                val prev = previousMap[region.location]?.views ?: 0L
                RegionViewItemData(
                    location = region.location,
                    countryCode = region.countryCode,
                    views = region.views,
                    flagIconUrl = region.flagIconUrl,
                    previousViews = prev
                )
            },
            totalViews = totalViews,
            otherViews = currentResult.data.otherViews,
            totalViewsChange = totalChange,
            totalViewsChangePercent = totalChangePercent
        )
    }

    /**
     * Fetches city views stats for a specific site and period with comparison data.
     *
     * @param siteId The WordPress.com site ID
     * @param period The stats period to fetch
     * @param forceRefresh Refetches instead of serving the cached result
     * @return City views data with comparison or error
     */
    suspend fun fetchCityViews(
        siteId: Long,
        period: StatsPeriod,
        forceRefresh: Boolean = false
    ): CityViewsResult = cached(
        key = cacheKey(StatsCacheBucket.CITIES, siteId, period),
        forceRefresh = forceRefresh,
        isCacheable = { it is CityViewsResult.Success }
    ) { gate ->
        fetchCityViewsFromNetwork(siteId, period, gate)
    }

    private suspend fun fetchCityViewsFromNetwork(
        siteId: Long,
        period: StatsPeriod,
        gate: CacheGate
    ): CityViewsResult = withContext(ioDispatcher) {
        val (currentDateRange, previousDateRange) =
            calculateComparisonDateRanges(period)

        val (currentResult, previousResult) = coroutineScope {
            val currentDeferred = async {
                statsDataSource.fetchCityViews(siteId, currentDateRange)
            }
            val previousDeferred = async {
                statsDataSource.fetchCityViews(siteId, previousDateRange)
            }
            currentDeferred.await() to previousDeferred.await()
        }

        when (currentResult) {
            is CityViewsDataResult.Success -> {
                buildCityViewsSuccess(currentResult, previousResult, gate)
            }
            is CityViewsDataResult.Error -> {
                appLogWrapper.e(
                    AppLog.T.STATS,
                    "Error fetching city views: " +
                        "${currentResult.errorType}"
                )
                CityViewsResult.Error(
                    currentResult.errorType.messageResId,
                    currentResult.errorType == StatsErrorType.AUTH_ERROR,
                    currentResult.errorType == StatsErrorType.PLAN_GATED
                )
            }
        }
    }

    private fun buildCityViewsSuccess(
        currentResult: CityViewsDataResult.Success,
        previousResult: CityViewsDataResult,
        gate: CacheGate
    ): CityViewsResult {
        val previousMap =
            if (previousResult is CityViewsDataResult.Success) {
                previousResult.data.cities.associateBy { it.location }
            } else {
                gate.markIncomplete()
                emptyMap()
            }

        val totalViews = currentResult.data.cities.sumOf { it.views }
        val previousTotalViews =
            if (previousResult is CityViewsDataResult.Success) {
                previousResult.data.cities.sumOf { it.views }
            } else {
                0L
            }
        val totalChange = totalViews - previousTotalViews
        val totalChangePercent = calculateChangePercent(
            totalViews, previousTotalViews, totalChange
        )

        return CityViewsResult.Success(
            cities = currentResult.data.cities.map { city ->
                val prev = previousMap[city.location]?.views ?: 0L
                CityViewItemData(
                    location = city.location,
                    countryCode = city.countryCode,
                    views = city.views,
                    latitude = city.latitude,
                    longitude = city.longitude,
                    flagIconUrl = city.flagIconUrl,
                    previousViews = prev
                )
            },
            totalViews = totalViews,
            otherViews = currentResult.data.otherViews,
            totalViewsChange = totalChange,
            totalViewsChangePercent = totalChangePercent
        )
    }

    /**
     * Fetches top authors stats for a specific site and period with comparison data.
     *
     * @param siteId The WordPress.com site ID
     * @param period The stats period to fetch
     * @param forceRefresh Refetches instead of serving the cached result
     * @return Top authors data with comparison or error
     */
    suspend fun fetchTopAuthors(
        siteId: Long,
        period: StatsPeriod,
        forceRefresh: Boolean = false
    ): TopAuthorsResult = cached(
        key = cacheKey(StatsCacheBucket.AUTHORS, siteId, period),
        forceRefresh = forceRefresh,
        isCacheable = { it is TopAuthorsResult.Success }
    ) { gate ->
        fetchTopAuthorsFromNetwork(siteId, period, gate)
    }

    private suspend fun fetchTopAuthorsFromNetwork(
        siteId: Long,
        period: StatsPeriod,
        gate: CacheGate
    ): TopAuthorsResult = withContext(ioDispatcher) {
        val (currentDateRange, previousDateRange) = calculateComparisonDateRanges(period)

        // Fetch both periods in parallel
        val (currentResult, previousResult) = coroutineScope {
            val currentDeferred = async { statsDataSource.fetchTopAuthors(siteId, currentDateRange, max = 0) }
            val previousDeferred = async { statsDataSource.fetchTopAuthors(siteId, previousDateRange, max = 0) }
            currentDeferred.await() to previousDeferred.await()
        }

        when (currentResult) {
            is TopAuthorsDataResult.Success -> {
                val previousAuthorsMap = if (previousResult is TopAuthorsDataResult.Success) {
                    previousResult.data.authors.associateBy { it.name }
                } else {
                    gate.markIncomplete()
                    emptyMap()
                }

                val totalViews = currentResult.data.authors.sumOf { it.views }
                val previousTotalViews = if (previousResult is TopAuthorsDataResult.Success) {
                    previousResult.data.authors.sumOf { it.views }
                } else {
                    0L
                }
                val totalChange = totalViews - previousTotalViews
                val totalChangePercent = if (previousTotalViews > 0) {
                    (totalChange.toDouble() / previousTotalViews.toDouble()) * PERCENTAGE_MULTIPLIER
                } else if (totalViews > 0) PERCENTAGE_MULTIPLIER else PERCENTAGE_NO_CHANGE

                TopAuthorsResult.Success(
                    authors = currentResult.data.authors.map { author ->
                        author.toTopAuthorItemData(
                            previousViews = previousAuthorsMap[author.name]?.views ?: 0L
                        )
                    },
                    totalViews = totalViews,
                    totalViewsChange = totalChange,
                    totalViewsChangePercent = totalChangePercent
                )
            }
            is TopAuthorsDataResult.Error -> {
                appLogWrapper.e(
                    AppLog.T.STATS,
                    "Error fetching top authors: " +
                        "${currentResult.errorType}"
                )
                TopAuthorsResult.Error(
                    currentResult.errorType.messageResId,
                    currentResult.errorType == StatsErrorType.AUTH_ERROR
                )
            }
        }
    }

    /**
     * Maps one author of the current period to the repository's item, pairing it with that
     * author's views in the previous period. The previous period is only fetched to compare
     * totals, so the posts listed under an author are the current period's.
     */
    private fun TopAuthorItem.toTopAuthorItemData(previousViews: Long) = TopAuthorItemData(
        name = name,
        avatarUrl = avatarUrl,
        views = views,
        previousViews = previousViews,
        posts = posts.map { TopAuthorPostData(id = it.id, title = it.title, views = it.views) }
    )

    suspend fun fetchClicks(
        siteId: Long,
        period: StatsPeriod,
        forceRefresh: Boolean = false
    ): ClicksResult = cached(
        key = cacheKey(StatsCacheBucket.CLICKS, siteId, period),
        forceRefresh = forceRefresh,
        isCacheable = { it is ClicksResult.Success }
    ) { gate ->
        fetchClicksFromNetwork(siteId, period, gate)
    }

    private suspend fun fetchClicksFromNetwork(
        siteId: Long,
        period: StatsPeriod,
        gate: CacheGate
    ): ClicksResult = fetchWithComparison(
        period = period,
        fetch = { dateRange ->
            when (val r = statsDataSource.fetchClicks(
                siteId, dateRange, max = 0
            )) {
                is ClicksDataResult.Success ->
                    DataSourceResult.Success(r.items)
                is ClicksDataResult.Error ->
                    DataSourceResult.Error(r.errorType)
            }
        },
        keyOf = { it.name },
        metricOf = { it.clicks },
        mapItem = { item, prev ->
            ClickItemData(
                name = item.name,
                clicks = item.clicks,
                previousClicks = prev,
                url = item.url,
                children = item.children.map { child ->
                    MostViewedChildData(
                        name = child.name,
                        url = child.url,
                        views = child.clicks
                    )
                },
                iconUrl = item.iconUrl
            )
        },
        buildSuccess = { items, total, change, pct ->
            ClicksResult.Success(
                items, total, change, pct
            )
        },
        buildError = { resId, isAuth, isNotAvailable ->
            ClicksResult.Error(resId, isAuth, isNotAvailable)
        },
        logLabel = "clicks",
        gate = gate
    )

    suspend fun fetchArchives(
        siteId: Long,
        period: StatsPeriod,
        forceRefresh: Boolean = false
    ): ArchivesResult = cached(
        key = cacheKey(StatsCacheBucket.ARCHIVES, siteId, period),
        forceRefresh = forceRefresh,
        isCacheable = { it is ArchivesResult.Success }
    ) { gate ->
        fetchArchivesFromNetwork(siteId, period, ARCHIVES_CARD_MAX, gate)
    }

    /**
     * Fetches every archive entry (max = 0 = unlimited) for the archives detail screen. Kept
     * separate from [fetchArchives] (which bounds the card to [ARCHIVES_CARD_MAX]) so the detail
     * screen can show more entries than the card without inflating the card request, and cached
     * under its own bucket so the two responses cannot overwrite each other.
     */
    suspend fun fetchArchivesDetail(
        siteId: Long,
        period: StatsPeriod,
        forceRefresh: Boolean = false
    ): ArchivesResult = cached(
        key = cacheKey(StatsCacheBucket.ARCHIVES_DETAIL, siteId, period),
        forceRefresh = forceRefresh,
        isCacheable = { it is ArchivesResult.Success }
    ) { gate ->
        fetchArchivesFromNetwork(siteId, period, ARCHIVES_DETAIL_MAX, gate)
    }

    private suspend fun fetchArchivesFromNetwork(
        siteId: Long,
        period: StatsPeriod,
        max: Int,
        gate: CacheGate
    ): ArchivesResult = fetchWithComparison(
        period = period,
        fetch = { dateRange ->
            when (val r = statsDataSource.fetchArchives(
                siteId, dateRange, max
            )) {
                is ArchivesDataResult.Success ->
                    DataSourceResult.Success(r.sections)
                is ArchivesDataResult.Error ->
                    DataSourceResult.Error(r.errorType)
            }
        },
        keyOf = ArchiveSectionDataItem::key,
        metricOf = ArchiveSectionDataItem::views,
        mapItem = { section, prev ->
            ArchiveSectionItemData(
                key = section.key,
                views = section.views,
                previousViews = prev,
                entries = section.entries.map { entry -> entry.toChildData() }
            )
        },
        buildSuccess = { sections, total, change, pct ->
            // Unlike every other top list, this one arrives as a map of groups rather than a
            // ranked array, so the order has to be imposed here.
            ArchivesResult.Success(
                sections.sortedByDescending { it.views },
                total, change, pct
            )
        },
        buildError = { resId, isAuth, isNotAvailable ->
            ArchivesResult.Error(resId, isAuth, isNotAvailable)
        },
        logLabel = "archives",
        gate = gate
    )

    /**
     * Maps an archive entry and, for the "Taxonomies" group, the terms nested under it. Only that
     * group is more than one level deep; see [ArchiveEntryDataItem].
     */
    private fun ArchiveEntryDataItem.toChildData(): MostViewedChildData = MostViewedChildData(
        name = value,
        url = href,
        views = views,
        children = children.map { child -> child.toChildData() }
    )

    suspend fun fetchSearchTerms(
        siteId: Long,
        period: StatsPeriod,
        forceRefresh: Boolean = false
    ): SearchTermsResult = cached(
        key = cacheKey(StatsCacheBucket.SEARCH_TERMS, siteId, period),
        forceRefresh = forceRefresh,
        isCacheable = { it is SearchTermsResult.Success }
    ) { gate ->
        fetchSearchTermsFromNetwork(siteId, period, gate)
    }

    private suspend fun fetchSearchTermsFromNetwork(
        siteId: Long,
        period: StatsPeriod,
        gate: CacheGate
    ): SearchTermsResult = fetchWithComparison(
        period = period,
        fetch = { dateRange ->
            when (val r = statsDataSource.fetchSearchTerms(
                siteId, dateRange, max = 0
            )) {
                is SearchTermsDataResult.Success ->
                    DataSourceResult.Success(r.items)
                is SearchTermsDataResult.Error ->
                    DataSourceResult.Error(r.errorType)
            }
        },
        keyOf = { it.name },
        metricOf = { it.views },
        mapItem = { item, prev ->
            SearchTermItemData(item.name, item.views, prev)
        },
        buildSuccess = { items, total, change, pct ->
            SearchTermsResult.Success(
                items, total, change, pct
            )
        },
        buildError = { resId, isAuth, isNotAvailable ->
            SearchTermsResult.Error(resId, isAuth, isNotAvailable)
        },
        logLabel = "search terms",
        gate = gate
    )

    suspend fun fetchVideoPlays(
        siteId: Long,
        period: StatsPeriod,
        forceRefresh: Boolean = false
    ): VideoPlaysResult = cached(
        key = cacheKey(StatsCacheBucket.VIDEO_PLAYS, siteId, period),
        forceRefresh = forceRefresh,
        isCacheable = { it is VideoPlaysResult.Success }
    ) { gate ->
        fetchVideoPlaysFromNetwork(siteId, period, gate)
    }

    private suspend fun fetchVideoPlaysFromNetwork(
        siteId: Long,
        period: StatsPeriod,
        gate: CacheGate
    ): VideoPlaysResult = fetchWithComparison(
        period = period,
        fetch = { dateRange ->
            when (val r = statsDataSource.fetchVideoPlays(
                siteId, dateRange, max = 0
            )) {
                is VideoPlaysDataResult.Success ->
                    DataSourceResult.Success(r.items)
                is VideoPlaysDataResult.Error ->
                    DataSourceResult.Error(r.errorType)
            }
        },
        keyOf = { it.title },
        metricOf = { it.views },
        mapItem = { item, prev ->
            VideoPlayItemData(item.title, item.views, prev)
        },
        buildSuccess = { items, total, change, pct ->
            VideoPlaysResult.Success(
                items, total, change, pct
            )
        },
        buildError = { resId, isAuth, isNotAvailable ->
            VideoPlaysResult.Error(resId, isAuth, isNotAvailable)
        },
        logLabel = "video plays",
        gate = gate
    )

    suspend fun fetchFileDownloads(
        siteId: Long,
        period: StatsPeriod,
        forceRefresh: Boolean = false
    ): FileDownloadsResult = cached(
        key = cacheKey(StatsCacheBucket.FILE_DOWNLOADS, siteId, period),
        forceRefresh = forceRefresh,
        isCacheable = { it is FileDownloadsResult.Success }
    ) { gate ->
        fetchFileDownloadsFromNetwork(siteId, period, gate)
    }

    private suspend fun fetchFileDownloadsFromNetwork(
        siteId: Long,
        period: StatsPeriod,
        gate: CacheGate
    ): FileDownloadsResult = fetchWithComparison(
        period = period,
        fetch = { dateRange ->
            when (val r = statsDataSource.fetchFileDownloads(
                siteId, dateRange, max = 0
            )) {
                is FileDownloadsDataResult.Success ->
                    DataSourceResult.Success(r.items)
                is FileDownloadsDataResult.Error ->
                    DataSourceResult.Error(r.errorType)
            }
        },
        keyOf = { it.name },
        metricOf = { it.downloads },
        mapItem = { item, prev ->
            FileDownloadItemData(
                item.name, item.downloads, prev
            )
        },
        buildSuccess = { items, total, change, pct ->
            FileDownloadsResult.Success(
                items, total, change, pct
            )
        },
        buildError = { resId, isAuth, isNotAvailable ->
            FileDownloadsResult.Error(resId, isAuth, isNotAvailable)
        },
        logLabel = "file downloads",
        gate = gate
    )

    /**
     * Fetches device screen size stats for a specific site and period.
     */
    suspend fun fetchDevicesScreensize(
        siteId: Long,
        period: StatsPeriod,
        forceRefresh: Boolean = false
    ): DevicesResult = cached(
        key = cacheKey(StatsCacheBucket.DEVICES_SCREENSIZE, siteId, period),
        forceRefresh = forceRefresh,
        isCacheable = { it is DevicesResult.Success }
    ) {
        fetchDevicesScreensizeFromNetwork(siteId, period)
    }

    private suspend fun fetchDevicesScreensizeFromNetwork(
        siteId: Long,
        period: StatsPeriod
    ): DevicesResult = withContext(ioDispatcher) {
        val dateRange = calculateCurrentDateRange(period)
        fetchDevicesData { statsDataSource.fetchDevicesScreensize(siteId, dateRange) }
    }

    /**
     * Fetches device browser stats for a specific site and period.
     */
    suspend fun fetchDevicesBrowser(
        siteId: Long,
        period: StatsPeriod,
        forceRefresh: Boolean = false
    ): DevicesResult = cached(
        key = cacheKey(StatsCacheBucket.DEVICES_BROWSER, siteId, period),
        forceRefresh = forceRefresh,
        isCacheable = { it is DevicesResult.Success }
    ) {
        fetchDevicesBrowserFromNetwork(siteId, period)
    }

    private suspend fun fetchDevicesBrowserFromNetwork(
        siteId: Long,
        period: StatsPeriod
    ): DevicesResult = withContext(ioDispatcher) {
        val dateRange = calculateCurrentDateRange(period)
        fetchDevicesData { statsDataSource.fetchDevicesBrowser(siteId, dateRange) }
    }

    /**
     * Fetches device platform stats for a specific site and period.
     */
    suspend fun fetchDevicesPlatform(
        siteId: Long,
        period: StatsPeriod,
        forceRefresh: Boolean = false
    ): DevicesResult = cached(
        key = cacheKey(StatsCacheBucket.DEVICES_PLATFORM, siteId, period),
        forceRefresh = forceRefresh,
        isCacheable = { it is DevicesResult.Success }
    ) {
        fetchDevicesPlatformFromNetwork(siteId, period)
    }

    private suspend fun fetchDevicesPlatformFromNetwork(
        siteId: Long,
        period: StatsPeriod
    ): DevicesResult = withContext(ioDispatcher) {
        val dateRange = calculateCurrentDateRange(period)
        fetchDevicesData { statsDataSource.fetchDevicesPlatform(siteId, dateRange) }
    }

    private suspend fun fetchDevicesData(
        fetch: suspend () -> DevicesDataResult
    ): DevicesResult {
        return when (val result = fetch()) {
            is DevicesDataResult.Success -> {
                val items = result.data.items
                    .map { (name, views) ->
                        DeviceItemData(
                            name = name,
                            views = views
                        )
                    }
                    .sortedByDescending { it.views }
                DevicesResult.Success(items = items)
            }
            is DevicesDataResult.Error -> {
                appLogWrapper.e(
                    AppLog.T.STATS,
                    "Error fetching devices: ${result.errorType}"
                )
                DevicesResult.Error(
                    result.errorType.messageResId,
                    result.errorType == StatsErrorType.AUTH_ERROR,
                    result.errorType == StatsErrorType.PLAN_GATED
                )
            }
        }
    }

    /**
     * Fetches UTM stats for a specific site and period.
     */
    suspend fun fetchUtm(
        siteId: Long,
        keys: List<String>,
        period: StatsPeriod,
        forceRefresh: Boolean = false
    ): UtmResult = cached(
        key = cacheKey(StatsCacheBucket.UTM, siteId, period, variant = utmVariant(keys)),
        forceRefresh = forceRefresh,
        isCacheable = { it is UtmResult.Success }
    ) {
        fetchUtmFromNetwork(siteId, keys, period)
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun fetchUtmFromNetwork(
        siteId: Long,
        keys: List<String>,
        period: StatsPeriod
    ): UtmResult = withContext(ioDispatcher) {
        val curRange =
            calculateCurrentDateRange(period)
        val curResult = statsDataSource.fetchUtm(
            siteId, keys,
            curRange.dateString(),
            curRange.daysCount()
        )
        when (curResult) {
            is UtmDataResult.Success -> {
                val curValues =
                    curResult.data.topUtmValues
                val total = curValues.values.sum()
                UtmResult.Success(
                    items = curValues.entries
                        .sortedByDescending {
                            it.value
                        }
                        .map { (name, views) ->
                            val posts = curResult
                                .data.topPosts[name]
                                .orEmpty()
                            UtmItemData(
                                name = name,
                                views = views,
                                topPosts = posts.map {
                                    UtmPostItemData(
                                        it.title,
                                        it.views
                                    )
                                }
                            )
                        },
                    totalViews = total
                )
            }
            is UtmDataResult.Error -> {
                appLogWrapper.e(
                    AppLog.T.STATS,
                    "Error fetching UTM: " +
                        "${curResult.errorType}"
                )
                UtmResult.Error(
                    curResult.errorType.messageResId,
                    curResult.errorType ==
                        StatsErrorType.AUTH_ERROR,
                    curResult.errorType ==
                        StatsErrorType.PLAN_GATED
                )
            }
        }
    }

    private fun StatsDateRange.dateString(): String =
        when (this) {
            is StatsDateRange.Preset -> date
            is StatsDateRange.Custom -> date
        }

    private fun StatsDateRange.daysCount(): Int =
        when (this) {
            is StatsDateRange.Preset -> num
            is StatsDateRange.Custom -> {
                val start = LocalDate.parse(
                    startDate, dateFormatter
                )
                val end = LocalDate.parse(
                    date, dateFormatter
                )
                ChronoUnit.DAYS.between(start, end)
                    .toInt()
                    .coerceAtLeast(1)
            }
        }

    private fun calculateChangePercent(
        totalViews: Long,
        previousTotalViews: Long,
        totalChange: Long
    ): Double = if (previousTotalViews > 0) {
        (totalChange.toDouble() / previousTotalViews.toDouble()) *
            PERCENTAGE_MULTIPLIER
    } else if (totalViews > 0) {
        PERCENTAGE_MULTIPLIER
    } else {
        PERCENTAGE_NO_CHANGE
    }

    /**
     * Generic helper that encapsulates the parallel
     * fetch-with-comparison pattern used by multiple stats
     * endpoints. Fetches current and previous period data in
     * parallel, builds a lookup map for comparison, and
     * delegates result construction to the caller via lambdas.
     */
    @Suppress("LongParameterList")
    private suspend fun <Raw, Output, R> fetchWithComparison(
        period: StatsPeriod,
        fetch: suspend (StatsDateRange) -> DataSourceResult<Raw>,
        keyOf: (Raw) -> String,
        metricOf: (Raw) -> Long,
        mapItem: (Raw, Long) -> Output,
        buildSuccess: (List<Output>, Long, Long, Double) -> R,
        buildError: (Int, Boolean, Boolean) -> R,
        logLabel: String,
        gate: CacheGate
    ): R = withContext(ioDispatcher) {
        val (curRange, prevRange) =
            calculateComparisonDateRanges(period)

        val (curResult, prevResult) = coroutineScope {
            val c = async { fetch(curRange) }
            val p = async { fetch(prevRange) }
            c.await() to p.await()
        }

        when (curResult) {
            is DataSourceResult.Success -> {
                val prevMap =
                    if (prevResult is DataSourceResult.Success) {
                        prevResult.items.associateBy(keyOf)
                    } else {
                        gate.markIncomplete()
                        emptyMap()
                    }
                val total = curResult.items.sumOf(metricOf)
                val prevTotal = prevMap.values.sumOf(metricOf)
                val change = total - prevTotal
                val changePct = calculateChangePercent(
                    total, prevTotal, change
                )
                buildSuccess(
                    curResult.items.map { item ->
                        val prev = prevMap[keyOf(item)]
                            ?.let(metricOf) ?: 0L
                        mapItem(item, prev)
                    },
                    total, change, changePct
                )
            }
            is DataSourceResult.Error -> {
                appLogWrapper.e(
                    AppLog.T.STATS,
                    "Error fetching $logLabel: " +
                        "${curResult.errorType}"
                )
                buildError(
                    curResult.errorType.messageResId,
                    curResult.errorType ==
                        StatsErrorType.AUTH_ERROR,
                    curResult.errorType ==
                        StatsErrorType.NOT_AVAILABLE
                )
            }
        }
    }

    suspend fun fetchInsights(
        siteId: Long
    ): InsightsResult = withContext(ioDispatcher) {
        val result = statsDataSource.fetchStatsInsights(
            siteId = siteId
        )
        when (result) {
            is StatsInsightsDataResult.Success ->
                InsightsResult.Success(
                    data = result.data
                )
            is StatsInsightsDataResult.Error -> {
                appLogWrapper.e(
                    AppLog.T.STATS,
                    "Error fetching insights: " +
                        "${result.errorType}"
                )
                InsightsResult.Error(
                    result.errorType.name
                )
            }
        }
    }

    suspend fun fetchStatsSummary(
        siteId: Long
    ): StatsSummaryResult = withContext(ioDispatcher) {
        val result =
            statsDataSource.fetchStatsSummary(
                siteId = siteId
            )
        when (result) {
            is StatsSummaryDataResult.Success ->
                StatsSummaryResult.Success(
                    data = result.data
                )
            is StatsSummaryDataResult.Error -> {
                appLogWrapper.e(
                    AppLog.T.STATS,
                    "Error fetching stats " +
                        "summary: " +
                        "${result.errorType}"
                )
                StatsSummaryResult.Error(
                    result.errorType.name
                )
            }
        }
    }

    suspend fun fetchTags(
        siteId: Long,
        max: Int = DEFAULT_TAGS_MAX
    ): TagsResult = withContext(ioDispatcher) {
        val result = statsDataSource.fetchStatsTags(
            siteId = siteId,
            max = max
        )
        when (result) {
            is StatsTagsDataResult.Success ->
                TagsResult.Success(
                    data = result.data
                )
            is StatsTagsDataResult.Error -> {
                appLogWrapper.e(
                    AppLog.T.STATS,
                    "Error fetching tags: " +
                        "${result.errorType}"
                )
                TagsResult.Error(
                    result.errorType.name
                )
            }
        }
    }

    /**
     * Fetches view stats for a single post, or for the site's home page when [postId] is 0.
     */
    suspend fun fetchPostViews(
        siteId: Long,
        postId: Long
    ): PostViewsResult = withContext(ioDispatcher) {
        val result = statsDataSource.fetchPostViews(
            siteId = siteId,
            postId = postId
        )
        when (result) {
            is PostViewsDataResult.Success ->
                PostViewsResult.Success(
                    data = result.data
                )
            is PostViewsDataResult.Error -> {
                appLogWrapper.e(
                    AppLog.T.STATS,
                    "Error fetching post views: " +
                        "${result.errorType}"
                )
                PostViewsResult.Error(
                    result.errorType.name
                )
            }
        }
    }

    /**
     * Fetches how the newsletter email for a single post performed.
     */
    suspend fun fetchPostEmailStats(
        siteId: Long,
        postId: Long
    ): PostEmailStatsResult = withContext(ioDispatcher) {
        val result = statsDataSource.fetchPostEmailStats(
            siteId = siteId,
            postId = postId
        )
        when (result) {
            is PostEmailStatsDataResult.Success ->
                PostEmailStatsResult.Success(
                    data = result.data
                )
            is PostEmailStatsDataResult.Error -> {
                appLogWrapper.e(
                    AppLog.T.STATS,
                    "Error fetching post email stats: " +
                        "${result.errorType}"
                )
                PostEmailStatsResult.Error(
                    result.errorType.name
                )
            }
        }
    }

    /**
     * Fetches all-time subscriber counts: current, 30d ago,
     * 60d ago, 90d ago. Makes 4 parallel API calls.
     */
    @Suppress("MagicNumber")
    suspend fun fetchSubscribersAllTime(
        siteId: Long
    ): SubscribersAllTimeResult = withContext(ioDispatcher) {
        val results = fetchAllTimeResults(siteId)

        val firstError = results.filterIsInstance<
            StatsSubscribersDataResult.Error>().firstOrNull()
        if (firstError != null) {
            return@withContext SubscribersAllTimeResult.Error(
                messageResId =
                    firstError.errorType.messageResId,
                isAuthError = firstError.errorType ==
                    StatsErrorType.AUTH_ERROR
            )
        }

        val current = results[0]
        val d30 = results[1]
        val d60 = results[2]
        val d90 = results[3]
        SubscribersAllTimeResult.Success(
            currentCount = extractSubscriberCount(current),
            count30DaysAgo = extractSubscriberCount(d30),
            count60DaysAgo = extractSubscriberCount(d60),
            count90DaysAgo = extractSubscriberCount(d90)
        )
    }

    @Suppress("MagicNumber")
    private suspend fun fetchAllTimeResults(
        siteId: Long
    ): List<StatsSubscribersDataResult> {
        val today = today()
        val dateFormat =
            java.time.format.DateTimeFormatter
                .ISO_LOCAL_DATE
        val dates = listOf(0L, 30L, 60L, 90L).map {
            today.minusDays(it).format(dateFormat)
        }
        return coroutineScope {
            dates.map { date ->
                async {
                    statsDataSource.fetchStatsSubscribers(
                        siteId,
                        quantity = 1,
                        date = date
                    )
                }
            }.map { it.await() }
        }
    }

    private fun extractSubscriberCount(
        result: StatsSubscribersDataResult
    ): Long {
        val data = (result as?
            StatsSubscribersDataResult.Success)?.data
            ?: return 0L
        return data.subscribersData
            .firstOrNull()?.count ?: 0L
    }

    /**
     * Fetches subscriber graph data for a given time unit.
     */
    @Suppress("TooGenericExceptionCaught")
    suspend fun fetchSubscribersGraph(
        siteId: Long,
        unit: String,
        quantity: Int,
        date: String
    ): SubscribersGraphResult = withContext(ioDispatcher) {
        try {
            when (
                val result = statsDataSource
                    .fetchStatsSubscribers(
                        siteId,
                        quantity = quantity,
                        unit = unit,
                        date = date
                    )
            ) {
                is StatsSubscribersDataResult.Success -> {
                    SubscribersGraphResult.Success(
                        dataPoints =
                            result.data.subscribersData.map {
                                SubscribersGraphDataPoint(
                                    date = it.date,
                                    count = it.count
                                )
                            }
                    )
                }
                is StatsSubscribersDataResult.Error -> {
                    SubscribersGraphResult.Error(
                        messageResId =
                            result.errorType.messageResId,
                        isAuthError = result.errorType ==
                            StatsErrorType.AUTH_ERROR
                    )
                }
            }
        } catch (e: Exception) {
            AppLog.e(
                AppLog.T.STATS,
                "Error fetching subscribers graph",
                e
            )
            SubscribersGraphResult.Error(
                messageResId = R.string.stats_error_api
            )
        }
    }

    /**
     * Fetches a list of subscribers for the given site.
     */
    @Suppress("TooGenericExceptionCaught")
    suspend fun fetchSubscribersList(
        siteId: Long,
        perPage: Int = SUBSCRIBERS_DEFAULT_MAX,
        page: Int = 1
    ): SubscribersListResult = withContext(ioDispatcher) {
        try {
            when (
                val result = statsDataSource
                    .fetchSubscribersByUserType(
                        siteId, perPage, page
                    )
            ) {
                is SubscribersByUserTypeDataResult
                    .Success -> {
                    SubscribersListResult.Success(
                        subscribers =
                            result.items.map {
                                SubscriberItemData(
                                    displayName =
                                        it.displayName,
                                    subscribedSince =
                                        it.subscribedSince
                                )
                            }
                    )
                }
                is SubscribersByUserTypeDataResult
                    .Error -> {
                    SubscribersListResult.Error(
                        messageResId =
                            result.errorType.messageResId,
                        isAuthError =
                            result.errorType ==
                                StatsErrorType.AUTH_ERROR
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.e(
                AppLog.T.STATS,
                "Error fetching subscribers list",
                e
            )
            SubscribersListResult.Error(
                messageResId = R.string.stats_error_api
            )
        }
    }

    /**
     * Fetches email stats summary for the given site.
     */
    @Suppress("TooGenericExceptionCaught")
    suspend fun fetchEmailsSummary(
        siteId: Long,
        quantity: Int = SUBSCRIBERS_DEFAULT_MAX
    ): EmailsStatsResult = withContext(ioDispatcher) {
        try {
            when (
                val result = statsDataSource
                    .fetchStatsEmailsSummary(
                        siteId, quantity
                    )
            ) {
                is StatsEmailsSummaryDataResult
                    .Success -> {
                    EmailsStatsResult.Success(
                        items = result.items.map {
                            EmailItemData(
                                title = it.title,
                                opens = it.opens,
                                clicks = it.clicks
                            )
                        }
                    )
                }
                is StatsEmailsSummaryDataResult
                    .Error -> {
                    EmailsStatsResult.Error(
                        messageResId =
                            result.errorType.messageResId,
                        isAuthError =
                            result.errorType ==
                                StatsErrorType.AUTH_ERROR
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.e(
                AppLog.T.STATS,
                "Error fetching emails summary",
                e
            )
            EmailsStatsResult.Error(
                messageResId = R.string.stats_error_api
            )
        }
    }

    companion object {
        private const val DEFAULT_TAGS_MAX = 10
    }
}

/**
 * Intermediate sealed class that normalises data-source
 * results into a common shape for [StatsRepository.fetchWithComparison].
 */
private sealed class DataSourceResult<out T> {
    data class Success<T>(
        val items: List<T>
    ) : DataSourceResult<T>()
    data class Error(
        val errorType: StatsErrorType
    ) : DataSourceResult<Nothing>()
}

/**
 * Result wrapper for hourly views fetch operation.
 */
sealed class HourlyViewsResult {
    data class Success(val dataPoints: List<HourlyViewsDataPoint>) : HourlyViewsResult()
    data class Error(val message: String) : HourlyViewsResult()
}

/**
 * Raw data point from the stats API.
 */
data class HourlyViewsDataPoint(
    val period: String,
    val views: Long
)

/**
 * Result wrapper for today's aggregated stats fetch operation.
 */
sealed class TodayAggregatesResult {
    data class Success(val aggregates: TodayAggregates) : TodayAggregatesResult()
    data class Error(val message: String) : TodayAggregatesResult()
}

/**
 * Today's aggregated stats data.
 */
data class TodayAggregates(
    val views: Long,
    val visitors: Long,
    val likes: Long,
    val comments: Long
)

/**
 * Result wrapper for weekly aggregated stats fetch operation.
 */
sealed class WeeklyStatsResult {
    data class Success(val aggregates: PeriodAggregates) : WeeklyStatsResult()
    data class Error(val message: String) : WeeklyStatsResult()
}

/**
 * Aggregated stats data for a period.
 */
data class PeriodAggregates(
    val views: Long,
    val visitors: Long,
    val likes: Long,
    val comments: Long,
    val posts: Long,
    val startDate: String,
    val endDate: String
)

/**
 * Result wrapper for daily views fetch operation.
 */
sealed class DailyViewsResult {
    data class Success(val dataPoints: List<ViewsDataPoint>) : DailyViewsResult()
    data class Error(val message: String) : DailyViewsResult()
}

/**
 * A data point from the stats API representing one time bucket (hour, day, or month).
 *
 * Carries all five card metrics for that bucket. A non-hourly `stats/visits` response provides every
 * metric per bucket, so the chart can plot any of them without a new network call. An hourly
 * (single-day) response only populates [views]; the other four default to 0 and are never charted
 * (the ViewModel disables non-views selection on single-day periods).
 *
 * [isUpcoming] marks a bucket of the selected period that hasn't happened yet: an unfinished calendar
 * period ("This Week" on a Wednesday) is charted over its whole span, so the days still to come are
 * carried as empty placeholders that hold their slot on the axis and show only the previous period's
 * comparison.
 */
data class ViewsDataPoint(
    val period: String,
    val views: Long,
    val visitors: Long = 0L,
    val likes: Long = 0L,
    val comments: Long = 0L,
    val posts: Long = 0L,
    val isUpcoming: Boolean = false
)

/**
 * Result wrapper for combined weekly stats fetch operation.
 * Contains both aggregated stats and daily data points from a single API call.
 */
sealed class WeeklyStatsWithDailyDataResult {
    data class Success(
        val aggregates: PeriodAggregates,
        val dailyDataPoints: List<ViewsDataPoint>
    ) : WeeklyStatsWithDailyDataResult()
    data class Error(val message: String) : WeeklyStatsWithDailyDataResult()
}

/**
 * Result wrapper for period stats fetch operation.
 * Contains aggregated stats and data points for both current and previous periods.
 *
 * [unit] is the granularity the buckets in [currentPeriodData]/[previousPeriodData] were requested
 * at. It is carried here because the bucket's [ViewsDataPoint.period] string alone cannot express it
 * — the API returns a full ISO date for DAY, MONTH and YEAR buckets alike, so a YEAR bucket is
 * indistinguishable from a day without this.
 */
sealed class PeriodStatsResult {
    data class Success(
        val currentAggregates: PeriodAggregates,
        val previousAggregates: PeriodAggregates,
        val currentPeriodData: List<ViewsDataPoint>,
        val previousPeriodData: List<ViewsDataPoint>,
        val unit: StatsUnit
    ) : PeriodStatsResult()
    data class Error(val message: String) : PeriodStatsResult()
}

/**
 * Bottom-row totals for a period. Unlike [PeriodAggregates] it carries no date fields, because the
 * bottom row renders only the counts and the current-vs-previous change.
 */
data class BottomStatsAggregates(
    val views: Long,
    val visitors: Long,
    val likes: Long,
    val comments: Long,
    val posts: Long
)

/**
 * Result wrapper for the dedicated bottom-row totals fetch. [Error] means the row should be hidden
 * (a call failed or threw); a successful-but-empty response is still a [Success] with zero counts.
 */
sealed class BottomStatsResult {
    data class Success(
        val current: BottomStatsAggregates,
        val previous: BottomStatsAggregates
    ) : BottomStatsResult()
    data object Error : BottomStatsResult()
}

/**
 * Result wrapper for most viewed fetch operation.
 */
sealed class MostViewedResult {
    data class Success(
        val items: List<MostViewedItemData>,
        val totalViews: Long,
        val totalViewsChange: Long,
        val totalViewsChangePercent: Double
    ) : MostViewedResult()
    data class Error(val message: String) : MostViewedResult()
}

/**
 * Data for a single most viewed item from the repository layer.
 */
data class MostViewedItemData(
    val id: Long,
    val title: String,
    val views: Long,
    val previousViews: Long,
    val isFirst: Boolean,
    val children: List<MostViewedChildData> = emptyList(),
    val url: String? = null,
    /** The API item type -- "post", "page", "homepage" or "attachment". Posts and pages only. */
    val postType: String? = null,
    /** A favicon the API supplied for the item. Referrers and clicks only. */
    val iconUrl: String? = null
) {
    val viewsChange: Long get() = views - previousViews
    val viewsChangePercent: Double
        get() = calculateItemChangePercent(views, previousViews)
}

/**
 * A child item nested under a most viewed item (e.g. a referrer under a referrer group).
 *
 * [children] holds a further level of nesting, which only the archives card uses -- the terms of
 * one custom taxonomy, under that taxonomy, under the "Taxonomies" group. Empty everywhere else.
 */
data class MostViewedChildData(
    val name: String,
    val url: String?,
    val views: Long,
    val children: List<MostViewedChildData> = emptyList(),
    /** A favicon the API supplied for the child. Referrers only. */
    val iconUrl: String? = null
)

/**
 * Result wrapper for country views fetch operation.
 */
sealed class CountryViewsResult {
    data class Success(
        val countries: List<CountryViewItemData>,
        val totalViews: Long,
        val otherViews: Long,
        val totalViewsChange: Long,
        val totalViewsChangePercent: Double
    ) : CountryViewsResult()
    data class Error(
        @StringRes val messageResId: Int,
        val isAuthError: Boolean = false,
        val isPlanGated: Boolean = false
    ) : CountryViewsResult()
}

/**
 * Data for a single country view item from the repository layer.
 */
data class CountryViewItemData(
    val countryCode: String,
    val countryName: String,
    val views: Long,
    val flagIconUrl: String?,
    val previousViews: Long
) {
    val viewsChange: Long get() = views - previousViews
    val viewsChangePercent: Double
        get() = calculateItemChangePercent(views, previousViews)
}

/**
 * Result wrapper for region views fetch operation.
 */
sealed class RegionViewsResult {
    data class Success(
        val regions: List<RegionViewItemData>,
        val totalViews: Long,
        val otherViews: Long,
        val totalViewsChange: Long,
        val totalViewsChangePercent: Double
    ) : RegionViewsResult()
    data class Error(
        @StringRes val messageResId: Int,
        val isAuthError: Boolean = false,
        val isPlanGated: Boolean = false
    ) : RegionViewsResult()
}

/**
 * Data for a single region view item from the repository layer.
 */
data class RegionViewItemData(
    val location: String,
    val countryCode: String,
    val views: Long,
    val flagIconUrl: String?,
    val previousViews: Long
) {
    val viewsChange: Long get() = views - previousViews
    val viewsChangePercent: Double
        get() = calculateItemChangePercent(views, previousViews)
}

/**
 * Result wrapper for city views fetch operation.
 */
sealed class CityViewsResult {
    data class Success(
        val cities: List<CityViewItemData>,
        val totalViews: Long,
        val otherViews: Long,
        val totalViewsChange: Long,
        val totalViewsChangePercent: Double
    ) : CityViewsResult()
    data class Error(
        @StringRes val messageResId: Int,
        val isAuthError: Boolean = false,
        val isPlanGated: Boolean = false
    ) : CityViewsResult()
}

/**
 * Data for a single city view item from the repository layer.
 */
data class CityViewItemData(
    val location: String,
    val countryCode: String,
    val views: Long,
    val latitude: String?,
    val longitude: String?,
    val flagIconUrl: String?,
    val previousViews: Long
) {
    val viewsChange: Long get() = views - previousViews
    val viewsChangePercent: Double
        get() = calculateItemChangePercent(views, previousViews)
}

/**
 * Result wrapper for top authors fetch operation.
 */
sealed class TopAuthorsResult {
    data class Success(
        val authors: List<TopAuthorItemData>,
        val totalViews: Long,
        val totalViewsChange: Long,
        val totalViewsChangePercent: Double
    ) : TopAuthorsResult()
    data class Error(
        @StringRes val messageResId: Int,
        val isAuthError: Boolean = false
    ) : TopAuthorsResult()
}

/**
 * Data for a single top author item from the repository layer.
 *
 * @param posts The author's posts in the period, most viewed first. Empty when the API reports none.
 */
data class TopAuthorItemData(
    val name: String,
    val avatarUrl: String?,
    val views: Long,
    val previousViews: Long,
    val posts: List<TopAuthorPostData> = emptyList()
) {
    val viewsChange: Long get() = views - previousViews
    val viewsChangePercent: Double
        get() = calculateItemChangePercent(views, previousViews)
}

/**
 * Data for a single post of a top author from the repository layer.
 */
data class TopAuthorPostData(
    val id: Long,
    val title: String,
    val views: Long
)

sealed class ClicksResult {
    data class Success(
        val items: List<ClickItemData>,
        val totalClicks: Long,
        val totalClicksChange: Long,
        val totalClicksChangePercent: Double
    ) : ClicksResult()
    data class Error(
        @StringRes val messageResId: Int,
        val isAuthError: Boolean = false,
        val isNotAvailable: Boolean = false
    ) : ClicksResult()
}

data class ClickItemData(
    val name: String,
    val clicks: Long,
    val previousClicks: Long,
    val url: String? = null,
    val children: List<MostViewedChildData> = emptyList(),
    /** The linked site's favicon, as the API supplied it. */
    val iconUrl: String? = null
) {
    val clicksChange: Long get() = clicks - previousClicks
    val clicksChangePercent: Double
        get() = calculateItemChangePercent(clicks, previousClicks)
}

sealed class ArchivesResult {
    data class Success(
        val sections: List<ArchiveSectionItemData>,
        val totalViews: Long,
        val totalViewsChange: Long,
        val totalViewsChangePercent: Double
    ) : ArchivesResult()
    data class Error(
        @StringRes val messageResId: Int,
        val isAuthError: Boolean = false,
        val isNotAvailable: Boolean = false
    ) : ArchivesResult()
}

/**
 * One group of archive pages and the entries listed under it. [key] is the API's own name for the
 * group, which the UI resolves into a label; see [ArchiveSectionDataItem].
 */
data class ArchiveSectionItemData(
    val key: String,
    val views: Long,
    val previousViews: Long,
    val entries: List<MostViewedChildData> = emptyList()
) {
    val viewsChange: Long get() = views - previousViews
    val viewsChangePercent: Double
        get() = calculateItemChangePercent(views, previousViews)
}

sealed class SearchTermsResult {
    data class Success(
        val items: List<SearchTermItemData>,
        val totalViews: Long,
        val totalViewsChange: Long,
        val totalViewsChangePercent: Double
    ) : SearchTermsResult()
    data class Error(
        @StringRes val messageResId: Int,
        val isAuthError: Boolean = false,
        val isNotAvailable: Boolean = false
    ) : SearchTermsResult()
}

data class SearchTermItemData(
    val name: String,
    val views: Long,
    val previousViews: Long
) {
    val viewsChange: Long get() = views - previousViews
    val viewsChangePercent: Double
        get() = calculateItemChangePercent(views, previousViews)
}

sealed class VideoPlaysResult {
    data class Success(
        val items: List<VideoPlayItemData>,
        val totalViews: Long,
        val totalViewsChange: Long,
        val totalViewsChangePercent: Double
    ) : VideoPlaysResult()
    data class Error(
        @StringRes val messageResId: Int,
        val isAuthError: Boolean = false,
        val isNotAvailable: Boolean = false
    ) : VideoPlaysResult()
}

data class VideoPlayItemData(
    val title: String,
    val views: Long,
    val previousViews: Long
) {
    val viewsChange: Long get() = views - previousViews
    val viewsChangePercent: Double
        get() = calculateItemChangePercent(views, previousViews)
}

sealed class FileDownloadsResult {
    data class Success(
        val items: List<FileDownloadItemData>,
        val totalDownloads: Long,
        val totalDownloadsChange: Long,
        val totalDownloadsChangePercent: Double
    ) : FileDownloadsResult()
    data class Error(
        @StringRes val messageResId: Int,
        val isAuthError: Boolean = false,
        val isNotAvailable: Boolean = false
    ) : FileDownloadsResult()
}

data class FileDownloadItemData(
    val name: String,
    val downloads: Long,
    val previousDownloads: Long
) {
    val downloadsChange: Long get() = downloads - previousDownloads
    val downloadsChangePercent: Double
        get() = calculateItemChangePercent(
            downloads, previousDownloads
        )
}

/**
 * Result wrapper for devices stats fetch operation.
 */
sealed class DevicesResult {
    data class Success(
        val items: List<DeviceItemData>
    ) : DevicesResult()
    data class Error(
        @StringRes val messageResId: Int,
        val isAuthError: Boolean = false,
        val isPlanGated: Boolean = false
    ) : DevicesResult()
}

/**
 * Data for a single device item from the repository layer.
 */
data class DeviceItemData(
    val name: String,
    val views: Double
)

/**
 * Result of fetching insights data from the repository.
 */
sealed class InsightsResult {
    data class Success(
        val data: StatsInsightsData
    ) : InsightsResult()
    data class Error(
        val message: String
    ) : InsightsResult()
}

/**
 * Result of fetching stats summary data from the repository.
 */
sealed class StatsSummaryResult {
    data class Success(
        val data: StatsSummaryData
    ) : StatsSummaryResult()
    data class Error(
        val message: String
    ) : StatsSummaryResult()
}

/**
 * Result of fetching tags data from the repository.
 */
sealed class TagsResult {
    data class Success(
        val data: StatsTagsData
    ) : TagsResult()
    data class Error(
        val message: String
    ) : TagsResult()
}

/**
 * Result of fetching a single post's view stats.
 */
sealed class PostViewsResult {
    data class Success(
        val data: PostViewsData
    ) : PostViewsResult()
    data class Error(
        val message: String
    ) : PostViewsResult()
}

/**
 * Result of fetching a single post's email stats.
 */
sealed class PostEmailStatsResult {
    data class Success(
        val data: PostEmailStatsData
    ) : PostEmailStatsResult()
    data class Error(
        val message: String
    ) : PostEmailStatsResult()
}

/**
 * Result wrapper for subscribers all-time stats fetch operation.
 */
sealed class SubscribersAllTimeResult {
    data class Success(
        val currentCount: Long,
        val count30DaysAgo: Long,
        val count60DaysAgo: Long,
        val count90DaysAgo: Long
    ) : SubscribersAllTimeResult()
    data class Error(
        @StringRes val messageResId: Int,
        val isAuthError: Boolean = false
    ) : SubscribersAllTimeResult()
}

/**
 * Result wrapper for subscribers list fetch operation.
 */
sealed class SubscribersListResult {
    data class Success(
        val subscribers: List<SubscriberItemData>
    ) : SubscribersListResult()
    data class Error(
        @StringRes val messageResId: Int,
        val isAuthError: Boolean = false
    ) : SubscribersListResult()
}

/**
 * Data for a single subscriber item from the repository layer.
 */
data class SubscriberItemData(
    val displayName: String,
    val subscribedSince: String
)

/**
 * Result wrapper for emails stats fetch operation.
 */
sealed class EmailsStatsResult {
    data class Success(
        val items: List<EmailItemData>
    ) : EmailsStatsResult()
    data class Error(
        @StringRes val messageResId: Int,
        val isAuthError: Boolean = false
    ) : EmailsStatsResult()
}

/**
 * Data for a single email item from the repository layer.
 */
data class EmailItemData(
    val title: String,
    val opens: Long,
    val clicks: Long
)

/**
 * Result wrapper for subscribers graph fetch operation.
 */
sealed class SubscribersGraphResult {
    data class Success(
        val dataPoints: List<SubscribersGraphDataPoint>
    ) : SubscribersGraphResult()
    data class Error(
        @StringRes val messageResId: Int,
        val isAuthError: Boolean = false
    ) : SubscribersGraphResult()
}

/**
 * A single data point for the subscribers graph.
 */
data class SubscribersGraphDataPoint(
    val date: String,
    val count: Long
)

/**
 * Result wrapper for UTM stats fetch operation.
 */
sealed class UtmResult {
    data class Success(
        val items: List<UtmItemData>,
        val totalViews: Long
    ) : UtmResult()
    data class Error(
        @StringRes val messageResId: Int,
        val isAuthError: Boolean = false,
        val isPlanGated: Boolean = false
    ) : UtmResult()
}

/**
 * Data for a single UTM item from the repository layer.
 */
data class UtmItemData(
    val name: String,
    val views: Long,
    val topPosts: List<UtmPostItemData>
)

/**
 * Data for a single post within a UTM item.
 */
data class UtmPostItemData(
    val title: String,
    val views: Long
)
