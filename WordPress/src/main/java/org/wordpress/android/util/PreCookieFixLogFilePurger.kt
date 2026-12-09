package org.wordpress.android.util

import org.wordpress.android.fluxc.utils.AppLogWrapper
import org.wordpress.android.ui.prefs.AppPrefsWrapper
import javax.inject.Inject

/**
 * Deletes every retained log file once, on the first launch after upgrading from a build that wrote
 * the raw WordPress.com `Set-Cookie` header into the log (CMM-2967).
 *
 * Log files are retained by count - the newest few - and never by age, so a file holding the cookie
 * can otherwise survive for months on a device whose app process is rarely recreated, and the
 * support flow uploads every log file it finds.
 */
class PreCookieFixLogFilePurger @Inject constructor(
    private val logFileProvider: LogFileProviderWrapper,
    private val appPrefsWrapper: AppPrefsWrapper,
    private val appLogWrapper: AppLogWrapper,
) {
    @Suppress("TooGenericExceptionCaught")
    fun purgeIfNeeded() {
        if (appPrefsWrapper.preCookieFixLogFilesPurged) {
            return
        }
        try {
            // File.delete() reports failure by returning false rather than throwing, and a file
            // that is already gone is as good as deleted. map() before all() so that one failure
            // does not stop the remaining files from being attempted.
            val purged = logFileProvider.getLogFiles()
                .map { it.delete() || !it.exists() }
                .all { it }
            if (purged) {
                // Only recorded once every file is gone, so a failure is retried on the next launch
                appPrefsWrapper.preCookieFixLogFilesPurged = true
            } else {
                appLogWrapper.w(
                    AppLog.T.UTILS,
                    "Could not delete every log file written before the cookie fix, will retry"
                )
            }
        } catch (e: Exception) {
            appLogWrapper.e(
                AppLog.T.UTILS,
                "Error purging the log files written before the cookie fix: ${e.message}"
            )
        }
    }
}
