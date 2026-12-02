package org.wordpress.android.ui.posts

import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.junit.MockitoJUnitRunner
import org.mockito.kotlin.whenever
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.ui.prefs.AppPrefsWrapper
import org.wordpress.android.ui.prefs.experimentalfeatures.ExperimentalFeatures
import org.wordpress.android.ui.prefs.experimentalfeatures.ExperimentalFeatures.Feature
import org.wordpress.android.util.config.GutenbergKitFeature

@RunWith(MockitoJUnitRunner.Silent::class)
class GutenbergKitFeatureCheckerTest {
    @Mock
    private lateinit var experimentalFeatures: ExperimentalFeatures

    @Mock
    private lateinit var gutenbergKitFeature: GutenbergKitFeature

    @Mock
    private lateinit var appPrefsWrapper: AppPrefsWrapper

    private lateinit var featureChecker: GutenbergKitFeatureChecker

    private val site = SiteModel().apply { url = SITE_URL }

    @Before
    fun setUp() {
        featureChecker = GutenbergKitFeatureChecker(experimentalFeatures, gutenbergKitFeature, appPrefsWrapper)
    }

    private fun setupFeatureFlags(
        experimentalBlockEditor: Boolean = false,
        gutenbergKitEnabled: Boolean = false,
        siteSwitchedBack: Boolean = false,
    ) {
        whenever(experimentalFeatures.isEnabled(Feature.EXPERIMENTAL_BLOCK_EDITOR))
            .thenReturn(experimentalBlockEditor)
        whenever(gutenbergKitFeature.isEnabled()).thenReturn(gutenbergKitEnabled)
        whenever(appPrefsWrapper.isGutenbergKitSiteSwitchedBack(SITE_URL)).thenReturn(siteSwitchedBack)
    }

    @Test
    fun `getFeatureState reports each input`() {
        setupFeatureFlags(experimentalBlockEditor = true, gutenbergKitEnabled = false, siteSwitchedBack = true)

        val featureState = featureChecker.getFeatureState(site)

        assertThat(featureState.isExperimentalBlockEditorEnabled).isTrue()
        assertThat(featureState.isGutenbergKitFeatureEnabled).isFalse()
        assertThat(featureState.isSiteSwitchedBack).isTrue()
    }

    @Test
    fun `remote flag enables GutenbergKit when no site is given`() {
        setupFeatureFlags(gutenbergKitEnabled = true)

        assertThat(featureChecker.isGutenbergKitEnabled()).isTrue()
    }

    @Test
    fun `experimental flag enables GutenbergKit when no site is given and remote flag is off`() {
        setupFeatureFlags(experimentalBlockEditor = true)

        assertThat(featureChecker.isGutenbergKitEnabled()).isTrue()
    }

    @Test
    fun `site without a URL ignores switch-back storage`() {
        setupFeatureFlags(gutenbergKitEnabled = true)

        assertThat(featureChecker.isGutenbergKitEnabled(SiteModel())).isTrue()
    }

    @Test
    fun `isGutenbergKitRemoteFeatureEnabled mirrors the remote flag`() {
        setupFeatureFlags(gutenbergKitEnabled = true)

        assertThat(featureChecker.isGutenbergKitRemoteFeatureEnabled()).isTrue()
    }

    @Test
    fun `rollout falls back for a self-hosted site without an application password`() {
        setupFeatureFlags(gutenbergKitEnabled = true)

        assertThat(featureChecker.shouldFallBackForMissingApplicationPassword(site)).isTrue()
    }

    @Test
    fun `rollout does not fall back for a self-hosted site with an application password`() {
        setupFeatureFlags(gutenbergKitEnabled = true)
        val siteWithPassword = SiteModel().apply {
            url = SITE_URL
            apiRestUsernamePlain = "user"
            apiRestPasswordPlain = "password"
        }

        assertThat(featureChecker.shouldFallBackForMissingApplicationPassword(siteWithPassword)).isFalse()
    }

    @Test
    fun `rollout does not fall back for a Simple WP-com site`() {
        setupFeatureFlags(gutenbergKitEnabled = true)
        val simpleSite = SiteModel().apply {
            url = SITE_URL
            setIsWPCom(true)
        }

        assertThat(featureChecker.shouldFallBackForMissingApplicationPassword(simpleSite)).isFalse()
    }

    @Test
    fun `rollout falls back for an Atomic site without an application password`() {
        setupFeatureFlags(gutenbergKitEnabled = true)
        val atomicSite = SiteModel().apply {
            url = SITE_URL
            setIsJetpackConnected(true)
            setIsWPComAtomic(true)
        }

        assertThat(featureChecker.shouldFallBackForMissingApplicationPassword(atomicSite)).isTrue()
    }

    @Test
    fun `experimental testers are not kept off GutenbergKit for a missing application password`() {
        setupFeatureFlags(experimentalBlockEditor = true, gutenbergKitEnabled = false)

        assertThat(featureChecker.shouldFallBackForMissingApplicationPassword(site)).isFalse()
    }

    @Test
    fun `editor routing follows the remote flag, experimental flag and switch-back choice`() {
        val cases = listOf(
            // Flag off: per-site choices are ignored; only the experimental toggle forces GutenbergKit.
            Case(flag = false, experimental = false, choice = Choice.NONE, expected = false),
            Case(flag = false, experimental = false, choice = Choice.SWITCHED_BACK, expected = false),
            Case(flag = false, experimental = true, choice = Choice.NONE, expected = true),
            Case(flag = false, experimental = true, choice = Choice.SWITCHED_BACK, expected = true),
            // Flag on: GutenbergKit is the default unless the user switched the site back.
            Case(flag = true, experimental = false, choice = Choice.NONE, expected = true),
            Case(flag = true, experimental = false, choice = Choice.SWITCHED_BACK, expected = false),
            Case(flag = true, experimental = true, choice = Choice.NONE, expected = true),
            Case(flag = true, experimental = true, choice = Choice.SWITCHED_BACK, expected = false),
        )

        cases.forEach { case ->
            setupFeatureFlags(
                experimentalBlockEditor = case.experimental,
                gutenbergKitEnabled = case.flag,
                siteSwitchedBack = case.choice == Choice.SWITCHED_BACK,
            )

            assertThat(featureChecker.isGutenbergKitEnabled(site))
                .withFailMessage("Case $case")
                .isEqualTo(case.expected)
        }
    }

    private enum class Choice { NONE, SWITCHED_BACK }

    private data class Case(
        val flag: Boolean,
        val experimental: Boolean,
        val choice: Choice,
        val expected: Boolean,
    )

    companion object {
        private const val SITE_URL = "https://example.com"
    }
}
