package org.wordpress.android.util.config

import androidx.core.content.edit
import org.wordpress.android.fluxc.store.NotificationStore.Companion.WPCOM_PUSH_DEVICE_UUID
import org.wordpress.android.fluxc.utils.PreferenceUtils.PreferenceUtilsWrapper
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Provides the per-install ID that feature flag and dashboard cards requests send as `device_id`. The server buckets
 * percentage rollouts by it when no WordPress.com account is signed in, so it must stay the same across launches.
 */
@Singleton
class DeviceIdProvider @Inject constructor(
    private val preferenceUtilsWrapper: PreferenceUtilsWrapper
) {
    // Synchronized so concurrent first calls can't save two different IDs. The key keeps its legacy push-related
    // name so installs that already saved an ID keep their rollout buckets.
    @Synchronized
    fun getDeviceId(): String {
        val preferences = preferenceUtilsWrapper.getFluxCPreferences()
        return preferences.getString(WPCOM_PUSH_DEVICE_UUID, null)
            ?: UUID.randomUUID().toString().also {
                preferences.edit { putString(WPCOM_PUSH_DEVICE_UUID, it) }
            }
    }
}
