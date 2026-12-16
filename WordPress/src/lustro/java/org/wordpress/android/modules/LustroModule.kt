package org.wordpress.android.modules

import android.app.Application
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import io.github.twinsen81.lustro.Lustro
import io.github.twinsen81.lustro.logs.LogsDebugTab
import io.github.twinsen81.lustro.network.DefaultRedactor
import io.github.twinsen81.lustro.network.NetworkCaptureFilter
import io.github.twinsen81.lustro.network.NetworkDebugTab
import io.github.twinsen81.lustro.network.Redactor
import io.github.twinsen81.lustro.prefs.PrefsDebugTab
import io.github.twinsen81.lustro.screen.ScreenDebugTab
import io.github.twinsen81.lustro.sqlite.SqliteDebugTab
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import org.wordpress.android.DebugAppStartHook
import org.wordpress.android.fluxc.module.OkHttpClientQualifiers
import org.wordpress.android.fluxc.network.TrackNetworkRequestsInterceptor
import javax.inject.Named
import javax.inject.Singleton

/**
 * Lustro inspector (https://twinsen81.github.io/Lustro/), compiled into debug builds only when `enable_lustro=true`
 * is set in developer.properties. Network capture follows the same redaction policy as the Chucker interceptor
 * ([TrackNetworkRequestsInterceptor]): requests to its redacted-body paths aren't captured at all, and its sensitive
 * headers are masked.
 *
 * Anyone holding the console token can do more than read: the Network tab can mock and throttle live traffic,
 * and the SQLite tab's masking goes by column name only, so a query that aliases a column (`SELECT password AS x`)
 * returns the value. Databases and shared prefs are otherwise read-only.
 */
@InstallIn(SingletonComponent::class)
@Module
class LustroModule {
    @Singleton
    @Provides
    fun provideLustro(application: Application): Lustro = Lustro.builder(application)
        // No sender client: our OkHttp clients depend on the interceptor below, so passing one is a cycle
        .addTab(NetworkDebugTab.create(redactor = AppRedactor, captureFilter = captureFilter))
        .addTab(LogsDebugTab.create())
        .addTab(SqliteDebugTab.create(discoverFrom = application))
        .addTab(PrefsDebugTab.create(application))
        .addTab(ScreenDebugTab.create(application))
        .build()

    @Provides
    @IntoSet
    @Named(OkHttpClientQualifiers.INTERCEPTORS)
    fun provideLustroInterceptor(lustro: Lustro): Interceptor = lustro.networkInterceptor()

    @Provides
    @IntoSet
    fun provideLustroStartHook(lustro: Lustro): DebugAppStartHook = DebugAppStartHook { lustro.start() }

    /**
     * Lustro's [Redactor] doesn't see the URL, so unlike Chucker it can't redact bodies by path: requests to those
     * paths (XML-RPC sends the site password as an unnamed value) are left out of the Network tab instead.
     */
    private val captureFilter = NetworkCaptureFilter.of("XML-RPC and wp-login.php requests (they carry credentials)") {
        val segments = it.url.toHttpUrlOrNull()?.pathSegments.orEmpty()
        TrackNetworkRequestsInterceptor.REDACTED_BODY_PATHS.none { path -> path in segments }
    }

    private object AppRedactor : Redactor by DefaultRedactor {
        override fun redactHeaderValue(name: String, value: String): String =
            if (TrackNetworkRequestsInterceptor.SENSITIVE_HEADERS.any { it.equals(name, ignoreCase = true) }) {
                "[REDACTED]"
            } else {
                DefaultRedactor.redactHeaderValue(name, value)
            }
    }
}
