package org.wordpress.android.ui.posts.editor

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.wordpress.android.analytics.AnalyticsTracker.Stat
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.util.analytics.AnalyticsTrackerWrapper
import org.wordpress.android.util.analytics.maskSiteUrl
import org.wordpress.gutenberg.EditorDocumentLoadException
import org.wordpress.gutenberg.EditorHTTPClientError
import java.io.IOException
import javax.inject.Inject

/**
 * Tracks GutenbergKit editor load failures with the properties WordPress-iOS sends for the same
 * event, so both platforms can be compared.
 */
class GutenbergKitLoadFailureTracker @Inject constructor(
    private val analyticsTrackerWrapper: AnalyticsTrackerWrapper
) {
    fun track(error: Throwable, site: SiteModel?) {
        analyticsTrackerWrapper.track(Stat.GUTENBERG_KIT_EDITOR_LOAD_FAILED, site, properties(error))
    }

    /**
     * iOS also sends `error_code`, the `NSError` code, which has no counterpart here; the error's
     * class stands in for the `NSError` domain.
     */
    internal fun properties(error: Throwable): Map<String, Any?> {
        val properties = mutableMapOf<String, Any?>(ERROR_DOMAIN to error.javaClass.name)
        when (error) {
            is EditorHTTPClientError.WPErrorResponse -> {
                properties[CATEGORY] = "wordpress"
                properties[REQUEST_URL] = maskRequestUrl(error.url)
                properties[WORDPRESS_ERROR_CODE] = error.error.code
            }
            is EditorHTTPClientError.DownloadFailed -> {
                properties[CATEGORY] = "http"
                properties[HTTP_STATUS] = error.statusCode
                properties[REQUEST_URL] = maskRequestUrl(error.url)
            }
            is EditorHTTPClientError.Unknown -> {
                properties[CATEGORY] = "http"
                properties[HTTP_STATUS] = error.statusCode
                properties[REQUEST_URL] = maskRequestUrl(error.url)
            }
            // Android only: iOS doesn't report a failed editor document load to its host.
            is EditorDocumentLoadException -> {
                properties[CATEGORY] = "document"
                properties[REQUEST_URL] = maskRequestUrl(error.url)
                properties[REASON] = error.reason
            }
            is IOException -> properties[CATEGORY] = "network"
            else -> properties[CATEGORY] = "unknown"
        }
        return properties
    }

    /**
     * Masks the host as application password analytics do, since a self-hosted site's address
     * would otherwise reach analytics. The path and query, which GutenbergKit builds from fixed
     * strings, are kept to show which request failed.
     */
    private fun maskRequestUrl(url: String): String {
        val parsed = url.toHttpUrlOrNull() ?: return maskSiteUrl(url)
        val query = parsed.encodedQuery?.let { "?$it" }.orEmpty()
        return maskSiteUrl(url) + parsed.encodedPath + query
    }

    private companion object {
        const val CATEGORY = "category"
        const val REQUEST_URL = "request_url"
        const val HTTP_STATUS = "http_status"
        const val WORDPRESS_ERROR_CODE = "wordpress_error_code"
        const val REASON = "reason"
        const val ERROR_DOMAIN = "error_domain"
    }
}
