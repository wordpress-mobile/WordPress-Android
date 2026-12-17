package org.wordpress.android.devicetest

import android.content.Intent
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.wordpress.android.WordPress
import org.wordpress.android.fluxc.model.PostModel
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.fluxc.persistence.PostSqlUtils
import org.wordpress.android.fluxc.persistence.SiteSqlUtils
import org.wordpress.android.fluxc.store.PostStore
import org.wordpress.android.ui.posts.EditPostActivity
import org.wordpress.android.ui.posts.EditorConstants
import org.wordpress.android.ui.uploads.UploadService
import org.wordpress.android.util.SiteUtils
import javax.inject.Inject

/**
 * Opens the legacy editor on a local draft of a made-up site, so tests need no account and no sign-in.
 */
class LegacyEditorLauncher @Inject constructor(
    private val siteSqlUtils: SiteSqlUtils,
    private val postSqlUtils: PostSqlUtils,
    private val postStore: PostStore
) {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private var site: SiteModel? = null
    private var post: PostModel? = null

    fun launch(title: String = "", content: String = ""): ActivityScenario<EditPostActivity> {
        val site = seedSite()
        this.site = site
        val post = checkNotNull(
            postStore.instantiatePostModel(site, false, title, content, "draft", null, null, false)
        ) { "The local draft could not be stored" }
        this.post = post
        val intent = Intent(context, EditPostActivity::class.java)
            .putExtra(WordPress.SITE, site)
            .putExtra(EditorConstants.EXTRA_POST_LOCAL_ID, post.id)
        return ActivityScenario.launch<EditPostActivity>(intent).onActivity {
            it.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    fun savedPost(): PostModel = postStore.getPostByLocalPostId(checkNotNull(post).id)

    /** Removes what [launch] stored, so a phone that someone uses isn't left with a made-up site. */
    fun cleanUp() {
        post?.let {
            if (!waitForUploadToEnd(it)) {
                Log.w(TAG, "The upload is still running, so the made-up site stays on this device")
                return
            }
            UploadService.cancelFinalNotification(context, it)
            postSqlUtils.deletePost(it)
        }
        site?.let { siteSqlUtils.deleteSite(it) }
    }

    /**
     * Closing the editor uploads the draft, which fails because the site doesn't exist. The app crashes if that
     * failure arrives after the site is deleted.
     */
    private fun waitForUploadToEnd(post: PostModel): Boolean {
        val deadline = SystemClock.uptimeMillis() + UPLOAD_TIMEOUT_MS
        var quietSince = SystemClock.uptimeMillis()
        while (SystemClock.uptimeMillis() < deadline) {
            if (UploadService.isPostUploadingOrQueued(post)) quietSince = SystemClock.uptimeMillis()
            // The upload starts a moment after the editor closes, so one quiet check isn't enough.
            if (SystemClock.uptimeMillis() - quietSince >= QUIET_MS) return true
            SystemClock.sleep(POLL_MS)
        }
        return false
    }

    private fun seedSite(): SiteModel {
        val site = SiteModel().apply {
            name = "Device test"
            url = SITE_URL
            xmlRpcUrl = "$SITE_URL/xmlrpc.php"
            selfHostedSiteId = 1
            username = "device-test"
            password = "unused"
            mobileEditor = SiteUtils.GB_EDITOR_NAME
            webEditor = SiteUtils.GB_EDITOR_NAME
        }
        val localId = siteSqlUtils.insertOrUpdateSiteReturningId(site)
        check(localId != 0) { "The site could not be stored" }
        return siteSqlUtils.getSitesWithLocalId(localId).single()
    }

    companion object {
        private const val TAG = "LegacyEditorLauncher"
        private const val UPLOAD_TIMEOUT_MS = 60_000L
        private const val QUIET_MS = 1_500L
        private const val POLL_MS = 100L

        // Reserved by RFC 2606, so no request reaches a real site.
        private const val SITE_URL = "https://device-test.invalid"
    }
}
