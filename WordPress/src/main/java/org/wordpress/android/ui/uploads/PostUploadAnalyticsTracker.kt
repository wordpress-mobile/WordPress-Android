package org.wordpress.android.ui.uploads

import dagger.Reusable
import org.wordpress.android.analytics.AnalyticsTracker.Stat
import org.wordpress.android.fluxc.model.PostImmutableModel
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.ui.posts.GutenbergKitFeatureChecker
import org.wordpress.android.ui.posts.PostEditorAnalyticsSession.Editor
import org.wordpress.android.ui.posts.PostUtils
import org.wordpress.android.util.analytics.AnalyticsTrackerWrapper
import java.util.Locale
import javax.inject.Inject

/**
 * Tracks post upload results with the editor the post belongs to, so save and publish failures can be split
 * by editor during the GutenbergKit rollout.
 */
@Reusable
class PostUploadAnalyticsTracker @Inject constructor(
    private val gutenbergKitFeatureChecker: GutenbergKitFeatureChecker,
    private val analyticsTrackerWrapper: AnalyticsTrackerWrapper,
) {
    /**
     * The editor [post] opens in, using the `editor` values of the editor session events. Uploads finish
     * after the editor closes, so this mirrors EditorLauncher's routing instead of recording the editor used.
     */
    fun getEditorTrackingValue(post: PostImmutableModel, site: SiteModel?): String {
        val editor = when {
            // EditorLauncher treats every saved post, local drafts included, as existing.
            !PostUtils.shouldShowGutenbergEditor(false, post.content, site) -> Editor.CLASSIC
            site != null && gutenbergKitFeatureChecker.shouldFallBackForMissingApplicationPassword(site) ->
                Editor.GUTENBERG
            gutenbergKitFeatureChecker.isGutenbergKitEnabled(site) -> Editor.GUTENBERG_KIT
            else -> Editor.GUTENBERG
        }
        return editor.name.lowercase(Locale.ROOT)
    }

    /**
     * @param errorType the upload error type, or null when the upload succeeded.
     */
    fun trackUploadResult(
        post: PostImmutableModel,
        site: SiteModel?,
        isFirstTimePublish: Boolean,
        errorType: String?
    ) {
        val properties = mutableMapOf<String, Any?>(
            EDITOR_KEY to getEditorTrackingValue(post, site),
            // The remote ID is 0 until a new post's first upload succeeds, so the local ID is what joins a
            // retry to its earlier attempts.
            POST_ID_KEY to post.remotePostId,
            LOCAL_POST_ID_KEY to post.id,
            POST_TYPE_KEY to if (post.isPage) "page" else "post",
            POST_STATUS_KEY to post.status,
            IS_FIRST_TIME_PUBLISH_KEY to isFirstTimePublish,
        )
        val stat = if (errorType == null) {
            Stat.POST_UPLOAD_SUCCEEDED
        } else {
            properties[ERROR_TYPE_KEY] = errorType.lowercase(Locale.ROOT)
            Stat.POST_UPLOAD_FAILED
        }
        analyticsTrackerWrapper.track(stat, site, properties)
    }

    companion object {
        const val EDITOR_KEY = "editor"
        private const val POST_ID_KEY = "post_id"
        private const val LOCAL_POST_ID_KEY = "local_post_id"
        private const val POST_TYPE_KEY = "post_type"
        private const val POST_STATUS_KEY = "post_status"
        private const val IS_FIRST_TIME_PUBLISH_KEY = "is_first_time_publish"
        private const val ERROR_TYPE_KEY = "error_type"
    }
}
