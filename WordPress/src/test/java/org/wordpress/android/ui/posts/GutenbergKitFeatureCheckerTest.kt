package org.wordpress.android.ui.posts

import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.junit.MockitoJUnitRunner
import org.mockito.kotlin.whenever
import org.wordpress.android.ui.prefs.AppPrefsWrapper
import org.wordpress.android.ui.prefs.experimentalfeatures.ExperimentalFeatures
import org.wordpress.android.ui.prefs.experimentalfeatures.ExperimentalFeatures.Feature
import org.wordpress.android.util.config.GutenbergKitFeature

@RunWith(MockitoJUnitRunner::class)
class GutenbergKitFeatureCheckerTest {
    @Mock
    private lateinit var experimentalFeatures: ExperimentalFeatures

    @Mock
    private lateinit var gutenbergKitFeature: GutenbergKitFeature

    @Mock
    private lateinit var appPrefsWrapper: AppPrefsWrapper

    private lateinit var featureChecker: GutenbergKitFeatureChecker

    @Before
    fun setUp() {
        featureChecker = GutenbergKitFeatureChecker(experimentalFeatures, gutenbergKitFeature, appPrefsWrapper)
    }

    private fun setupFeatureFlags(
        experimentalBlockEditor: Boolean = false,
        gutenbergKitEnabled: Boolean = false,
    ) {
        whenever(experimentalFeatures.isEnabled(Feature.EXPERIMENTAL_BLOCK_EDITOR))
            .thenReturn(experimentalBlockEditor)
        whenever(gutenbergKitFeature.isEnabled()).thenReturn(gutenbergKitEnabled)
    }

    // ===== Feature State Tests =====

    @Test
    fun `getFeatureState returns correct individual flag values when all flags are false`() {
        setupFeatureFlags(experimentalBlockEditor = false, gutenbergKitEnabled = false)

        val featureState = featureChecker.getFeatureState()

        assertThat(featureState.isExperimentalBlockEditorEnabled).isFalse()
        assertThat(featureState.isGutenbergKitFeatureEnabled).isFalse()
        assertThat(featureState.isGutenbergKitEnabled).isFalse()
    }

    @Test
    fun `getFeatureState returns correct values for mixed flag states`() {
        setupFeatureFlags(experimentalBlockEditor = true, gutenbergKitEnabled = false)

        val featureState = featureChecker.getFeatureState()

        assertThat(featureState.isExperimentalBlockEditorEnabled).isTrue()
        assertThat(featureState.isGutenbergKitFeatureEnabled).isFalse()
        assertThat(featureState.isGutenbergKitEnabled).isTrue()
    }

    // ===== Editor-routing Logic Tests =====

    @Test
    fun `isGutenbergKitEnabled returns true when experimental block editor is enabled`() {
        setupFeatureFlags(experimentalBlockEditor = true, gutenbergKitEnabled = false)

        assertThat(featureChecker.isGutenbergKitEnabled()).isTrue()
    }

    @Test
    fun `remote feature flag alone does not enable GutenbergKit for editor routing`() {
        // The remote `gutenberg_kit` flag only gates the announcement's visibility. Editor routing
        // requires the experimental flag.
        setupFeatureFlags(experimentalBlockEditor = false, gutenbergKitEnabled = true)

        assertThat(featureChecker.isGutenbergKitEnabled()).isFalse()
    }

    @Test
    fun `isGutenbergKitEnabled returns true when experimental flag is on regardless of remote flag`() {
        setupFeatureFlags(experimentalBlockEditor = true, gutenbergKitEnabled = true)

        assertThat(featureChecker.isGutenbergKitEnabled()).isTrue()
    }

    @Test
    fun `isGutenbergKitEnabled returns false when all flags are disabled`() {
        setupFeatureFlags(experimentalBlockEditor = false, gutenbergKitEnabled = false)

        assertThat(featureChecker.isGutenbergKitEnabled()).isFalse()
    }
}
