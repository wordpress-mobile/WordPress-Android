package org.wordpress.android.ui.posts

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
    appPrefsWrapper: AppPrefsWrapper
) {
    init {
        appPrefsWrapper.migrateGutenbergKitSiteOverrides()
    }

    /**
     * Data class containing the state of all GutenbergKit-related feature flags.
     */
    data class FeatureState(
        val isExperimentalBlockEditorEnabled: Boolean,
        val isGutenbergKitFeatureEnabled: Boolean
    ) {
        /**
         * Determines if GutenbergKit should be used for editor routing. Only the experimental flag
         * (set in Experimental Features or by the announcement sheet's "Activate") counts.
         *
         * The remote `gutenberg_kit` feature flag is deliberately NOT part of editor routing
         * — it only gates the visibility of the announcement bottom sheet. This lets us roll out
         * the announcement to a percentage of users without simultaneously flipping the default
         * editor. When we're ready to make GutenbergKit the default for everyone, the change is a
         * one-line edit here.
         */
        val isGutenbergKitEnabled: Boolean
            get() = isExperimentalBlockEditorEnabled
    }

    /**
     * Gets the current state of all GutenbergKit-related feature flags.
     */
    fun getFeatureState(): FeatureState {
        return FeatureState(
            isExperimentalBlockEditorEnabled = experimentalFeatures.isEnabled(Feature.EXPERIMENTAL_BLOCK_EDITOR),
            isGutenbergKitFeatureEnabled = gutenbergKitFeature.isEnabled()
        )
    }

    fun isGutenbergKitEnabled(): Boolean = getFeatureState().isGutenbergKitEnabled

    /**
     * Whether the user-facing remote feature flag is on (controls opt-in surfaces).
     */
    fun isGutenbergKitRemoteFeatureEnabled(): Boolean = gutenbergKitFeature.isEnabled()
}
