package org.wordpress.android.ui.posts

import org.wordpress.android.datasets.SiteSettingsProvider
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.ui.prefs.AppPrefsWrapper
import org.wordpress.android.ui.prefs.experimentalfeatures.ExperimentalFeatures
import org.wordpress.android.ui.prefs.experimentalfeatures.ExperimentalFeatures.Feature
import java.time.Clock
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Owns the decisions for the GutenbergKit announcement bottom sheet. Pure logic so it is
 * unit-testable; the fragment only calls into it.
 *
 * "Activate" turns on the global experimental block editor flag and records that the user has
 * decided, so the sheet never returns even if they later turn the flag off in Experimental
 * Features. "Maybe later" defers the announcement for one week per-site.
 */
@Singleton
class GutenbergKitAnnouncementController @Inject constructor(
    private val gutenbergKitFeatureChecker: GutenbergKitFeatureChecker,
    private val siteSettingsProvider: SiteSettingsProvider,
    private val experimentalFeatures: ExperimentalFeatures,
    private val appPrefsWrapper: AppPrefsWrapper,
    private val clock: Clock,
) {
    @Suppress("ReturnCount")
    fun shouldShowAnnouncement(site: SiteModel): Boolean {
        // The deferral pref is keyed by URL, so a site without one would
        // loop the announcement on every resume (writes would no-op via TextUtils.isEmpty).
        if (site.url.isNullOrEmpty()) return false
        if (!gutenbergKitFeatureChecker.isGutenbergKitRemoteFeatureEnabled()) return false
        if (!siteSettingsProvider.isBlockEditorDefault(site)) return false
        if (appPrefsWrapper.getGutenbergKitAnnouncementDecided()) return false
        if (experimentalFeatures.isEnabled(Feature.EXPERIMENTAL_BLOCK_EDITOR)) return false
        return clock.millis() >= appPrefsWrapper.getGutenbergKitAnnouncementDeferredUntil(site.url)
    }

    fun onActivate() {
        experimentalFeatures.setEnabled(Feature.EXPERIMENTAL_BLOCK_EDITOR, true)
        appPrefsWrapper.setGutenbergKitAnnouncementDecided(true)
    }

    fun onMaybeLater(site: SiteModel) {
        appPrefsWrapper.setGutenbergKitAnnouncementDeferredUntil(
            site.url,
            clock.millis() + DEFER_DURATION_MILLIS
        )
    }

    companion object {
        val DEFER_DURATION_MILLIS: Long = TimeUnit.DAYS.toMillis(7)
    }
}
