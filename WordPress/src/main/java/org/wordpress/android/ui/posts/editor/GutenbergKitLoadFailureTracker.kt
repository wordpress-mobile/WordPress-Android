package org.wordpress.android.ui.posts.editor

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.wordpress.android.analytics.AnalyticsTracker.Stat
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.util.analytics.AnalyticsTrackerWrapper
import org.wordpress.android.util.analytics.maskSiteUrl
import org.wordpress.gutenberg.EditorDocumentLoadException
import org.wordpress.gutenberg.EditorHTTPClientError
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ProtocolException
import java.net.SocketException
import java.net.UnknownHostException
import javax.inject.Inject
import javax.net.ssl.SSLException

/**
 * Tracks GutenbergKit editor load failures with the properties WordPress-iOS sends for the same
 * event, so both platforms can be compared.
 */
class GutenbergKitLoadFailureTracker @Inject constructor(
    private val analyticsTrackerWrapper: AnalyticsTrackerWrapper
) {
    fun track(error: Throwable, site: SiteModel?) {
        analyticsTrackerWrapper.track(Stat.GUTENBERG_KIT_EDITOR_LOAD_FAILED, site, properties(error, site?.url))
    }

    /**
     * iOS also sends `error_code`, the `NSError` code, which has no counterpart here; the error's
     * class stands in for the `NSError` domain.
     */
    internal fun properties(error: Throwable, siteUrl: String? = null): Map<String, Any?> {
        val properties = mutableMapOf<String, Any?>(ERROR_DOMAIN to error.javaClass.name)
        when (error) {
            is EditorHTTPClientError.WPErrorResponse -> {
                properties[CATEGORY] = "wordpress"
                properties[REQUEST_URL] = maskRequestUrl(error.url, siteUrl)
                properties[WORDPRESS_ERROR_CODE] = error.error.code
            }
            is EditorHTTPClientError.DownloadFailed -> {
                properties[CATEGORY] = "http"
                properties[HTTP_STATUS] = error.statusCode
                properties[REQUEST_URL] = maskRequestUrl(error.url, siteUrl)
            }
            is EditorHTTPClientError.Unknown -> {
                properties[CATEGORY] = "http"
                properties[HTTP_STATUS] = error.statusCode
                properties[REQUEST_URL] = maskRequestUrl(error.url, siteUrl)
            }
            // Android only: iOS doesn't report a failed editor document load to its host.
            is EditorDocumentLoadException -> {
                properties[CATEGORY] = "document"
                properties[REQUEST_URL] = maskRequestUrl(error.url, siteUrl)
                properties[REASON] = error.reason
            }
            // Like iOS's URLError, only failures to reach the server: other IOExceptions, such as
            // a full disk while GutenbergKit caches what it fetched, are `unknown`. So is OkHttp's
            // StreamResetException for a dropped HTTP/2 stream, as its class is internal API.
            is UnknownHostException,
            is SocketException,
            is InterruptedIOException,
            is SSLException,
            is ProtocolException -> properties[CATEGORY] = "network"
            // OkHttp reports a server that closes before sending headers as a plain IOException
            // caused by an EOFException.
            else -> properties[CATEGORY] =
                if (error is IOException && error.cause is EOFException) "network" else "unknown"
        }
        return properties
    }

    /**
     * Masks the host as application password analytics do, since a self-hosted site's address
     * would otherwise reach analytics, and drops the site's own path, such as `/~nick/blog` for a
     * site in a subdirectory, for the same reason. What remains, e.g. `/wp-json/wp/v2/settings`,
     * shows which request failed. A REST root outside the site's path, or on another host such as
     * the WordPress.com API, keeps its path.
     */
    private fun maskRequestUrl(url: String, siteUrl: String?): String {
        val parsed = url.toHttpUrlOrNull() ?: return maskSiteUrl(url)
        val query = parsed.encodedQuery?.let { "?$it" }.orEmpty()
        return maskSiteUrl(url) + removeSitePath(parsed, siteUrl) + query
    }

    private fun removeSitePath(url: HttpUrl, siteUrl: String?): String {
        val path = url.encodedPath
        val site = siteUrl?.let(::parseSiteUrl)
        // A site and its REST root can differ only by `www.`, which maskSiteUrl ignores too.
        if (site == null || site.host.removePrefix("www.") != url.host.removePrefix("www.")) return path
        val sitePath = site.encodedPath.trimEnd('/')
        // Only whole segments: a site at `/blog` leaves `/blogging/…` alone.
        val isUnderSitePath = sitePath.isNotEmpty() && (path == sitePath || path.startsWith("$sitePath/"))
        return if (isUnderSitePath) path.removePrefix(sitePath).ifEmpty { "/" } else path
    }

    private fun parseSiteUrl(url: String) =
        url.trim().let { if ("://" in it) it else "https://$it" }.toHttpUrlOrNull()

    private companion object {
        const val CATEGORY = "category"
        const val REQUEST_URL = "request_url"
        const val HTTP_STATUS = "http_status"
        const val WORDPRESS_ERROR_CODE = "wordpress_error_code"
        const val REASON = "reason"
        const val ERROR_DOMAIN = "error_domain"
    }
}
