package org.wordpress.android.ui.posts

import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.junit.MockitoJUnitRunner
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.wordpress.android.analytics.AnalyticsTracker.Stat
import org.wordpress.android.datasets.SiteSettingsProvider
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.ui.prefs.AppPrefsWrapper
import org.wordpress.android.util.SiteUtilsWrapper
import org.wordpress.android.util.analytics.AnalyticsTrackerWrapper

@RunWith(MockitoJUnitRunner.Silent::class)
class GutenbergKitAnnouncementControllerTest {
    @Mock private lateinit var featureChecker: GutenbergKitFeatureChecker
    @Mock private lateinit var siteSettingsProvider: SiteSettingsProvider
    @Mock private lateinit var appPrefsWrapper: AppPrefsWrapper
    @Mock private lateinit var siteUtilsWrapper: SiteUtilsWrapper
    @Mock private lateinit var analyticsTrackerWrapper: AnalyticsTrackerWrapper

    private val site = SiteModel().apply { url = SITE_URL }

    private lateinit var controller: GutenbergKitAnnouncementController

    @Before
    fun setUp() {
        controller = GutenbergKitAnnouncementController(
            featureChecker, siteSettingsProvider, appPrefsWrapper, siteUtilsWrapper, analyticsTrackerWrapper
        )
        // Defaults that let shouldShowAnnouncement reach `true` unless a test overrides them.
        whenever(featureChecker.isGutenbergKitRemoteFeatureEnabled()).thenReturn(true)
        whenever(siteSettingsProvider.isBlockEditorDefault(site)).thenReturn(true)
        whenever(appPrefsWrapper.isGutenbergKitSiteSwitchedBack(SITE_URL)).thenReturn(false)
        whenever(appPrefsWrapper.isGutenbergKitDefaultNoticeShown(SITE_URL)).thenReturn(false)
    }

    @Test
    fun `shouldShowAnnouncement is true the first time GutenbergKit is the default`() {
        assertThat(controller.shouldShowAnnouncement(site)).isTrue()
    }

    @Test
    fun `shouldShowAnnouncement is false when site URL is empty`() {
        val emptyUrlSite = SiteModel().apply { url = "" }
        assertThat(controller.shouldShowAnnouncement(emptyUrlSite)).isFalse()
    }

    @Test
    fun `shouldShowAnnouncement is false when site URL is null`() {
        assertThat(controller.shouldShowAnnouncement(SiteModel())).isFalse()
    }

    @Test
    fun `shouldShowAnnouncement is false when remote flag is off`() {
        whenever(featureChecker.isGutenbergKitRemoteFeatureEnabled()).thenReturn(false)
        assertThat(controller.shouldShowAnnouncement(site)).isFalse()
    }

    @Test
    fun `shouldShowAnnouncement is false when site does not default to block editor`() {
        whenever(siteSettingsProvider.isBlockEditorDefault(site)).thenReturn(false)
        assertThat(controller.shouldShowAnnouncement(site)).isFalse()
    }

    @Test
    fun `shouldShowAnnouncement is false when site was switched back`() {
        whenever(appPrefsWrapper.isGutenbergKitSiteSwitchedBack(SITE_URL)).thenReturn(true)
        assertThat(controller.shouldShowAnnouncement(site)).isFalse()
    }

    @Test
    fun `shouldShowAnnouncement is false once the notice has been shown`() {
        whenever(appPrefsWrapper.isGutenbergKitDefaultNoticeShown(SITE_URL)).thenReturn(true)
        assertThat(controller.shouldShowAnnouncement(site)).isFalse()
    }

    @Test
    fun `shouldShowAnnouncement is false when the rollout keeps the site on the previous editor`() {
        whenever(featureChecker.shouldFallBackForMissingApplicationPassword(site)).thenReturn(true)

        assertThat(controller.shouldShowAnnouncement(site)).isFalse()
    }

    @Test
    fun `shouldShowAnnouncement waits while an Atomic site's editor setting is unfetched`() {
        val atomicSite = restSite(mobileEditor = "").apply {
            setIsJetpackConnected(true)
            setIsWPComAtomic(true)
        }

        assertThat(controller.shouldShowAnnouncement(atomicSite)).isFalse()
    }

    @Test
    fun `shouldShowAnnouncement waits while a Jetpack site's editor setting is unfetched`() {
        val jetpackSite = restSite(mobileEditor = null).apply { setIsJetpackConnected(true) }

        assertThat(controller.shouldShowAnnouncement(jetpackSite)).isFalse()
    }

    @Test
    fun `shouldShowAnnouncement shows once an Atomic site's editor setting is fetched`() {
        val atomicSite = restSite(mobileEditor = "gutenberg").apply {
            setIsJetpackConnected(true)
            setIsWPComAtomic(true)
        }

        assertThat(controller.shouldShowAnnouncement(atomicSite)).isTrue()
    }

    @Test
    fun `shouldShowAnnouncement does not wait for a Simple site's editor setting`() {
        val simpleSite = restSite(mobileEditor = "").apply { setIsWPCom(true) }

        assertThat(controller.shouldShowAnnouncement(simpleSite)).isTrue()
    }

    @Test
    fun `canChangeInSiteSettings is true for a user who can manage options`() {
        val adminSite = SiteModel().apply { setHasCapabilityManageOptions(true) }
        whenever(siteUtilsWrapper.isAccessedViaWPComRest(adminSite)).thenReturn(true)

        assertThat(controller.canChangeInSiteSettings(adminSite)).isTrue()
    }

    @Test
    fun `canChangeInSiteSettings is false without manage options on a WP-com REST site`() {
        val authorSite = SiteModel().apply { setHasCapabilityManageOptions(false) }
        whenever(siteUtilsWrapper.isAccessedViaWPComRest(authorSite)).thenReturn(true)

        assertThat(controller.canChangeInSiteSettings(authorSite)).isFalse()
    }

    @Test
    fun `canChangeInSiteSettings is true without manage options on a site not using WP-com REST`() {
        val selfHostedSite = SiteModel().apply { setHasCapabilityManageOptions(false) }
        whenever(siteUtilsWrapper.isAccessedViaWPComRest(selfHostedSite)).thenReturn(false)

        assertThat(controller.canChangeInSiteSettings(selfHostedSite)).isTrue()
    }

    @Test
    fun `onNoticeDismissed marks the notice shown without switching back`() {
        controller.onNoticeDismissed(site)

        verify(appPrefsWrapper).setGutenbergKitDefaultNoticeShown(SITE_URL)
        verify(appPrefsWrapper, never()).setGutenbergKitSiteSwitchedBack(any(), any())
    }

    @Test
    fun `notice is shown once per site`() {
        var shown = false
        whenever(appPrefsWrapper.isGutenbergKitDefaultNoticeShown(SITE_URL)).thenAnswer { shown }
        doAnswer { shown = true }.whenever(appPrefsWrapper).setGutenbergKitDefaultNoticeShown(SITE_URL)

        assertThat(controller.shouldShowAnnouncement(site)).isTrue()
        controller.onNoticeDismissed(site)
        assertThat(controller.shouldShowAnnouncement(site)).isFalse()
    }

    @Test
    fun `onSwitchBack records the switch-back and marks the notice shown`() {
        controller.onSwitchBack(site)

        verify(appPrefsWrapper).setGutenbergKitSiteSwitchedBack(SITE_URL, true)
        verify(appPrefsWrapper).setGutenbergKitDefaultNoticeShown(SITE_URL)
    }

    @Test
    fun `onSwitchBack tracks the switch-back from the notice`() {
        controller.onSwitchBack(site)

        verify(analyticsTrackerWrapper).track(Stat.GUTENBERG_KIT_DISABLED, site, mapOf("source" to "default_notice"))
    }

    @Test
    fun `onNoticeShown tracks the notice shown`() {
        controller.onNoticeShown(site)

        verify(analyticsTrackerWrapper).track(Stat.GUTENBERG_KIT_DEFAULT_NOTICE_SHOWN, site)
    }

    @Test
    fun `onGotIt tracks the tap without changing the editor choice`() {
        controller.onGotIt(site)

        verify(analyticsTrackerWrapper).track(Stat.GUTENBERG_KIT_DEFAULT_NOTICE_GOT_IT_TAPPED, site)
        verify(appPrefsWrapper, never()).setGutenbergKitSiteSwitchedBack(any(), any())
    }

    @Test
    fun `setUseGutenbergKit with true clears the switch-back`() {
        controller.setUseGutenbergKit(site, true, GutenbergKitAnnouncementController.Source.SITE_SETTINGS)

        verify(appPrefsWrapper).setGutenbergKitSiteSwitchedBack(SITE_URL, false)
        verify(appPrefsWrapper).setGutenbergKitDefaultNoticeShown(SITE_URL)
    }

    @Test
    fun `setUseGutenbergKit with false records the switch-back`() {
        controller.setUseGutenbergKit(site, false, GutenbergKitAnnouncementController.Source.SITE_SETTINGS)

        verify(appPrefsWrapper).setGutenbergKitSiteSwitchedBack(SITE_URL, true)
        verify(appPrefsWrapper).setGutenbergKitDefaultNoticeShown(SITE_URL)
    }

    @Test
    fun `setUseGutenbergKit with true tracks enabled with its source`() {
        controller.setUseGutenbergKit(site, true, GutenbergKitAnnouncementController.Source.SITE_SETTINGS)

        verify(analyticsTrackerWrapper).track(Stat.GUTENBERG_KIT_ENABLED, site, mapOf("source" to "site_settings"))
    }

    @Test
    fun `setUseGutenbergKit with false tracks disabled with its source`() {
        controller.setUseGutenbergKit(site, false, GutenbergKitAnnouncementController.Source.SITE_SETTINGS)

        verify(analyticsTrackerWrapper).track(Stat.GUTENBERG_KIT_DISABLED, site, mapOf("source" to "site_settings"))
    }

    private fun restSite(mobileEditor: String?) = SiteModel().apply {
        url = SITE_URL
        origin = SiteModel.ORIGIN_WPCOM_REST
        this.mobileEditor = mobileEditor
    }.also { whenever(siteSettingsProvider.isBlockEditorDefault(it)).thenReturn(true) }

    companion object {
        private const val SITE_URL = "https://example.com"
    }
}
