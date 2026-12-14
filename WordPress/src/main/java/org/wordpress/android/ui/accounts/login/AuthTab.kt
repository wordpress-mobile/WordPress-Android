package org.wordpress.android.ui.accounts.login

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.result.ActivityResultLauncher
import androidx.browser.auth.AuthTabIntent
import androidx.browser.customtabs.CustomTabsClient
import org.wordpress.android.util.AppLog

/**
 * Opens login pages in an Auth Tab, which returns the page's redirect directly to the activity
 * that opened it rather than delivering it as a separate intent.
 */
object AuthTab {
    /** The default browser's package, or null when it doesn't support Auth Tab. */
    @JvmStatic
    fun browserPackage(context: Context): String? =
        CustomTabsClient.getPackageName(context, null)
            ?.takeIf { CustomTabsClient.isAuthTabSupported(context, it) }

    /** Returns false when the browser couldn't be started, so the caller can fall back. */
    @JvmStatic
    fun launch(
        launcher: ActivityResultLauncher<Intent>,
        browserPackage: String,
        uri: Uri,
        redirectScheme: String
    ): Boolean {
        val authTabIntent = AuthTabIntent.Builder().build()
        authTabIntent.intent.setPackage(browserPackage)
        return try {
            authTabIntent.launch(launcher, uri, redirectScheme)
            true
        } catch (e: ActivityNotFoundException) {
            AppLog.e(AppLog.T.UTILS, "Unable to open the login page in an Auth Tab", e)
            false
        }
    }
}
