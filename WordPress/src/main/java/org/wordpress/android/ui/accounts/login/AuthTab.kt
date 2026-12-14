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
    /** True when the default browser or Chrome supports Auth Tab. */
    fun isSupported(context: Context): Boolean = browserPackage(context) != null

    /**
     * Returns false when neither the default browser nor Chrome supports Auth Tab, or the browser
     * couldn't be started, so the caller can fall back to a Custom Tab.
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
            launchFailed(e)
        } catch (e: SecurityException) {
            launchFailed(e)
        }
    }

    private fun launchFailed(e: RuntimeException): Boolean {
        AppLog.e(AppLog.T.UTILS, "Unable to open the login page in an Auth Tab", e)
        return false
    }

    /** Prefers the default browser, then Chrome even when it isn't the default. */
    private fun browserPackage(context: Context): String? =
        listOfNotNull(CustomTabsClient.getPackageName(context, null), CHROME_PACKAGE)
            .firstOrNull { CustomTabsClient.isAuthTabSupported(context, it) }

    private const val CHROME_PACKAGE = "com.android.chrome"
}
