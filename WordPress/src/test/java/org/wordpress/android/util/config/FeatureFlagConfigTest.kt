package org.wordpress.android.util.config

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Test
import org.mockito.Mock
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.wordpress.android.BaseUnitTest
import org.wordpress.android.fluxc.network.rest.wpcom.mobile.FeatureFlagsRestClient.FeatureFlagsPayload
import org.wordpress.android.fluxc.store.NotificationStore.Companion.WPCOM_PUSH_DEVICE_UUID
import org.wordpress.android.fluxc.store.mobile.FeatureFlagsStore
import org.wordpress.android.fluxc.store.mobile.FeatureFlagsStore.FeatureFlagsResult
import org.wordpress.android.util.BuildConfigWrapper

@ExperimentalCoroutinesApi
class FeatureFlagConfigTest : BaseUnitTest() {
    @Mock
    lateinit var featureFlagsStore: FeatureFlagsStore

    @Mock
    lateinit var context: Context

    @Mock
    lateinit var preferences: SharedPreferences

    @Mock
    lateinit var editor: SharedPreferences.Editor

    @Mock
    lateinit var buildConfigWrapper: BuildConfigWrapper

    private val storedPreferences = mutableMapOf<String, String?>()

    private lateinit var featureFlagConfig: FeatureFlagConfig

    @Before
    fun setUp() {
        whenever(context.getSharedPreferences(any(), any())).thenReturn(preferences)
        whenever(preferences.getString(any(), anyOrNull())).thenAnswer {
            storedPreferences[it.getArgument(0)] ?: it.getArgument(1)
        }
        whenever(preferences.edit()).thenReturn(editor)
        whenever(editor.putString(any(), anyOrNull())).thenAnswer {
            storedPreferences[it.getArgument(0)] = it.getArgument(1)
            editor
        }
        whenever(buildConfigWrapper.androidVersion).thenReturn(ANDROID_VERSION)
        featureFlagConfig = FeatureFlagConfig(featureFlagsStore, context, testScope(), buildConfigWrapper)
    }

    @Test
    fun `refresh sends the same device ID on every fetch when none is saved yet`() = test {
        whenever(featureFlagsStore.fetchFeatureFlags(any<FeatureFlagsPayload>())).thenReturn(FeatureFlagsResult())

        featureFlagConfig.refresh(this).join()
        featureFlagConfig.refresh(this).join()

        val payloads = argumentCaptor<FeatureFlagsPayload>()
        verify(featureFlagsStore, times(2)).fetchFeatureFlags(payloads.capture())
        assertThat(payloads.firstValue.deviceId).isNotBlank()
        assertThat(payloads.secondValue.deviceId).isEqualTo(payloads.firstValue.deviceId)
        assertThat(storedPreferences[WPCOM_PUSH_DEVICE_UUID]).isEqualTo(payloads.firstValue.deviceId)
    }

    @Test
    fun `refresh sends the device ID that is already saved`() = test {
        storedPreferences[WPCOM_PUSH_DEVICE_UUID] = SAVED_DEVICE_ID
        whenever(featureFlagsStore.fetchFeatureFlags(any<FeatureFlagsPayload>())).thenReturn(FeatureFlagsResult())

        featureFlagConfig.refresh(this).join()

        val payload = argumentCaptor<FeatureFlagsPayload>()
        verify(featureFlagsStore).fetchFeatureFlags(payload.capture())
        assertThat(payload.firstValue.deviceId).isEqualTo(SAVED_DEVICE_ID)
    }

    companion object {
        private const val SAVED_DEVICE_ID = "saved-device-id"
        private const val ANDROID_VERSION = "16"
    }
}
