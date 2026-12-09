package org.wordpress.android.util.config

import android.content.SharedPreferences
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.junit.MockitoJUnitRunner
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.wordpress.android.fluxc.utils.PreferenceUtils.PreferenceUtilsWrapper

@RunWith(MockitoJUnitRunner::class)
class DeviceIdProviderTest {
    @Mock
    lateinit var preferenceUtilsWrapper: PreferenceUtilsWrapper

    @Mock
    lateinit var preferences: SharedPreferences

    @Mock
    lateinit var editor: SharedPreferences.Editor

    private val storedPreferences = mutableMapOf<String, String?>()

    private lateinit var deviceIdProvider: DeviceIdProvider

    @Before
    fun setUp() {
        whenever(preferenceUtilsWrapper.getFluxCPreferences()).thenReturn(preferences)
        whenever(preferences.getString(any(), anyOrNull())).thenAnswer {
            storedPreferences[it.getArgument(0)] ?: it.getArgument(1)
        }
        deviceIdProvider = DeviceIdProvider(preferenceUtilsWrapper)
    }

    @Test
    fun `generates and saves an ID when none is saved, then keeps returning it`() {
        whenever(preferences.edit()).thenReturn(editor)
        whenever(editor.putString(any(), anyOrNull())).thenAnswer {
            storedPreferences[it.getArgument(0)] = it.getArgument(1)
            editor
        }

        val first = deviceIdProvider.getDeviceId()
        val second = deviceIdProvider.getDeviceId()

        assertThat(first).isNotBlank()
        assertThat(second).isEqualTo(first)
        assertThat(storedPreferences[STORED_KEY]).isEqualTo(first)
    }

    @Test
    fun `returns the saved ID without replacing it`() {
        storedPreferences[STORED_KEY] = SAVED_DEVICE_ID

        assertThat(deviceIdProvider.getDeviceId()).isEqualTo(SAVED_DEVICE_ID)
        verify(preferences, never()).edit()
    }

    companion object {
        private const val SAVED_DEVICE_ID = "saved-device-id"

        // Literal on purpose: changing the stored key would give every install a new ID and rollout bucket.
        private const val STORED_KEY = "NOTIFICATIONS_UUID_PREF_KEY"
    }
}
