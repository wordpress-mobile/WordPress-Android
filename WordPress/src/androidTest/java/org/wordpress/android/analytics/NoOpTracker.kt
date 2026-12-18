package org.wordpress.android.analytics

import android.content.Context

/** Drops every event. It's in this package because [Tracker]'s methods are package-private. */
class NoOpTracker(context: Context) : Tracker(context) {
    override fun track(stat: AnalyticsTracker.Stat?) = Unit

    override fun track(stat: AnalyticsTracker.Stat?, properties: MutableMap<String, *>?) = Unit

    override fun endSession() = Unit

    override fun flush() = Unit

    override fun refreshMetadata(metadata: AnalyticsMetadata?) = Unit

    override fun getAnonIdPrefKey(): String = "device_test_tracker_anon_id"
}
