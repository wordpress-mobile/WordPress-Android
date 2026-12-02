package org.wordpress.android.ui.posts

import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.ui.prefs.AppPrefsWrapper
import org.wordpress.android.ui.prefs.experimentalfeatures.ExperimentalFeatures
import org.wordpress.android.ui.prefs.experimentalfeatures.ExperimentalFeatures.Feature
import org.wordpress.android.util.config.GutenbergKitFeature
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Centralized utility for checking if GutenbergKit feature is enabled.
 * This consolidates the logic that was previously duplicated across multiple classes.
 */
@Singleton
class GutenbergKitFeatureChecker @Inject constructor(
    private val experimentalFeatures: ExperimentalFeatures,
    private val gutenbergKitFeature: GutenbergKitFeature,
    private val appPrefsWrapper: AppPrefsWrapper
) {
    /**
     * Data class containing the state of all GutenbergKit-related feature flags.
     */
    data class FeatureState(
        val isExperimentalBlockEditorEnabled: Boolean,
        val isGutenbergKitFeatureEnabled: Boolean,
        val isSiteSwitchedBack: Boolean = false
    ) {
        /**
         * Determines if GutenbergKit should replace Gutenberg Mobile for editor routing.
         *
         * Resolution:
         * 1. Remote `gutenberg_kit` flag on: GutenbergKit is the default, unless the user switched
         *    this site back to the previous editor (announcement sheet or Site Settings).
         * 2. Flag off: only the local experimental toggle enables GutenbergKit, and per-site
         *    choices are ignored.
         *
         * The remote flag decides so the rollout can move users in percentage steps, and turning
         * it off acts as a kill switch that saved choices can't defeat. The experimental toggle
         * keeps GutenbergKit reachable for testers while the flag is off.
         */
        val isGutenbergKitEnabled: Boolean
            get() = if (isGutenbergKitFeatureEnabled) !isSiteSwitchedBack else isExperimentalBlockEditorEnabled
    }

    /**
     * Gets the current state of all GutenbergKit-related feature flags for the given site (if any).
     */
    @JvmOverloads
    fun getFeatureState(site: SiteModel? = null): FeatureState {
        return FeatureState(
            isExperimentalBlockEditorEnabled = experimentalFeatures.isEnabled(Feature.EXPERIMENTAL_BLOCK_EDITOR),
            isGutenbergKitFeatureEnabled = gutenbergKitFeature.isEnabled(),
            isSiteSwitchedBack = site?.url?.let { appPrefsWrapper.isGutenbergKitSiteSwitchedBack(it) } ?: false
        )
    }

    /**
     * Determines if GutenbergKit is enabled based on feature flags and the site's switch-back choice.
     */
    @JvmOverloads
    fun isGutenbergKitEnabled(site: SiteModel? = null): Boolean {
        return getFeatureState(site).isGutenbergKitEnabled
    }

    /**
     * Whether the remote rollout flag is on (also controls the notice and Site Settings toggle).
     */
    fun isGutenbergKitRemoteFeatureEnabled(): Boolean = gutenbergKitFeature.isEnabled()

    /**
     * Whether the rollout should keep [site] on the previous editor because GutenbergKit can't sign in to it
     * yet. GutenbergKit requires an application password on non-Simple sites; until the rollout ends, those
     * sites aren't sent to its "application password required" screen. Experimental testers still are.
     */
    fun shouldFallBackForMissingApplicationPassword(site: SiteModel): Boolean =
        gutenbergKitFeature.isEnabled() && !canAuthenticate(site)

    companion object {
        /**
         * Whether GutenbergKit can authenticate to [site]: Simple WP.com sites ([SiteModel.isWPCom]) use the
         * account token; every other site, Atomic included, needs an application password.
         */
        @JvmStatic
        fun canAuthenticate(site: SiteModel): Boolean = site.isWPCom || site.isUsingSelfHostedRestApi
    }
}
