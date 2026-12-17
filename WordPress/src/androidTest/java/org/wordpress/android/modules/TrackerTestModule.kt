package org.wordpress.android.modules

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.hilt.testing.TestInstallIn
import org.wordpress.android.analytics.NoOpTracker
import org.wordpress.android.analytics.Tracker

@TestInstallIn(components = [SingletonComponent::class], replaces = [TrackerModule::class])
@Module
class TrackerTestModule {
    @Provides
    fun provideTracker(@ApplicationContext context: Context): Tracker = NoOpTracker(context)
}
