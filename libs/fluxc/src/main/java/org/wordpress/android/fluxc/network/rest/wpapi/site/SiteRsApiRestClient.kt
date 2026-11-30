package org.wordpress.android.fluxc.network.rest.wpapi.site

import kotlinx.coroutines.CancellationException
import org.wordpress.android.fluxc.model.PostFormatModel
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.fluxc.network.rest.wpapi.rs.WpApiClientProvider
import org.wordpress.android.fluxc.store.SiteStore.FetchedPostFormatsPayload
import org.wordpress.android.fluxc.store.SiteStore.PostFormatsError
import org.wordpress.android.fluxc.store.SiteStore.PostFormatsErrorType
import org.wordpress.android.fluxc.utils.AppLogWrapper
import org.wordpress.android.util.AppLog
import rs.wordpress.api.kotlin.WpRequestResult
import uniffi.wp_api.SparseThemeFieldWithViewContext
import uniffi.wp_api.SparseThemeWithViewContext
import uniffi.wp_api.ThemeListParams
import uniffi.wp_api.ThemeStatus
import uniffi.wp_api.ThemeSupports
import uniffi.wp_api.ThemeSupportsData
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The outcome of reading the post formats the site's active theme supports.
 */
sealed interface PostFormatSlugsResult {
    /**
     * [slugs] are the format slugs the active theme declares, `standard` included -- the REST
     * themes endpoint prepends it. Null when the theme declares no post format support at all,
     * which callers are expected to read as "fall back to the standard set" rather than "this site
     * has no post formats": that is also what the XML-RPC path effectively answered, since
     * `wp.getPostFormats` reports every format WordPress knows rather than the theme's.
     */
    data class Success(val slugs: List<String>?) : PostFormatSlugsResult
    data class Failure(val error: PostFormatsError) : PostFormatSlugsResult
}

/**
 * The wordpress-rs client for site-level reads over the site's own REST API, for sites that have
 * no WP.com REST access and so can't go through `SiteRestClient`.
 */
@Singleton
class SiteRsApiRestClient @Inject constructor(
    private val appLogWrapper: AppLogWrapper,
    private val wpApiClientProvider: WpApiClientProvider,
) {
    /**
     * Post formats for the site, in the shape `SiteStore.fetchPostFormats` stores.
     */
    suspend fun fetchPostFormats(site: SiteModel): FetchedPostFormatsPayload =
        when (val result = fetchPostFormatSlugs(site)) {
            is PostFormatSlugsResult.Success -> FetchedPostFormatsPayload(
                site,
                (result.slugs ?: STANDARD_POST_FORMAT_SLUGS).map { postFormatModel(it) }
            )

            is PostFormatSlugsResult.Failure ->
                FetchedPostFormatsPayload(site, emptyList()).apply { error = result.error }
        }

    /**
     * Reads the post formats the site's active theme supports off `wp/v2/themes?status=active`.
     *
     * Core has no endpoint that reports the formats' display names, so only slugs come back; a
     * caller that needs something to show has to label them itself.
     */
    // The catch is deliberately broad: wordpress-rs signals a client it can't build by throwing,
    // and does so as an NPE, a ParseUrlException or a uniffi InternalException depending on cause.
    @Suppress("TooGenericExceptionCaught")
    suspend fun fetchPostFormatSlugs(site: SiteModel): PostFormatSlugsResult {
        val response = try {
            val client = wpApiClientProvider.getWpApiClient(site)
            client.request { requestBuilder ->
                requestBuilder.themes().filterListWithViewContext(
                    ThemeListParams(status = ThemeStatus.Active),
                    listOf(SparseThemeFieldWithViewContext.THEME_SUPPORTS)
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Building the client throws rather than answering with a failed result: a site whose
            // stored application-password credentials couldn't be decrypted has them left null,
            // and wordpress-rs rejects a null username outright. Unhandled, that reaches the
            // store's unsupervised coroutine scope and takes the app down.
            appLogWrapper.e(AppLog.T.API, "fetchPostFormatSlugs threw for ${site.url}: ${e.message}")
            return PostFormatSlugsResult.Failure(
                PostFormatsError(PostFormatsErrorType.GENERIC_ERROR, e.message.orEmpty())
            )
        }
        return when (response) {
            is WpRequestResult.Success ->
                PostFormatSlugsResult.Success(response.response.data.postFormatSlugs())

            else -> {
                // The result itself isn't interpolated: its toString() writes the whole response body.
                val message = (response as? WpRequestResult.WpError)?.errorMessage.orEmpty()
                appLogWrapper.w(AppLog.T.API, "fetchPostFormatSlugs failed for ${site.url}: $message")
                // PostFormatsErrorType has no permission case, so a 401 or a 403 lands here too.
                PostFormatSlugsResult.Failure(PostFormatsError(PostFormatsErrorType.GENERIC_ERROR, message))
            }
        }
    }

    private fun List<SparseThemeWithViewContext>.postFormatSlugs(): List<String>? {
        val slugs = firstOrNull()
            ?.themeSupports
            ?.get(ThemeSupports.Formats)
            ?.let { it as? ThemeSupportsData.VecString }
            ?.v1
            ?.takeIf { it.isNotEmpty() }
            ?: return null
        return (listOf(STANDARD_POST_FORMAT_SLUG) + slugs).distinct()
    }

    private fun postFormatModel(formatSlug: String) = PostFormatModel().apply {
        slug = formatSlug
        displayName = SLUG_TO_DISPLAY_NAME[formatSlug] ?: humanize(formatSlug)
    }

    /**
     * Turns a slug core doesn't know about into something readable, since there is no display name
     * to read for it: `my-own-format` becomes `My Own Format`.
     */
    private fun humanize(formatSlug: String): String =
        formatSlug.split('-', '_')
            .filter { it.isNotEmpty() }
            .joinToString(" ") { word -> word.replaceFirstChar { it.uppercaseChar() } }

    companion object {
        private const val STANDARD_POST_FORMAT_SLUG = "standard"

        /**
         * The formats core supports, labelled as the app's own `post_format_display_names` labels
         * them -- those are untranslated, so this reads the same as the WP.com and XML-RPC paths.
         */
        private val SLUG_TO_DISPLAY_NAME = mapOf(
            STANDARD_POST_FORMAT_SLUG to "Standard",
            "aside" to "Aside",
            "audio" to "Audio",
            "chat" to "Chat",
            "gallery" to "Gallery",
            "image" to "Image",
            "link" to "Link",
            "quote" to "Quote",
            "status" to "Status",
            "video" to "Video",
        )

        private val STANDARD_POST_FORMAT_SLUGS = SLUG_TO_DISPLAY_NAME.keys.toList()
    }
}
