package org.wordpress.android.ui.posts.editor

import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.wordpress.android.analytics.AnalyticsTracker.Stat
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.util.analytics.AnalyticsTrackerWrapper
import org.wordpress.gutenberg.EditorDocumentLoadException
import org.wordpress.gutenberg.EditorHTTPClientError
import org.wordpress.gutenberg.WPError
import java.net.UnknownHostException

class GutenbergKitLoadFailureTrackerTest {
    private val analyticsTrackerWrapper = mock<AnalyticsTrackerWrapper>()
    private val tracker = GutenbergKitLoadFailureTracker(analyticsTrackerWrapper)

    @Test
    fun `tracks the load failed event with the site`() {
        val site = SiteModel()
        val error = EditorHTTPClientError.DownloadFailed(statusCode = 404, url = URL)

        tracker.track(error, site)

        verify(analyticsTrackerWrapper).track(
            eq(Stat.GUTENBERG_KIT_EDITOR_LOAD_FAILED),
            eq(site),
            eq(tracker.properties(error))
        )
    }

    @Test
    fun `a WordPress error reports its code and URL`() {
        val error = EditorHTTPClientError.WPErrorResponse(
            error = WPError(code = "rest_forbidden", message = "Sorry"),
            url = URL
        )

        assertThat(tracker.properties(error)).isEqualTo(
            mapOf(
                "category" to "wordpress",
                "request_url" to URL,
                "wordpress_error_code" to "rest_forbidden",
                "error_domain" to error.javaClass.name
            )
        )
    }

    @Test
    fun `a failed download reports its status and URL`() {
        val error = EditorHTTPClientError.DownloadFailed(statusCode = 404, url = URL)

        assertThat(tracker.properties(error)).isEqualTo(
            mapOf(
                "category" to "http",
                "http_status" to 404,
                "request_url" to URL,
                "error_domain" to error.javaClass.name
            )
        )
    }

    @Test
    fun `an unknown HTTP error reports its status and URL`() {
        val error = EditorHTTPClientError.Unknown(responseData = ByteArray(0), statusCode = 500, url = URL)

        assertThat(tracker.properties(error)).isEqualTo(
            mapOf(
                "category" to "http",
                "http_status" to 500,
                "request_url" to URL,
                "error_domain" to error.javaClass.name
            )
        )
    }

    @Test
    fun `a failed editor document load reports its URL and reason`() {
        val error = EditorDocumentLoadException(url = URL, reason = "HTTP 404", message = null)

        assertThat(tracker.properties(error)).isEqualTo(
            mapOf(
                "category" to "document",
                "request_url" to URL,
                "reason" to "HTTP 404",
                "error_domain" to error.javaClass.name
            )
        )
    }

    @Test
    fun `a network error reports no URL`() {
        val error = UnknownHostException("example.com")

        assertThat(tracker.properties(error)).isEqualTo(
            mapOf("category" to "network", "error_domain" to "java.net.UnknownHostException")
        )
    }

    @Test
    fun `any other error is unknown`() {
        val error = IllegalStateException("WebView unsupported")

        assertThat(tracker.properties(error)).isEqualTo(
            mapOf("category" to "unknown", "error_domain" to "java.lang.IllegalStateException")
        )
    }

    private companion object {
        const val URL = "https://example.com/wp-json/wp-block-editor/v1/settings"
    }
}
