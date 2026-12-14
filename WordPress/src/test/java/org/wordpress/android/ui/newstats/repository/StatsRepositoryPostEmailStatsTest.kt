package org.wordpress.android.ui.newstats.repository

import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Test
import org.mockito.Mock
import org.mockito.kotlin.eq
import org.mockito.kotlin.whenever
import org.wordpress.android.BaseUnitTest
import org.wordpress.android.fluxc.utils.AppLogWrapper
import org.wordpress.android.ui.newstats.datasource.PostEmailStatsData
import org.wordpress.android.ui.newstats.datasource.PostEmailStatsDataResult
import org.wordpress.android.ui.newstats.datasource.StatsDataSource
import org.wordpress.android.ui.newstats.datasource.StatsErrorType
import java.time.Clock

@ExperimentalCoroutinesApi
class StatsRepositoryPostEmailStatsTest : BaseUnitTest() {
    @Mock
    private lateinit var statsDataSource: StatsDataSource

    @Mock
    private lateinit var appLogWrapper: AppLogWrapper

    private lateinit var repository: StatsRepository

    @Before
    fun setUp() {
        repository = StatsRepository(
            statsDataSource = statsDataSource,
            statsResultCache = StatsResultCache(),
            appLogWrapper = appLogWrapper,
            clock = Clock.systemDefaultZone(),
            ioDispatcher = testDispatcher()
        )
    }

    @Test
    fun `given success, when fetchPostEmailStats, then the figures are passed through`() =
        test {
            givenDataSourceReturns(
                PostEmailStatsDataResult.Success(
                    PostEmailStatsData(
                        totalSends = 3L,
                        uniqueOpens = 1L,
                        totalOpens = 2L,
                        opensRate = 0.3333
                    )
                )
            )

            val result = repository.fetchPostEmailStats(
                siteId = TEST_SITE_ID,
                postId = TEST_POST_ID
            )

            assertThat(result)
                .isInstanceOf(
                    PostEmailStatsResult.Success::class.java
                )
            val data = (result as PostEmailStatsResult.Success)
                .data
            assertThat(data.totalSends).isEqualTo(3L)
            assertThat(data.uniqueOpens).isEqualTo(1L)
            assertThat(data.totalOpens).isEqualTo(2L)
            assertThat(data.opensRate).isEqualTo(0.3333)
        }

    @Test
    fun `given an error, when fetchPostEmailStats, then an error result`() =
        test {
            givenDataSourceReturns(
                PostEmailStatsDataResult.Error(
                    StatsErrorType.API_ERROR
                )
            )

            val result = repository.fetchPostEmailStats(
                siteId = TEST_SITE_ID,
                postId = TEST_POST_ID
            )

            assertThat(result)
                .isInstanceOf(
                    PostEmailStatsResult.Error::class.java
                )
        }

    /**
     * A post that was emailed but that nobody opened. The zeroes are data and are passed on as
     * they are, rather than being read as "nothing to report".
     */
    @Test
    fun `given sends with no opens, when fetchPostEmailStats, then the zeroes are kept`() =
        test {
            givenDataSourceReturns(
                PostEmailStatsDataResult.Success(
                    PostEmailStatsData(
                        totalSends = 4L,
                        uniqueOpens = 0L,
                        totalOpens = 0L,
                        opensRate = 0.0
                    )
                )
            )

            val result = repository.fetchPostEmailStats(
                siteId = TEST_SITE_ID,
                postId = TEST_POST_ID
            )

            val data = (result as PostEmailStatsResult.Success)
                .data
            assertThat(data.totalSends).isEqualTo(4L)
            assertThat(data.uniqueOpens).isEqualTo(0L)
            assertThat(data.totalOpens).isEqualTo(0L)
            assertThat(data.opensRate).isEqualTo(0.0)
        }

    /**
     * The shape the API answers with for a post that was never emailed: a real zero for the total
     * opens, and nothing at all for the other three. None of it is turned into anything else here.
     */
    @Test
    fun `given a post that was never emailed, when fetchPostEmailStats, then the nulls are kept`() =
        test {
            givenDataSourceReturns(
                PostEmailStatsDataResult.Success(
                    PostEmailStatsData(
                        totalSends = null,
                        uniqueOpens = null,
                        totalOpens = 0L,
                        opensRate = null
                    )
                )
            )

            val result = repository.fetchPostEmailStats(
                siteId = TEST_SITE_ID,
                postId = TEST_POST_ID
            )

            val data = (result as PostEmailStatsResult.Success)
                .data
            assertThat(data.totalSends).isNull()
            assertThat(data.uniqueOpens).isNull()
            assertThat(data.totalOpens).isEqualTo(0L)
            assertThat(data.opensRate).isNull()
        }

    private suspend fun givenDataSourceReturns(
        result: PostEmailStatsDataResult
    ) {
        whenever(
            statsDataSource.fetchPostEmailStats(
                eq(TEST_SITE_ID),
                eq(TEST_POST_ID)
            )
        ).thenReturn(result)
    }

    companion object {
        private const val TEST_SITE_ID = 123L
        private const val TEST_POST_ID = 42L
    }
}
