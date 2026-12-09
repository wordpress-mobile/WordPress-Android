package org.wordpress.android.ui.posts

import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.wordpress.android.analytics.AnalyticsTracker
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.fluxc.store.PostStore
import org.wordpress.android.fluxc.store.SiteStore
import org.wordpress.android.util.SiteUtils
import org.wordpress.android.util.analytics.AnalyticsTrackerWrapper
import org.wordpress.android.util.config.AppConfig

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class EditorLauncherQuickPressTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val gutenbergKitFeatureChecker: GutenbergKitFeatureChecker = mock()
    private val analyticsTrackerWrapper: AnalyticsTrackerWrapper = mock()
    private val siteStore: SiteStore = mock()
    private val postStore: PostStore = mock()
    private val appConfig: AppConfig = mock()

    private val site = SiteModel().apply {
        id = SITE_LOCAL_ID
        url = "https://example.com"
        mobileEditor = SiteUtils.GB_EDITOR_NAME
    }

    private lateinit var editorLauncher: EditorLauncher

    @Before
    fun setUp() {
        editorLauncher = EditorLauncher(
            gutenbergKitFeatureChecker, analyticsTrackerWrapper, siteStore, postStore, appConfig
        )
        whenever(appConfig.hasLoadedStoredFeatureFlags()).thenReturn(true)
        setGutenbergKitEnabled(true)
    }

    @Test
    fun `redirects a shortcut pinned to the previous editor once GutenbergKit is chosen`() {
        val redirect = editorLauncher.createQuickPressRedirectIntent(
            context, quickPressIntent(), site, EditPostActivity::class.java
        )

        assertThat(redirect?.component?.className).isEqualTo(GutenbergKitActivity::class.java.name)
    }

    @Test
    fun `redirects a shortcut pinned to GutenbergKit once GutenbergKit is turned off`() {
        setGutenbergKitEnabled(false)

        val redirect = editorLauncher.createQuickPressRedirectIntent(
            context, quickPressIntent(), site, GutenbergKitActivity::class.java
        )

        assertThat(redirect?.component?.className).isEqualTo(EditPostActivity::class.java.name)
    }

    @Test
    fun `redirects a shortcut pinned to GutenbergKit once the site uses the classic editor`() {
        site.mobileEditor = SiteUtils.AZTEC_EDITOR_NAME

        val redirect = editorLauncher.createQuickPressRedirectIntent(
            context, quickPressIntent(), site, GutenbergKitActivity::class.java
        )

        assertThat(redirect?.component?.className).isEqualTo(EditPostActivity::class.java.name)
    }

    @Test
    fun `keeps the launch when the current editor is still the chosen one`() {
        val redirect = editorLauncher.createQuickPressRedirectIntent(
            context, quickPressIntent(), site, GutenbergKitActivity::class.java
        )

        assertThat(redirect).isNull()
    }

    @Test
    fun `keeps the pinned editor while stored feature flags are still loading`() {
        val intent = quickPressIntent()
        clearInvocations(analyticsTrackerWrapper)
        whenever(appConfig.hasLoadedStoredFeatureFlags()).thenReturn(false)
        setGutenbergKitEnabled(false)

        val redirect = editorLauncher.createQuickPressRedirectIntent(
            context, intent, site, GutenbergKitActivity::class.java
        )

        assertThat(redirect).isNull()
        verifyNoInteractions(analyticsTrackerWrapper)
    }

    @Test
    fun `redirect keeps the shortcut extras and action`() {
        val original = quickPressIntent()

        val redirect = editorLauncher.createQuickPressRedirectIntent(
            context, original, site, EditPostActivity::class.java
        )!!

        assertThat(redirect.action).isEqualTo(Intent.ACTION_MAIN)
        assertThat(redirect.getBooleanExtra(EditorConstants.EXTRA_IS_QUICKPRESS, false)).isTrue()
        assertThat(redirect.getIntExtra(EditorConstants.EXTRA_QUICKPRESS_BLOG_ID, -1)).isEqualTo(SITE_LOCAL_ID)
        assertThat(redirect.getBooleanExtra(EditorLauncher.EXTRA_LAUNCHED_VIA_EDITOR_LAUNCHER, false)).isTrue()
    }

    @Test
    fun `redirect keeps the shortcut's flags so a repeat tap replaces the editor it opened`() {
        val original = quickPressIntent()

        val redirect = editorLauncher.createQuickPressRedirectIntent(
            context, original, site, EditPostActivity::class.java
        )!!

        assertThat(redirect.flags).isEqualTo(original.flags)
        assertThat(redirect.flags and Intent.FLAG_ACTIVITY_CLEAR_TOP).isEqualTo(Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }

    @Test
    fun `does not route a launch that was already redirected`() {
        val redirect = editorLauncher.createQuickPressRedirectIntent(
            context, quickPressIntent(), site, EditPostActivity::class.java
        )!!
        setGutenbergKitEnabled(false)

        val secondRedirect = editorLauncher.createQuickPressRedirectIntent(
            context, redirect, site, GutenbergKitActivity::class.java
        )

        assertThat(secondRedirect).isNull()
    }

    @Test
    fun `ignores launches that are not QuickPress`() {
        val intent = Intent().putExtra(EditorConstants.EXTRA_QUICKPRESS_BLOG_ID, SITE_LOCAL_ID)

        val redirect = editorLauncher.createQuickPressRedirectIntent(
            context, intent, site, EditPostActivity::class.java
        )

        assertThat(redirect).isNull()
        verifyNoInteractions(analyticsTrackerWrapper)
    }

    @Test
    fun `ignores QuickPress launches for an existing post`() {
        val intent = quickPressIntent().putExtra(EditorConstants.EXTRA_POST_LOCAL_ID, 1)

        val redirect = editorLauncher.createQuickPressRedirectIntent(
            context, intent, site, EditPostActivity::class.java
        )

        assertThat(redirect).isNull()
    }

    @Test
    fun `tracks the routing decision for a QuickPress launch`() {
        val intent = quickPressIntent()
        clearInvocations(analyticsTrackerWrapper)

        editorLauncher.createQuickPressRedirectIntent(context, intent, site, GutenbergKitActivity::class.java)

        verify(analyticsTrackerWrapper).track(
            AnalyticsTracker.Stat.EDITOR_LAUNCHER,
            site,
            mapOf("will_use_gutenberg_kit" to true)
        )
    }

    private fun setGutenbergKitEnabled(enabled: Boolean) {
        whenever(gutenbergKitFeatureChecker.getFeatureState(anyOrNull())).thenReturn(
            GutenbergKitFeatureChecker.FeatureState(
                isExperimentalBlockEditorEnabled = false,
                isGutenbergKitFeatureEnabled = enabled
            )
        )
        whenever(gutenbergKitFeatureChecker.shouldFallBackForMissingApplicationPassword(any())).thenReturn(false)
    }

    /** Mirrors the intent AddQuickPressShortcutActivity pins to the home screen. */
    private fun quickPressIntent(): Intent {
        val params = EditorLauncherParams.Builder.forQuickPressBlogId(SITE_LOCAL_ID).isQuickPress(true).build()
        whenever(siteStore.getSiteByLocalId(SITE_LOCAL_ID)).thenReturn(site)
        return editorLauncher.createEditorIntent(context, params).apply {
            action = Intent.ACTION_MAIN
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
    }

    companion object {
        private const val SITE_LOCAL_ID = 7
    }
}
