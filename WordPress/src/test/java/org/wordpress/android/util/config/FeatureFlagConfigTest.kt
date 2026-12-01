package org.wordpress.android.util.config

import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Test
import org.mockito.Mock
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.wordpress.android.BaseUnitTest
import org.wordpress.android.fluxc.network.rest.wpcom.mobile.FeatureFlagsRestClient.FeatureFlagsPayload
import org.wordpress.android.fluxc.store.mobile.FeatureFlagsStore
import org.wordpress.android.fluxc.store.mobile.FeatureFlagsStore.FeatureFlagsResult
import org.wordpress.android.util.BuildConfigWrapper

@ExperimentalCoroutinesApi
class FeatureFlagConfigTest : BaseUnitTest() {
    @Mock
    lateinit var featureFlagsStore: FeatureFlagsStore

    @Mock
    lateinit var buildConfigWrapper: BuildConfigWrapper

    @Mock
    lateinit var deviceIdProvider: DeviceIdProvider

    private lateinit var featureFlagConfig: FeatureFlagConfig

    @Before
    fun setUp() {
        whenever(buildConfigWrapper.androidVersion).thenReturn(ANDROID_VERSION)
        whenever(deviceIdProvider.getDeviceId()).thenReturn(DEVICE_ID)
        featureFlagConfig = FeatureFlagConfig(featureFlagsStore, testScope(), buildConfigWrapper, deviceIdProvider)
    }

    @Test
    fun `refresh sends the provided device ID on every fetch`() = test {
        whenever(featureFlagsStore.fetchFeatureFlags(any<FeatureFlagsPayload>())).thenReturn(FeatureFlagsResult())

        featureFlagConfig.refresh(this).join()
        featureFlagConfig.refresh(this).join()

        val payloads = argumentCaptor<FeatureFlagsPayload>()
        verify(featureFlagsStore, times(2)).fetchFeatureFlags(payloads.capture())
        assertThat(payloads.allValues.map { it.deviceId }).containsOnly(DEVICE_ID)
    }

    companion object {
        private const val DEVICE_ID = "device-id"
        private const val ANDROID_VERSION = "16"
    }
}
