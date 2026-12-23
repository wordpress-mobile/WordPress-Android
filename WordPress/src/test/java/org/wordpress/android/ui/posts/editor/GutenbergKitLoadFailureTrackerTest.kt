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
import java.io.EOFException
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.ProtocolException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

class GutenbergKitLoadFailureTrackerTest {
    private val analyticsTrackerWrapper = mock<AnalyticsTrackerWrapper>()
    private val tracker = GutenbergKitLoadFailureTracker(analyticsTrackerWrapper)

    @Test
    fun `tracks the load failed event with the site`() {
        val site = SiteModel().apply { url = "https://example.com/~nick/blog" }
        val error = EditorHTTPClientError.DownloadFailed(
            statusCode = 404,
            url = "https://example.com/~nick/blog/wp-json/wp/v2/settings"
        )

        tracker.track(error, site)

        verify(analyticsTrackerWrapper).track(
            eq(Stat.GUTENBERG_KIT_EDITOR_LOAD_FAILED),
            eq(site),
            eq(tracker.properties(error, site.url))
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
                "request_url" to MASKED_URL,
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
                "request_url" to MASKED_URL,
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
                "request_url" to MASKED_URL,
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
                "request_url" to MASKED_URL,
                "reason" to "HTTP 404",
                "error_domain" to error.javaClass.name
            )
        )
    }

    @Test
    fun `a request URL keeps its path and query but masks its host and port`() {
        val error = EditorHTTPClientError.Unknown(
            responseData = ByteArray(0),
            statusCode = 404,
            url = "https://intranet.example:8443/wp-json/wp/v2/types/post?context=edit"
        )

        assertThat(tracker.properties(error)["request_url"])
            .isEqualTo("ixxxxxxt.example:8443/wp-json/wp/v2/types/post?context=edit")
    }

    @Test
    fun `a request URL on an IP address reports only its path`() {
        val error = EditorHTTPClientError.Unknown(
            responseData = ByteArray(0),
            statusCode = 404,
            url = "http://192.168.1.5/wp-json/wp/v2/settings"
        )

        assertThat(tracker.properties(error)["request_url"]).isEqualTo("/wp-json/wp/v2/settings")
    }

    @Test
    fun `a request URL drops the path of a site in a subdirectory`() {
        val url = "https://example.com/~nick/blog/wp-json/wp/v2/settings"

        assertThat(requestUrl(url, "https://example.com/~nick/blog")).isEqualTo("exxxxxe.com/wp-json/wp/v2/settings")
        assertThat(requestUrl(url, "example.com/~nick/blog/")).isEqualTo("exxxxxe.com/wp-json/wp/v2/settings")
    }

    @Test
    fun `a request URL drops the site's path for plain permalinks`() {
        assertThat(
            requestUrl("https://example.com/blog/?rest_route=/wp/v2/posts/42&context=edit", "https://example.com/blog")
        ).isEqualTo("exxxxxe.com/?rest_route=/wp/v2/posts/42&context=edit")
    }

    @Test
    fun `a request URL drops only whole segments of the site's path`() {
        assertThat(requestUrl("https://example.com/blogging/wp-json/wp/v2/settings", "https://example.com/blog"))
            .isEqualTo("exxxxxe.com/blogging/wp-json/wp/v2/settings")
    }

    @Test
    fun `a request URL keeps a path outside the site's`() {
        assertThat(requestUrl("https://example.com/wp-json/wp/v2/settings", "https://example.com/blog"))
            .isEqualTo("exxxxxe.com/wp-json/wp/v2/settings")
        assertThat(requestUrl("https://example.com/wp-json/wp/v2/settings", null))
            .isEqualTo("exxxxxe.com/wp-json/wp/v2/settings")
    }

    @Test
    fun `a request URL on another host keeps its path`() {
        assertThat(requestUrl("https://public-api.wordpress.com/wp/v2/sites/123/settings", "https://example.com/wp"))
            .isEqualTo("pxxxxxxxxxxxxxxxxxxs.com/wp/v2/sites/123/settings")
    }

    @Test
    fun `a request URL drops the site's path when only www differs`() {
        assertThat(requestUrl("https://example.com/blog/wp-json/wp/v2/settings", "https://www.example.com/blog"))
            .isEqualTo("exxxxxe.com/wp-json/wp/v2/settings")
    }

    @Test
    fun `a network error reports no URL`() {
        val error = UnknownHostException("example.com")

        assertThat(tracker.properties(error)).isEqualTo(
            mapOf("category" to "network", "error_domain" to "java.net.UnknownHostException")
        )
    }

    @Test
    fun `failures to reach the server are network errors`() {
        listOf(
            UnknownHostException("example.com"),
            ConnectException("Failed to connect"),
            SocketTimeoutException("timeout"),
            InterruptedIOException("timeout"),
            SSLHandshakeException("Handshake failed"),
            ProtocolException("Too many follow-up requests"),
            IOException("unexpected end of stream on https://example.com/...", EOFException("\\n not found")),
        ).forEach { error ->
            assertThat(tracker.properties(error)["category"]).describedAs(error.toString()).isEqualTo("network")
        }
    }

    @Test
    fun `a disk error is unknown, not a network error`() {
        listOf(
            IOException("write failed: ENOSPC (No space left on device)"),
            FileNotFoundException("/data/cache/GutenbergKit/settings (No such file or directory)"),
        ).forEach { error ->
            assertThat(tracker.properties(error)["category"]).describedAs(error.toString()).isEqualTo("unknown")
        }
    }

    @Test
    fun `any other error is unknown`() {
        val error = IllegalStateException("WebView unsupported")

        assertThat(tracker.properties(error)).isEqualTo(
            mapOf("category" to "unknown", "error_domain" to "java.lang.IllegalStateException")
        )
    }

    private fun requestUrl(url: String, siteUrl: String?) = tracker.properties(
        EditorHTTPClientError.Unknown(responseData = ByteArray(0), statusCode = 404, url = url),
        siteUrl
    )["request_url"]

    private companion object {
        const val URL = "https://example.com/wp-json/wp-block-editor/v1/settings"
        const val MASKED_URL = "exxxxxe.com/wp-json/wp-block-editor/v1/settings"
    }
}
