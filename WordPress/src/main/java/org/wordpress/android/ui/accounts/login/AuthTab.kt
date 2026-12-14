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
    /** True when the default browser supports Auth Tab. */
    fun isSupported(context: Context): Boolean = browserPackage(context) != null

    /**
     * Returns false when the default browser doesn't support Auth Tab or couldn't be started, so
     * the caller can fall back to a Custom Tab.
     */
    @JvmStatic
    fun launch(
        context: Context,
        launcher: ActivityResultLauncher<Intent>,
        uri: Uri,
        redirectScheme: String
    ): Boolean {
        val browserPackage = browserPackage(context) ?: return false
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

    private fun browserPackage(context: Context): String? =
        CustomTabsClient.getPackageName(context, null)
            ?.takeIf { CustomTabsClient.isAuthTabSupported(context, it) }
}
