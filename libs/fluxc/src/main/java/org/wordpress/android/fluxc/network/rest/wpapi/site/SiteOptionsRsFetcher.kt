package org.wordpress.android.fluxc.network.rest.wpapi.site

import kotlinx.coroutines.CancellationException
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.fluxc.network.rest.wpapi.rs.WpApiClientProvider
import org.wordpress.android.fluxc.utils.AppLogWrapper
import org.wordpress.android.util.AppLog
import rs.wordpress.api.kotlin.WpApiClient
import rs.wordpress.api.kotlin.WpRequestResult
import uniffi.wp_api.AbilityGetSiteInfoField
import uniffi.wp_api.AbilityGetSiteInfoParams
import uniffi.wp_api.SiteSettingsCommentStatus
import uniffi.wp_api.SparseSiteSettingsFieldWithEditContext
import uniffi.wp_api.SparseThemeFieldWithViewContext
import uniffi.wp_api.ThemeListParams
import uniffi.wp_api.ThemeStatus
import uniffi.wp_api.ThemeSupports
import uniffi.wp_api.ThemeSupportsData
import uniffi.wp_api.UniffiWpApiClient
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The site options a REST-root fetch can't see. Every field is null when this run couldn't determine
 * it -- the endpoint refused the request, the response didn't carry the field, or the site was
 * unreachable -- so callers must read null as "unchanged", never as "off" or "empty".
 */
data class SiteOptions(
    val defaultCommentStatus: String? = null,
    val timezone: String? = null,
    val isFeaturedImageSupported: Boolean? = null,
    val softwareVersion: String? = null
)

/**
 * Reads, over wordpress-rs, the site options that [SiteWPAPIRestClient]'s REST-root fetch leaves out
 * but `wp.getOptions` used to provide.
 *
 * Every read needs a capability the signed-in user may not have -- `manage_options` for
 * `/wp/v2/settings` and for the `core/get-site-info` ability, and theme access for `/wp/v2/themes` --
 * and they're requested independently so that one being refused doesn't cost us the others.
 *
 * `software_version` is the one that took a REST API to catch up with `wp.getOptions`: core publishes
 * its own version nowhere under `/wp/v2`, and until WordPress 6.9 there was no REST equivalent at all.
 * 6.9 added the Abilities API, whose `core/get-site-info` ability returns it -- see
 * [fetchSoftwareVersion].
 */
@Singleton
class SiteOptionsRsFetcher @Inject constructor(
    private val wpApiClientProvider: WpApiClientProvider,
    private val appLogWrapper: AppLogWrapper
) {
    /**
     * @param namespaces the REST API root's `namespaces`, when this run read them. Only used to decide
     * whether the site is new enough to be asked for its WordPress version; null skips that one read
     * rather than guessing, so a thin root response costs us the version and nothing else.
     */
    suspend fun fetch(site: SiteModel, namespaces: List<String>? = null): SiteOptions {
        // Always the application-password client: getWpApiClient routes a WPCom-flagged row through
        // the WP.com REST proxy, which doesn't serve the site's own settings endpoint.
        val client = wpApiClientProvider.getApplicationPasswordClient(site)
        val settings = fetchSettings(client)
        return SiteOptions(
            defaultCommentStatus = settings?.defaultCommentStatus?.let { commentStatusSlug(it) },
            // The settings endpoint reports an Olson name ("Europe/Madrid"), which the REST root's
            // numeric gmt_offset can't express. SiteUtils.getNormalizedTimezone accepts both, and the
            // Olson name is the DST-correct one -- the numeric offset is what caused CMM-1095.
            timezone = settings?.timezone?.takeIf { it.isNotEmpty() },
            isFeaturedImageSupported = fetchPostThumbnailsSupport(client),
            softwareVersion = fetchSoftwareVersion(client, namespaces)
        )
    }

    /**
     * Reads the site's WordPress version -- [SiteModel.getSoftwareVersion] -- over REST.
     *
     * WordPress 6.9's Abilities API is the only place the REST API publishes it. Nothing under `/wp/v2`
     * carries it, which is why this used to need a `wp.getOptions` round trip over XML-RPC, and why a
     * site whose host blocks XML-RPC never recorded one at all. See CMM-2940.
     *
     * Gated on the `wp-abilities/v1` namespace, which the REST root reports from 6.9 onwards and the
     * root fetch already asks for, so deciding not to ask costs no request. The namespace is not a
     * guarantee the ability is there -- a plugin can unregister a core ability, and the standalone
     * Abilities API feature plugin can register the namespace on an older core with nothing behind it --
     * so a refusal is read as "unknown" and returns null, leaving whatever the row already records
     * alone. The ability also needs `manage_options`, so it returns null for a non-administrator.
     */
    private suspend fun fetchSoftwareVersion(client: WpApiClient, namespaces: List<String>?): String? {
        if (!supportsSiteInfoAbility(namespaces)) return null
        return request(client, "WordPress version") {
            it.abilities().runGetSiteInfo(
                AbilityGetSiteInfoParams(fields = listOf(AbilityGetSiteInfoField.VERSION))
            )
        }?.data?.version?.takeIf { it.isNotEmpty() }
    }

    private suspend fun fetchSettings(client: WpApiClient) = request(client, "site settings") {
        it.siteSettings().filterRetrieveWithEditContext(
            listOf(
                SparseSiteSettingsFieldWithEditContext.DEFAULT_COMMENT_STATUS,
                SparseSiteSettingsFieldWithEditContext.TIMEZONE
            )
        )
    }?.data

    private suspend fun fetchPostThumbnailsSupport(client: WpApiClient): Boolean? {
        val themes = request(client, "active theme supports") {
            it.themes().filterListWithViewContext(
                ThemeListParams(status = ThemeStatus.Active),
                listOf(SparseThemeFieldWithViewContext.THEME_SUPPORTS)
            )
        }?.data ?: return null
        return postThumbnailsSupport(themes.firstOrNull()?.themeSupports)
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun <T> request(
        client: WpApiClient,
        what: String,
        block: suspend (UniffiWpApiClient) -> T
    ): T? = try {
        when (val result = client.request(block)) {
            is WpRequestResult.Success -> result.response
            else -> {
                val message = (result as? WpRequestResult.WpError<*>)?.errorMessage
                appLogWrapper.d(AppLog.T.API, "$TAG: couldn't read $what: $message")
                null
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        appLogWrapper.d(AppLog.T.API, "$TAG: couldn't read $what: ${e.message}")
        null
    }

    companion object {
        private const val TAG = "SiteOptionsRsFetcher"
        private const val ABILITIES_NAMESPACE = "wp-abilities/v1"

        /**
         * Whether the site is worth asking for its WordPress version. The REST root reports
         * `wp-abilities/v1` from WordPress 6.9, the release that added the Abilities API and the
         * `core/get-site-info` ability behind it.
         *
         * An absent list is read as "don't ask" rather than "ask anyway": it means this run never read
         * the root's `namespaces`, and a request that would answer `rest_no_route` on every pre-6.9
         * site is one the routing exists to avoid. The version is the only read that depends on this,
         * so nothing else is lost by being wrong.
         */
        internal fun supportsSiteInfoAbility(namespaces: List<String>?): Boolean =
            namespaces?.contains(ABILITIES_NAMESPACE) == true
        private const val COMMENT_STATUS_OPEN = "open"
        private const val COMMENT_STATUS_CLOSED = "closed"

        /**
         * Whether the active theme supports featured images. Core sends `post-thumbnails` either as a
         * boolean or as the list of post types it applies to, so both shapes count. An absent key is
         * read as unknown rather than as unsupported: guessing "unsupported" would switch the editor's
         * featured-image controls off, which is the worse way to be wrong.
         */
        internal fun postThumbnailsSupport(
            themeSupports: Map<ThemeSupports, ThemeSupportsData>?
        ): Boolean? = when (val support = themeSupports?.get(ThemeSupports.PostThumbnails)) {
            is ThemeSupportsData.Bool -> support.v1
            is ThemeSupportsData.VecString -> support.v1.isNotEmpty()
            else -> null
        }

        internal fun commentStatusSlug(status: SiteSettingsCommentStatus): String? = when (status) {
            is SiteSettingsCommentStatus.Open -> COMMENT_STATUS_OPEN
            is SiteSettingsCommentStatus.Closed -> COMMENT_STATUS_CLOSED
            is SiteSettingsCommentStatus.Custom -> status.v1.takeIf { it.isNotEmpty() }
            else -> null
        }
    }
}
