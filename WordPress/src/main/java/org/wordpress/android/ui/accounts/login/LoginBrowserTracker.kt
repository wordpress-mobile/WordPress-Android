package org.wordpress.android.ui.accounts.login

import org.wordpress.android.analytics.AnalyticsTracker
import org.wordpress.android.analytics.AnalyticsTracker.Stat

/**
 * Records how a login page was opened, so we know how many logins depend on a fallback that a
 * custom-scheme redirect can be intercepted from.
 */
object LoginBrowserTracker {
    enum class Flow(val value: String) { WPCOM("wpcom"), APPLICATION_PASSWORD("application_password") }

    enum class Method(val value: String) {
        AUTH_TAB("auth_tab"),
        WEBVIEW("webview"),
        CUSTOM_TAB("custom_tab"),
        EXTERNAL_BROWSER("external_browser")
    }

    @JvmStatic
    fun track(flow: Flow, method: Method) {
        AnalyticsTracker.track(
            Stat.LOGIN_BROWSER_OPENED,
            mapOf("flow" to flow.value, "method" to method.value)
        )
    }
}
