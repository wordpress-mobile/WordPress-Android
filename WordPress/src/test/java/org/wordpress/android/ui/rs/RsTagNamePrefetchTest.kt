package org.wordpress.android.ui.rs

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.ui.rs.data.RsSiteRestClient
import org.wordpress.android.util.NetworkUtilsWrapper
import uniffi.wp_api.TermEndpointType

@OptIn(ExperimentalCoroutinesApi::class)
class RsTagNamePrefetchTest {
    private val dispatcher = StandardTestDispatcher()
    private val scope = TestScope(dispatcher)
    private val restClient: RsSiteRestClient = mock()
    private val networkUtilsWrapper: NetworkUtilsWrapper = mock {
        on { isNetworkAvailable() } doReturn true
    }
    private val prefetch = RsTagNamePrefetch(scope, restClient, networkUtilsWrapper, dispatcher)
    private val site = SiteModel().apply { id = 1 }

    @Test
    fun `looks up each id once`() = runTest(dispatcher) {
        whenever(restClient.fetchTermNames(any(), any(), any())).thenReturn(mapOf(5L to "news"))

        prefetch.prefetch(site, listOf(5L, 5L))
        prefetch.prefetch(site, listOf(5L))
        scope.advanceUntilIdle()

        verify(restClient, times(1)).fetchTermNames(site, listOf(5L), TermEndpointType.Tags)
    }

    @Test
    fun `asks only for ids not requested before`() = runTest(dispatcher) {
        whenever(restClient.fetchTermNames(any(), any(), any())).thenReturn(emptyMap())

        prefetch.prefetch(site, listOf(5L))
        prefetch.prefetch(site, listOf(5L, 6L))
        scope.advanceUntilIdle()

        verify(restClient).fetchTermNames(site, listOf(6L), TermEndpointType.Tags)
    }

    @Test
    fun `a failed lookup is retried on the next load`() = runTest(dispatcher) {
        whenever(restClient.fetchTermNames(any(), any(), any())).thenReturn(null)

        prefetch.prefetch(site, listOf(5L))
        scope.advanceUntilIdle()
        prefetch.prefetch(site, listOf(5L))
        scope.advanceUntilIdle()

        verify(restClient, times(2)).fetchTermNames(site, listOf(5L), TermEndpointType.Tags)
    }

    /** A refresh clears the name caches, so names renamed on the web are looked up again. */
    @Test
    fun `after clear, ids are looked up again`() = runTest(dispatcher) {
        whenever(restClient.fetchTermNames(any(), any(), any())).thenReturn(mapOf(5L to "news"))

        prefetch.prefetch(site, listOf(5L))
        scope.advanceUntilIdle()
        prefetch.clear()
        prefetch.prefetch(site, listOf(5L))
        scope.advanceUntilIdle()

        verify(restClient, times(2)).fetchTermNames(site, listOf(5L), TermEndpointType.Tags)
    }

    @Test
    fun `nothing is looked up offline`() = runTest(dispatcher) {
        whenever(networkUtilsWrapper.isNetworkAvailable()).thenReturn(false)

        prefetch.prefetch(site, listOf(5L))
        scope.advanceUntilIdle()

        verify(restClient, never()).fetchTermNames(any(), anyOrNull(), eq(TermEndpointType.Tags))
    }

    @Test
    fun `no ids need no lookup`() = runTest(dispatcher) {
        prefetch.prefetch(site, emptyList())
        scope.advanceUntilIdle()

        verify(restClient, never()).fetchTermNames(any(), any(), any())
    }
}
