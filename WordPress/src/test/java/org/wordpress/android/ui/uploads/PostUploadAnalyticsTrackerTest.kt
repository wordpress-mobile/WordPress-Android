package org.wordpress.android.ui.uploads

import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.junit.MockitoJUnitRunner
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.wordpress.android.analytics.AnalyticsTracker.Stat
import org.wordpress.android.fluxc.model.PostModel
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.ui.posts.GutenbergKitFeatureChecker
import org.wordpress.android.util.SiteUtils
import org.wordpress.android.util.analytics.AnalyticsTrackerWrapper

@RunWith(MockitoJUnitRunner.Silent::class)
class PostUploadAnalyticsTrackerTest {
    @Mock private lateinit var featureChecker: GutenbergKitFeatureChecker
    @Mock private lateinit var analyticsTrackerWrapper: AnalyticsTrackerWrapper

    private val site = SiteModel()

    private lateinit var tracker: PostUploadAnalyticsTracker

    @Before
    fun setUp() {
        tracker = PostUploadAnalyticsTracker(featureChecker, analyticsTrackerWrapper)
    }

    @Test
    fun `editor is gutenberg_kit for a block post when GutenbergKit is enabled for the site`() {
        whenever(featureChecker.isGutenbergKitEnabled(site)).thenReturn(true)

        assertThat(tracker.getEditorTrackingValue(blockPost(), site)).isEqualTo("gutenberg_kit")
    }

    @Test
    fun `editor is gutenberg for a block post when GutenbergKit is disabled for the site`() {
        whenever(featureChecker.isGutenbergKitEnabled(site)).thenReturn(false)

        assertThat(tracker.getEditorTrackingValue(blockPost(), site)).isEqualTo("gutenberg")
    }

    @Test
    fun `editor is gutenberg for a block post when the site falls back for a missing application password`() {
        whenever(featureChecker.isGutenbergKitEnabled(site)).thenReturn(true)
        whenever(featureChecker.shouldFallBackForMissingApplicationPassword(site)).thenReturn(true)

        assertThat(tracker.getEditorTrackingValue(blockPost(), site)).isEqualTo("gutenberg")
    }

    @Test
    fun `editor is classic for an existing post without blocks`() {
        whenever(featureChecker.isGutenbergKitEnabled(site)).thenReturn(true)
        val post = PostModel().apply {
            setContent("<p>Classic content</p>")
            setIsLocalDraft(false)
        }

        assertThat(tracker.getEditorTrackingValue(post, site)).isEqualTo("classic")
    }

    @Test
    fun `editor is gutenberg_kit for a local draft with blocks when the block editor setting is off`() {
        whenever(featureChecker.isGutenbergKitEnabled(site)).thenReturn(true)
        site.mobileEditor = SiteUtils.AZTEC_EDITOR_NAME
        val post = blockPost().apply { setIsLocalDraft(true) }

        assertThat(tracker.getEditorTrackingValue(post, site)).isEqualTo("gutenberg_kit")
    }

    @Test
    fun `editor is classic for a local draft without blocks when the block editor setting is on`() {
        whenever(featureChecker.isGutenbergKitEnabled(site)).thenReturn(true)
        site.mobileEditor = SiteUtils.GB_EDITOR_NAME
        val post = PostModel().apply {
            setContent("<p>Classic content</p>")
            setIsLocalDraft(true)
        }

        assertThat(tracker.getEditorTrackingValue(post, site)).isEqualTo("classic")
    }

    @Test
    fun `editor follows the block editor setting for an empty local draft`() {
        whenever(featureChecker.isGutenbergKitEnabled(site)).thenReturn(true)
        site.mobileEditor = SiteUtils.AZTEC_EDITOR_NAME
        val post = PostModel().apply { setIsLocalDraft(true) }

        assertThat(tracker.getEditorTrackingValue(post, site)).isEqualTo("classic")
    }

    @Test
    fun `successful upload tracks succeeded with the editor`() {
        whenever(featureChecker.isGutenbergKitEnabled(site)).thenReturn(true)

        tracker.trackUploadResult(blockPost(), site, isFirstTimePublish = true, errorType = null)

        verify(analyticsTrackerWrapper).track(
            Stat.POST_UPLOAD_SUCCEEDED,
            site,
            mapOf(
                "editor" to "gutenberg_kit",
                "post_id" to REMOTE_POST_ID,
                "local_post_id" to LOCAL_POST_ID,
                "post_type" to "post",
                "post_status" to "publish",
                "is_first_time_publish" to true,
            )
        )
    }

    @Test
    fun `failed upload tracks failed with the editor and error type`() {
        whenever(featureChecker.isGutenbergKitEnabled(site)).thenReturn(false)

        tracker.trackUploadResult(blockPost(), site, isFirstTimePublish = false, errorType = "GENERIC_ERROR")

        verify(analyticsTrackerWrapper).track(
            Stat.POST_UPLOAD_FAILED,
            site,
            mapOf(
                "editor" to "gutenberg",
                "post_id" to REMOTE_POST_ID,
                "local_post_id" to LOCAL_POST_ID,
                "post_type" to "post",
                "post_status" to "publish",
                "is_first_time_publish" to false,
                "error_type" to "generic_error",
            )
        )
    }

    private fun blockPost() = PostModel().apply {
        setContent("<!-- wp:paragraph --><p>Hello</p><!-- /wp:paragraph -->")
        setIsLocalDraft(false)
        setStatus("publish")
        setId(LOCAL_POST_ID)
        setRemotePostId(REMOTE_POST_ID)
    }

    companion object {
        private const val LOCAL_POST_ID = 42
        private const val REMOTE_POST_ID = 3172L
    }
}
