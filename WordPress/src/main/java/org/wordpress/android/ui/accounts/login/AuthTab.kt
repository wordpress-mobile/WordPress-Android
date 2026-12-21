package org.wordpress.android.ui.accounts.login

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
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
    private fun browserPackage(context: Context): String? {
        val defaultBrowser = CustomTabsClient.getPackageName(context, null)
        if (defaultBrowser != null && CustomTabsClient.isAuthTabSupported(context, defaultBrowser)) {
            return defaultBrowser
        }
        return CHROME_PACKAGE.takeIf { isGoogleChrome(context) && CustomTabsClient.isAuthTabSupported(context, it) }
    }

    /**
     * The user didn't choose the Chrome fallback, so check it's signed by Google rather than trusting the package
     * name, which any app can use on a device without Chrome.
     */
    private fun isGoogleChrome(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            context.packageManager.hasSigningCertificate(
                CHROME_PACKAGE,
                CHROME_CERT_SHA256.hexToByteArray(),
                PackageManager.CERT_INPUT_SHA256
            )

    private const val CHROME_PACKAGE = "com.android.chrome"
    private const val CHROME_CERT_SHA256 = "f0fd6c5b410f25cb25c3b53346c8972fae30f8ee7411df910480ad6b2d60db83"
}
