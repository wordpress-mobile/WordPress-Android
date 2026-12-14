package org.wordpress.android.ui.accounts.applicationpassword

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.browser.auth.AuthTabIntent
import androidx.core.net.toUri
import org.wordpress.android.ui.ActivityLauncher
import org.wordpress.android.ui.accounts.login.AuthTab

/**
 * Opens a site's application password approval page in an [AuthTab] and hands the redirect to
 * [ApplicationPasswordLoginActivity] with an explicit intent. Has no UI of its own.
 */
class ApplicationPasswordAuthTabActivity : ComponentActivity() {
    private val launcher = AuthTabIntent.registerActivityResultLauncher(this) { result ->
        val resultUri = result.resultUri
        if (result.resultCode == AuthTabIntent.RESULT_OK && resultUri != null) {
            startActivity(Intent(this, ApplicationPasswordLoginActivity::class.java).setData(resultUri))
        }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A recreated instance is still waiting on the tab it already opened
        if (savedInstanceState != null) return

        val url = intent.getStringExtra(EXTRA_URL).orEmpty()
        val browser = AuthTab.browserPackage(this)
        val scheme = redirectScheme(url)
        if (browser == null || scheme == null || !AuthTab.launch(launcher, browser, url.toUri(), scheme)) {
            ActivityLauncher.openUrlExternal(this, url)
            finish()
        }
    }

    companion object {
        private const val EXTRA_URL = "url"

        /** The scheme WordPress will redirect to, taken from the `success_url` the app added. */
        fun redirectScheme(url: String): String? =
            url.toUri().getQueryParameter("success_url")?.toUri()?.scheme

        fun newIntent(context: Context, url: String): Intent =
            Intent(context, ApplicationPasswordAuthTabActivity::class.java).putExtra(EXTRA_URL, url)
    }
}
