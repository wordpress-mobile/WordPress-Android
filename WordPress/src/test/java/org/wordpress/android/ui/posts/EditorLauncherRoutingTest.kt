package org.wordpress.android.ui.posts

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.wordpress.android.fluxc.model.PostModel
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.fluxc.store.PostStore
import org.wordpress.android.fluxc.store.SiteStore
import org.wordpress.android.util.SiteUtils
import org.wordpress.android.util.analytics.AnalyticsTrackerWrapper
import org.wordpress.android.util.config.AppConfig

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class EditorLauncherRoutingTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val gutenbergKitFeatureChecker: GutenbergKitFeatureChecker = mock()
    private val analyticsTrackerWrapper: AnalyticsTrackerWrapper = mock()
    private val siteStore: SiteStore = mock()
    private val postStore: PostStore = mock()
    private val appConfig: AppConfig = mock()

    private val site = SiteModel().apply {
        id = SITE_LOCAL_ID
        url = "https://example.com"
    }

    private lateinit var editorLauncher: EditorLauncher

    @Before
    fun setUp() {
        editorLauncher = EditorLauncher(
            gutenbergKitFeatureChecker, analyticsTrackerWrapper, siteStore, postStore, appConfig
        )
        whenever(gutenbergKitFeatureChecker.getFeatureState(anyOrNull())).thenReturn(
            GutenbergKitFeatureChecker.FeatureState(
                isExperimentalBlockEditorEnabled = false,
                isGutenbergKitFeatureEnabled = true
            )
        )
        whenever(gutenbergKitFeatureChecker.shouldFallBackForMissingApplicationPassword(any())).thenReturn(false)
    }

    @Test
    fun `opens a local draft with blocks in GutenbergKit when the block editor setting is off`() {
        site.mobileEditor = SiteUtils.AZTEC_EDITOR_NAME

        assertThat(editorFor(localDraft(BLOCK_CONTENT))).isEqualTo(GutenbergKitActivity::class.java.name)
    }

    @Test
    fun `opens a local draft without blocks in the classic editor when the block editor setting is on`() {
        site.mobileEditor = SiteUtils.GB_EDITOR_NAME

        assertThat(editorFor(localDraft(CLASSIC_CONTENT))).isEqualTo(EditPostActivity::class.java.name)
    }

    @Test
    fun `opens an empty local draft in the editor the block editor setting picks`() {
        site.mobileEditor = SiteUtils.GB_EDITOR_NAME
        assertThat(editorFor(localDraft(""))).isEqualTo(GutenbergKitActivity::class.java.name)

        site.mobileEditor = SiteUtils.AZTEC_EDITOR_NAME
        assertThat(editorFor(localDraft(""))).isEqualTo(EditPostActivity::class.java.name)
    }

    @Test
    fun `opens a new post in the editor the block editor setting picks`() {
        site.mobileEditor = SiteUtils.GB_EDITOR_NAME
        assertThat(editorFor(post = null)).isEqualTo(GutenbergKitActivity::class.java.name)

        site.mobileEditor = SiteUtils.AZTEC_EDITOR_NAME
        assertThat(editorFor(post = null)).isEqualTo(EditPostActivity::class.java.name)
    }

    private fun localDraft(content: String) = PostModel().apply {
        setId(POST_LOCAL_ID)
        setContent(content)
        setIsLocalDraft(true)
    }

    private fun editorFor(post: PostModel?): String? {
        val builder = EditorLauncherParams.Builder.forSite(site)
        if (post != null) {
            whenever(postStore.getPostByLocalPostId(POST_LOCAL_ID)).thenReturn(post)
            builder.postLocalId(POST_LOCAL_ID)
        }
        return editorLauncher.createEditorIntent(context, builder.build()).component?.className
    }

    companion object {
        private const val SITE_LOCAL_ID = 7
        private const val POST_LOCAL_ID = 11
        private const val BLOCK_CONTENT = "<!-- wp:paragraph --><p>Hello</p><!-- /wp:paragraph -->"
        private const val CLASSIC_CONTENT = "<p>Classic content</p>"
    }
}
