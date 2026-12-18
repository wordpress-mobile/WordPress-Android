package org.wordpress.android.ui.mysite.cards.applicationpassword

import com.google.android.material.snackbar.Snackbar
import junit.framework.TestCase.assertNull
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.MockitoAnnotations
import org.mockito.junit.MockitoJUnitRunner
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.wordpress.android.BaseUnitTest
import org.wordpress.android.R
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.fluxc.store.SiteStore
import org.wordpress.android.fluxc.utils.AppLogWrapper
import org.wordpress.android.repositories.SiteAuthState
import org.wordpress.android.repositories.SiteProvisioningSource
import org.wordpress.android.repositories.SiteReadiness
import org.wordpress.android.ui.accounts.applicationpassword.ApplicationPasswordCreatedNotifier
import org.wordpress.android.ui.accounts.login.ApplicationPasswordLoginHelper
import org.wordpress.android.ui.accounts.login.DiscoverySource
import org.wordpress.android.ui.mysite.MySiteCardAndItem
import org.wordpress.android.ui.mysite.SiteNavigationAction
import org.wordpress.android.ui.pages.SnackbarMessageHolder
import org.wordpress.android.ui.utils.UiString.UiStringRes
import org.wordpress.android.ui.utils.UiString.UiStringResWithParams
import org.wordpress.android.ui.utils.UiString.UiStringText
import org.wordpress.android.util.BuildConfigWrapper
import org.wordpress.android.util.SiteUtilsWrapper

private const val TEST_URL = "https://www.test.com"
private const val TEST_SITE_ID = 1
private const val TEST_AUTH_URL = "https://www.test.com/auth"

@ExperimentalCoroutinesApi
@RunWith(MockitoJUnitRunner::class)
class ApplicationPasswordViewModelSliceTest : BaseUnitTest() {
    @Mock lateinit var applicationPasswordLoginHelper: ApplicationPasswordLoginHelper
    @Mock lateinit var siteStore: SiteStore
    @Mock lateinit var appLogWrapper: AppLogWrapper
    @Mock lateinit var siteProvisioningSource: SiteProvisioningSource
    @Mock lateinit var buildConfigWrapper: BuildConfigWrapper
    @Mock lateinit var siteUtilsWrapper: SiteUtilsWrapper

    private lateinit var siteTest: SiteModel
    private var card: MySiteCardAndItem? = null
    private lateinit var slice: ApplicationPasswordViewModelSlice
    private lateinit var createdNotifier: ApplicationPasswordCreatedNotifier

    @Before
    fun setUp() {
        MockitoAnnotations.openMocks(this)
        createdNotifier = ApplicationPasswordCreatedNotifier()
        slice = ApplicationPasswordViewModelSlice(
            applicationPasswordLoginHelper,
            siteStore,
            appLogWrapper,
            siteProvisioningSource,
            createdNotifier,
            buildConfigWrapper,
            siteUtilsWrapper,
        ).apply { initialize(testScope()) }
        siteTest = SiteModel().apply {
            id = TEST_SITE_ID
            url = TEST_URL
        }
        card = null
        slice.uiModel.observeForever { card = it }
    }

    private fun stubReadiness(readiness: SiteReadiness): MutableStateFlow<SiteReadiness> {
        val flow = MutableStateFlow(readiness)
        whenever(siteProvisioningSource.stateFor(siteTest)).thenReturn(flow)
        return flow
    }

    private suspend fun stubDiscovery(result: ApplicationPasswordLoginHelper.DiscoveryResult) {
        whenever(
            applicationPasswordLoginHelper.getAuthorizationUrlComplete(eq(TEST_URL), eq(DiscoverySource.MY_SITE_CARD))
        ).thenReturn(result)
    }

    private suspend fun stubAuthorized() {
        stubDiscovery(ApplicationPasswordLoginHelper.DiscoveryResult.Authorized(TEST_AUTH_URL))
    }

    @Test
    fun `given unprovisionable without prior creds, then show the create card`() = test {
        stubReadiness(SiteReadiness.NeedsAuth(SiteAuthState.Unprovisionable(hadCredentials = false)))
        stubAuthorized()

        slice.buildCard(siteTest)

        assertThat(card).isInstanceOf(MySiteCardAndItem.Card.QuickLinksItem::class.java)
    }

    @Test
    fun `given unprovisionable with prior creds, then show the reauthentication card`() = test {
        stubReadiness(SiteReadiness.NeedsAuth(SiteAuthState.Unprovisionable(hadCredentials = true)))
        stubAuthorized()

        slice.buildCard(siteTest)

        val banner = card as MySiteCardAndItem.Item.SingleActionCard
        assertThat(banner.textResource).isEqualTo(R.string.application_password_reauthentication_banner)
    }

    @Test
    fun `given unprovisionable but discovery fails, then no card`() = test {
        stubReadiness(SiteReadiness.NeedsAuth(SiteAuthState.Unprovisionable(hadCredentials = false)))
        stubDiscovery(ApplicationPasswordLoginHelper.DiscoveryResult.Failed("bad discovery"))

        slice.buildCard(siteTest)

        assertNull(card)
    }

    @Test
    fun `given the Authorization header is blocked, then show a notice with no action`() = test {
        stubReadiness(SiteReadiness.NeedsAuth(SiteAuthState.AuthorizationHeaderBlocked))
        var navigation: SiteNavigationAction? = null
        slice.onNavigation.observeForever { navigation = it.peekContent() }

        slice.buildCard(siteTest)

        val notice = card as MySiteCardAndItem.Item.SingleActionCard
        assertThat(notice.textResource).isEqualTo(R.string.application_password_authorization_header_blocked)
        assertThat(notice.centerText).isTrue()
        assertThat(notice.showLearnMore).isFalse()
        notice.onActionClick()
        assertNull(navigation)
        // Signing in again would mint another password the host blocks, so no sign-in link is looked up.
        verify(applicationPasswordLoginHelper, never()).getAuthorizationUrlComplete(any(), any())
    }

    @Test
    fun `given provisioning, then no card`() = test {
        stubReadiness(SiteReadiness.NeedsAuth(SiteAuthState.Provisioning))

        slice.buildCard(siteTest)

        assertNull(card)
    }

    @Test
    fun `given ready on a WPCom-REST site, then no card`() = test {
        stubReadiness(SiteReadiness.Ready)
        whenever(siteStore.getSiteByLocalId(TEST_SITE_ID)).thenReturn(
            SiteModel().apply { id = TEST_SITE_ID; url = TEST_URL; setIsWPCom(true) }
        )

        slice.buildCard(siteTest)

        assertNull(card)
        verify(applicationPasswordLoginHelper, never()).getAuthorizationUrlComplete(any(), any())
    }

    @Test
    fun `given ready on a self-hosted site with XML-RPC definitively off, then show the disabled card`() = test {
        stubReadiness(SiteReadiness.Ready)
        // Not WP.com-REST and still no XML-RPC endpoint after the pipeline's recovery attempt.
        whenever(siteStore.getSiteByLocalId(TEST_SITE_ID)).thenReturn(
            SiteModel().apply { id = TEST_SITE_ID; url = TEST_URL }
        )
        whenever(siteProvisioningSource.isXmlRpcUnavailable(TEST_SITE_ID)).thenReturn(true)

        slice.buildCard(siteTest)

        val xmlRpcCard = card as MySiteCardAndItem.Item.SingleActionCard
        assertThat(xmlRpcCard.textResource).isEqualTo(R.string.xmlrpc_disabled_card_text)
    }

    @Test
    fun `given XML-RPC recovery was inconclusive, then keep the card hidden`() = test {
        // A missing xmlRpcUrl is not evidence XML-RPC is off — recovery also fails transiently (e.g. a
        // 429), and warning then would be a false positive on a throttled site.
        stubReadiness(SiteReadiness.Ready)
        whenever(siteStore.getSiteByLocalId(TEST_SITE_ID)).thenReturn(
            SiteModel().apply { id = TEST_SITE_ID; url = TEST_URL }
        )
        whenever(siteProvisioningSource.isXmlRpcUnavailable(TEST_SITE_ID)).thenReturn(false)

        slice.buildCard(siteTest)

        assertNull(card)
    }

    @Test
    fun `given a private site with revoked credentials, then the private-site card explains it`() = test {
        // Discovery can't produce an authorization URL through the Privacy gate, so the re-auth card
        // can't be built. Hiding it leaves the user with broken credentials and no explanation at all.
        stubReadiness(SiteReadiness.NeedsAuth(SiteAuthState.Unprovisionable(hadCredentials = true)))
        stubDiscovery(
            ApplicationPasswordLoginHelper.DiscoveryResult.Failed(
                userFacingMessage = "Found a site but failed to read its API configuration.",
                reason = ApplicationPasswordLoginHelper.DiscoveryResult.FailureReason.PrivateSite,
            )
        )

        slice.buildCard(siteTest)

        val privateCard = card as MySiteCardAndItem.Item.SingleActionCard
        assertThat(privateCard.textResource).isEqualTo(R.string.application_password_private_site_card)
    }

    @Test
    fun `given discovery fails for any other reason, then the card stays hidden`() = test {
        // Only a private site is named; everything else still hides pending #22884.
        stubReadiness(SiteReadiness.NeedsAuth(SiteAuthState.Unprovisionable(hadCredentials = true)))
        stubDiscovery(ApplicationPasswordLoginHelper.DiscoveryResult.Failed("connection reset"))

        slice.buildCard(siteTest)

        assertNull(card)
    }

    @Test
    fun `given a password was created for this site, then the notice names the app and the site`() = test {
        stubReadiness(SiteReadiness.Ready)
        whenever(siteStore.getSiteByLocalId(TEST_SITE_ID)).thenReturn(siteTest)
        whenever(buildConfigWrapper.isJetpackApp).thenReturn(true)
        whenever(siteUtilsWrapper.getHomeURLOrHostName(siteTest)).thenReturn("www.test.com")
        var snackbar: SnackbarMessageHolder? = null
        slice.onSnackbarMessage.observeForever { snackbar = it.peekContent() }
        var navigation: SiteNavigationAction? = null
        slice.onPasswordCreatedNoticeNavigation.observeForever { navigation = it.peekContent() }

        createdNotifier.notifyPasswordCreated(TEST_SITE_ID)
        slice.onResume()
        slice.buildCard(siteTest)

        val notice = requireNotNull(snackbar)
        val message = notice.message as UiStringResWithParams
        assertThat(message.stringRes).isEqualTo(R.string.application_password_created_notice_jetpack)
        assertThat(message.params).isEqualTo(listOf(UiStringText("www.test.com")))
        assertThat(notice.buttonTitle).isEqualTo(UiStringRes(R.string.button_view))
        notice.buttonAction()
        assertThat(navigation).isEqualTo(SiteNavigationAction.OpenApplicationPasswordsList(siteTest))
    }

    @Test
    fun `given a password was created, then the notice waits to be read and is not important`() = test {
        stubReadiness(SiteReadiness.Ready)
        whenever(siteStore.getSiteByLocalId(TEST_SITE_ID)).thenReturn(siteTest)
        whenever(siteUtilsWrapper.getHomeURLOrHostName(siteTest)).thenReturn("www.test.com")
        var snackbar: SnackbarMessageHolder? = null
        slice.onSnackbarMessage.observeForever { snackbar = it.peekContent() }

        createdNotifier.notifyPasswordCreated(TEST_SITE_ID)
        slice.onResume()
        slice.buildCard(siteTest)

        val notice = requireNotNull(snackbar)
        assertThat(notice.duration).isEqualTo(Snackbar.LENGTH_INDEFINITE)
        // Paired deliberately: SnackbarSequencer calls getSnackbarDurationMs for important items,
        // which throws on LENGTH_INDEFINITE.
        assertThat(notice.isImportant).isFalse()
    }

    @Test
    fun `given the WordPress app, then the notice names WordPress`() = test {
        stubReadiness(SiteReadiness.Ready)
        whenever(siteStore.getSiteByLocalId(TEST_SITE_ID)).thenReturn(siteTest)
        whenever(buildConfigWrapper.isJetpackApp).thenReturn(false)
        whenever(siteUtilsWrapper.getHomeURLOrHostName(siteTest)).thenReturn("www.test.com")
        var snackbar: SnackbarMessageHolder? = null
        slice.onSnackbarMessage.observeForever { snackbar = it.peekContent() }

        createdNotifier.notifyPasswordCreated(TEST_SITE_ID)
        slice.onResume()
        slice.buildCard(siteTest)

        val message = requireNotNull(snackbar).message as UiStringResWithParams
        assertThat(message.stringRes).isEqualTo(R.string.application_password_created_notice_wordpress)
    }

    @Test
    fun `given a password was created for another site, then no notice here`() = test {
        stubReadiness(SiteReadiness.Ready)
        whenever(siteStore.getSiteByLocalId(TEST_SITE_ID)).thenReturn(siteTest)
        var snackbar: SnackbarMessageHolder? = null
        slice.onSnackbarMessage.observeForever { snackbar = it.peekContent() }

        createdNotifier.notifyPasswordCreated(TEST_SITE_ID + 1)
        slice.onResume()
        slice.buildCard(siteTest)

        assertNull(snackbar)
        // Still pending, so the other site's own screen can show it.
        assertThat(createdNotifier.pendingSiteIds.value).containsExactly(TEST_SITE_ID + 1)
    }

    @Test
    fun `given the notice was shown, then rebuilding the card does not show it again`() = test {
        stubReadiness(SiteReadiness.Ready)
        whenever(siteStore.getSiteByLocalId(TEST_SITE_ID)).thenReturn(siteTest)
        whenever(siteUtilsWrapper.getHomeURLOrHostName(siteTest)).thenReturn("www.test.com")
        var snackbars = 0
        slice.onSnackbarMessage.observeForever { snackbars++ }

        createdNotifier.notifyPasswordCreated(TEST_SITE_ID)
        slice.onResume()
        slice.buildCard(siteTest)
        slice.buildCard(siteTest)

        assertThat(snackbars).isEqualTo(1)
    }

    @Test
    fun `given My Site is away, then the notice is held rather than spent`() = test {
        // No getHomeURLOrHostName stub on purpose: nothing may build a snackbar on this path.
        stubReadiness(SiteReadiness.Ready)
        whenever(siteStore.getSiteByLocalId(TEST_SITE_ID)).thenReturn(siteTest)
        var snackbar: SnackbarMessageHolder? = null
        slice.onSnackbarMessage.observeForever { snackbar = it.peekContent() }
        slice.onResume()
        slice.buildCard(siteTest)
        slice.onPause()

        createdNotifier.notifyPasswordCreated(TEST_SITE_ID)

        assertNull(snackbar)
        // Consuming is irreversible, so a notice nobody can see must stay pending.
        assertThat(createdNotifier.pendingSiteIds.value).containsExactly(TEST_SITE_ID)
    }

    @Test
    fun `given a notice held while away, when My Site returns, then it is shown`() = test {
        stubReadiness(SiteReadiness.Ready)
        whenever(siteStore.getSiteByLocalId(TEST_SITE_ID)).thenReturn(siteTest)
        whenever(buildConfigWrapper.isJetpackApp).thenReturn(true)
        whenever(siteUtilsWrapper.getHomeURLOrHostName(siteTest)).thenReturn("www.test.com")
        var snackbar: SnackbarMessageHolder? = null
        slice.onSnackbarMessage.observeForever { snackbar = it.peekContent() }
        slice.onResume()
        slice.buildCard(siteTest)
        slice.onPause()
        createdNotifier.notifyPasswordCreated(TEST_SITE_ID)

        // What MySiteViewModel.onResume does: mark the screen on, then rebuild the card.
        slice.onResume()
        slice.buildCard(siteTest)

        assertThat(requireNotNull(snackbar).message).isInstanceOf(UiStringResWithParams::class.java)
        assertThat(createdNotifier.pendingSiteIds.value).isEmpty()
    }

    @Test
    fun `given the screen is already up, when a password is created, then the notice is shown`() = test {
        // The ordering production takes: buildCard starts the pipeline, so the notice arrives as a
        // later emission rather than being pending when the collector subscribes.
        stubReadiness(SiteReadiness.Ready)
        whenever(siteStore.getSiteByLocalId(TEST_SITE_ID)).thenReturn(siteTest)
        whenever(buildConfigWrapper.isJetpackApp).thenReturn(true)
        whenever(siteUtilsWrapper.getHomeURLOrHostName(siteTest)).thenReturn("www.test.com")
        var snackbar: SnackbarMessageHolder? = null
        slice.onSnackbarMessage.observeForever { snackbar = it.peekContent() }
        slice.onResume()
        slice.buildCard(siteTest)

        createdNotifier.notifyPasswordCreated(TEST_SITE_ID)

        val message = requireNotNull(snackbar).message as UiStringResWithParams
        assertThat(message.params).isEqualTo(listOf(UiStringText("www.test.com")))
        assertThat(createdNotifier.pendingSiteIds.value).isEmpty()
    }
}
