package org.wordpress.android.modules

import android.app.Application
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import io.github.twinsen81.lustro.Lustro
import io.github.twinsen81.lustro.logs.LogsDebugTab
import io.github.twinsen81.lustro.network.NetworkDebugTab
import io.github.twinsen81.lustro.prefs.PrefsDebugTab
import io.github.twinsen81.lustro.screen.ScreenDebugTab
import io.github.twinsen81.lustro.sqlite.SqliteDebugTab
import okhttp3.Interceptor
import org.wordpress.android.DebugAppStartHook
import org.wordpress.android.fluxc.module.OkHttpClientQualifiers
import javax.inject.Named
import javax.inject.Singleton

/**
 * Lustro inspector (https://twinsen81.github.io/Lustro/), compiled into debug builds only when `enable_lustro=true`
 * is set in developer.properties. Databases and shared prefs are discovered read-only.
 */
@InstallIn(SingletonComponent::class)
@Module
class LustroModule {
    @Singleton
    @Provides
    fun provideLustro(application: Application): Lustro = Lustro.builder(application)
        // No sender client: our OkHttp clients depend on the interceptor below, so passing one is a cycle
        .addTab(NetworkDebugTab.create())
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
}
