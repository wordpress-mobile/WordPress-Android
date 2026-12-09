package org.wordpress.android.ui.posts

import org.wordpress.android.analytics.AnalyticsTracker.Stat
import org.wordpress.android.datasets.SiteSettingsProvider
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.ui.prefs.AppPrefsWrapper
import org.wordpress.android.util.SiteUtilsWrapper
import org.wordpress.android.util.analytics.AnalyticsTrackerWrapper
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Owns the decisions for the "you're on the new editor" notice and the per-site switch-back
 * choice. Pure logic so it is unit-testable; the fragment and Site Settings only call into it.
 *
 * The notice is shown once per site, the first time GutenbergKit is that site's default editor.
 * Switching back is the only per-site choice: with the remote flag on, GutenbergKit is the default.
 */
@Singleton
class GutenbergKitAnnouncementController @Inject constructor(
    private val gutenbergKitFeatureChecker: GutenbergKitFeatureChecker,
    private val siteSettingsProvider: SiteSettingsProvider,
    private val appPrefsWrapper: AppPrefsWrapper,
    private val siteUtilsWrapper: SiteUtilsWrapper,
    private val analyticsTrackerWrapper: AnalyticsTrackerWrapper,
) {
    /** Where the user changed the per-site editor choice, sent as the `source` tracking property. */
    enum class Source {
        DEFAULT_NOTICE,
        SITE_SETTINGS,
    }

    @Suppress("ReturnCount")
    fun shouldShowAnnouncement(site: SiteModel): Boolean {
        // The per-site prefs are keyed by URL, so a site without one would show the notice on
        // every resume (writes would no-op via TextUtils.isEmpty).
        if (site.url.isNullOrEmpty()) return false
        if (!gutenbergKitFeatureChecker.isGutenbergKitRemoteFeatureEnabled()) return false
        if (isEditorSettingPending(site)) return false
        // Routing keeps these sites on the previous editor, so the notice would be untrue for them.
        if (gutenbergKitFeatureChecker.shouldFallBackForMissingApplicationPassword(site)) return false
        if (!siteSettingsProvider.isBlockEditorDefault(site)) return false
        if (appPrefsWrapper.isGutenbergKitSiteSwitchedBack(site.url)) return false
        return !appPrefsWrapper.isGutenbergKitDefaultNoticeShown(site.url)
    }

    /**
     * After login, non-Simple sites reached through the WP.com REST API have an empty editor setting until
     * it's fetched, and empty reads as the block editor. Wait so classic-editor sites don't get the notice;
     * it's re-checked on the next My Site resume. Other sites never fetch it, so empty is final for them.
     */
    private fun isEditorSettingPending(site: SiteModel): Boolean =
        site.mobileEditor.isNullOrEmpty() && site.isUsingWpComRestApi && !site.isWPComSimpleSite

    /**
     * Whether the user can reach the Site Settings switch to change this choice later, so the notice
     * only points there when it exists. Mirrors SiteListItemBuilder.buildSiteSettingsItemIfAvailable.
     */
    fun canChangeInSiteSettings(site: SiteModel): Boolean =
        site.hasCapabilityManageOptions || !siteUtilsWrapper.isAccessedViaWPComRest(site)

    fun onNoticeShown(site: SiteModel) =
        analyticsTrackerWrapper.track(Stat.GUTENBERG_KIT_DEFAULT_NOTICE_SHOWN, site)

    fun onGotIt(site: SiteModel) =
        analyticsTrackerWrapper.track(Stat.GUTENBERG_KIT_DEFAULT_NOTICE_GOT_IT_TAPPED, site)

    fun onNoticeDismissed(site: SiteModel) = appPrefsWrapper.setGutenbergKitDefaultNoticeShown(site.url)

    fun onSwitchBack(site: SiteModel) = setUseGutenbergKit(site, false, Source.DEFAULT_NOTICE)

    /**
     * Records the user's per-site editor choice (from the notice or Site Settings). Any explicit
     * choice also counts as having seen the notice, so it won't appear after the user decides.
     */
    fun setUseGutenbergKit(site: SiteModel, enabled: Boolean, source: Source) {
        appPrefsWrapper.setGutenbergKitSiteSwitchedBack(site.url, !enabled)
        appPrefsWrapper.setGutenbergKitDefaultNoticeShown(site.url)
        analyticsTrackerWrapper.track(
            if (enabled) Stat.GUTENBERG_KIT_ENABLED else Stat.GUTENBERG_KIT_DISABLED,
            site,
            mapOf(SOURCE_KEY to source.name.lowercase(Locale.ROOT))
        )
    }

    companion object {
        private const val SOURCE_KEY = "source"
    }
}
