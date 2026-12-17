package org.wordpress.android.repositories

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Test
import org.mockito.Mock
import org.mockito.kotlin.any
import org.mockito.kotlin.atLeast
import org.mockito.kotlin.atMost
import org.mockito.kotlin.eq
import org.mockito.kotlin.mockingDetails
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.wordpress.android.BaseUnitTest
import org.wordpress.android.analytics.AnalyticsTracker.Stat
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.fluxc.network.BaseRequest.BaseNetworkError
import org.wordpress.android.fluxc.network.BaseRequest.GenericErrorType
import org.wordpress.android.fluxc.network.rest.wpapi.applicationpasswords.ApplicationPasswordCredentials
import org.wordpress.android.fluxc.network.rest.wpapi.applicationpasswords.WpAppNotifierHandler
import org.wordpress.android.fluxc.network.rest.wpapi.rs.WpApiClientProvider
import org.wordpress.android.fluxc.store.SiteStore
import org.wordpress.android.fluxc.store.SiteStore.OnApplicationPasswordCreated
import org.wordpress.android.fluxc.store.SiteStore.OnApplicationPasswordDeleted
import org.wordpress.android.fluxc.utils.AppLogWrapper
import org.wordpress.android.ui.accounts.applicationpassword.ApplicationPasswordCreatedNotifier
import org.wordpress.android.ui.accounts.login.ApplicationPasswordLoginHelper
import org.wordpress.android.ui.accounts.login.ApplicationPasswordReauthNotifier
import org.wordpress.android.ui.accounts.login.SiteApiRestUrlRecoverer
import org.wordpress.android.ui.accounts.login.SiteXmlRpcUrlRecoverer
import org.wordpress.android.ui.accounts.login.XmlRpcRecovery
import org.wordpress.android.ui.mysite.cards.applicationpassword.ApplicationPasswordValidator
import org.wordpress.android.util.NetworkUtilsWrapper
import org.wordpress.android.util.analytics.AnalyticsTrackerWrapper

private const val TEST_SITE_LOCAL_ID = 7

@Suppress("LargeClass")
@ExperimentalCoroutinesApi
class SiteProvisioningSourceTest : BaseUnitTest(StandardTestDispatcher()) {
    @Mock lateinit var siteStore: SiteStore
    @Mock lateinit var applicationPasswordLoginHelper: ApplicationPasswordLoginHelper
    @Mock lateinit var applicationPasswordValidator: ApplicationPasswordValidator
    @Mock lateinit var wpApiClientProvider: WpApiClientProvider
    @Mock lateinit var siteApiRestUrlRecoverer: SiteApiRestUrlRecoverer
    @Mock lateinit var siteXmlRpcUrlRecoverer: SiteXmlRpcUrlRecoverer
    @Mock lateinit var editorSettingsRepository: EditorSettingsRepository
    @Mock lateinit var networkUtilsWrapper: NetworkUtilsWrapper
    @Mock lateinit var appLogWrapper: AppLogWrapper
    @Mock lateinit var wpAppNotifierHandler: WpAppNotifierHandler
    @Mock lateinit var applicationPasswordReauthNotifier: ApplicationPasswordReauthNotifier
    @Mock lateinit var analyticsTrackerWrapper: AnalyticsTrackerWrapper

    private lateinit var site: SiteModel
    private lateinit var source: SiteProvisioningSource
    private lateinit var applicationPasswordCreatedNotifier: ApplicationPasswordCreatedNotifier

    @Before
    fun setUp() {
        site = SiteModel().apply {
            id = TEST_SITE_LOCAL_ID
            url = "https://test.example.com"
            // Non-null REST root + XML-RPC url so both recovery branches short-circuit unless a
            // test clears them — keeping the auth/capability tests focused.
            wpApiRestUrl = "https://test.example.com/wp-json"
            xmlRpcUrl = "https://test.example.com/xmlrpc.php"
        }
        whenever(siteStore.getSiteByLocalId(TEST_SITE_LOCAL_ID)).thenReturn(site)
        applicationPasswordCreatedNotifier = ApplicationPasswordCreatedNotifier()
        source = SiteProvisioningSource(
            siteStore,
            applicationPasswordLoginHelper,
            applicationPasswordValidator,
            wpApiClientProvider,
            siteApiRestUrlRecoverer,
            siteXmlRpcUrlRecoverer,
            editorSettingsRepository,
            networkUtilsWrapper,
            appLogWrapper,
            wpAppNotifierHandler,
            applicationPasswordReauthNotifier,
            applicationPasswordCreatedNotifier,
            analyticsTrackerWrapper,
            testScope(),
        )
    }

    private fun stubHasStoredCredentials(value: Boolean) =
        whenever(applicationPasswordLoginHelper.siteHasBadCredentials(any())).thenReturn(!value)

    private suspend fun stubValidate(outcome: ApplicationPasswordValidator.Outcome) =
        whenever(applicationPasswordValidator.validate(any())).thenReturn(outcome)

    /**
     * The real validator talks through `getApplicationPasswordClient`, whose notifier reports a 401
     * back to the source — so a revoked credential fires onRequestedWithInvalidAuthentication during
     * the very heal that is fixing it. Plain `thenReturn` stubs hide that feedback entirely.
     */
    private suspend fun stubValidateFiringNotifierOn401(vararg outcomes: ApplicationPasswordValidator.Outcome) {
        var call = 0
        whenever(applicationPasswordValidator.validate(any())).thenAnswer {
            val outcome = outcomes[minOf(call, outcomes.lastIndex)]
            call++
            if (outcome == ApplicationPasswordValidator.Outcome.Invalid) {
                source.onRequestedWithInvalidAuthentication(site)
            }
            outcome
        }
    }

    private suspend fun stubMintSuccess() =
        whenever(siteStore.createApplicationPassword(any())).thenReturn(
            OnApplicationPasswordCreated(site, ApplicationPasswordCredentials("user", "pass", uuid = "u"))
        )

    /** A listener is registered (an activity is in the foreground), so prompts are delivered. */
    private fun stubReauthListenerPresent() =
        whenever(applicationPasswordReauthNotifier.notifyReauthRequired(any())).thenReturn(true)

    private suspend fun stubMintFailure() =
        whenever(siteStore.createApplicationPassword(any())).thenReturn(
            OnApplicationPasswordCreated(site, BaseNetworkError(GenericErrorType.UNKNOWN, "fail"), notSupported = false)
        )

    private suspend fun stubCapabilityProbe(ok: Boolean, cached: Boolean = false) {
        whenever(editorSettingsRepository.fetchEditorCapabilitiesForSite(any())).thenReturn(ok)
        // `ok || hasCache` short-circuits, so only stub the cache when the live probe failed.
        if (!ok) whenever(editorSettingsRepository.hasCachedCapabilities(any())).thenReturn(cached)
    }

    // region auth stage

    @Test
    fun `given valid stored credentials, then provisioned and ready`() = test {
        stubHasStoredCredentials(true)
        stubValidate(ApplicationPasswordValidator.Outcome.Valid)
        stubCapabilityProbe(ok = true)

        assertThat(source.await(site)).isEqualTo(SiteReadiness.Ready)
        verify(siteStore, never()).createApplicationPassword(any())
    }

    @Test
    fun `given no credentials, then mints and is ready`() = test {
        stubHasStoredCredentials(false)
        stubMintSuccess()
        stubCapabilityProbe(ok = true)

        assertThat(source.await(site)).isEqualTo(SiteReadiness.Ready)
        verify(siteStore).createApplicationPassword(any())
    }

    @Test
    fun `given mint fails with no prior credentials, then needs first-time auth`() = test {
        stubHasStoredCredentials(false)
        stubMintFailure()

        val result = source.await(site)

        assertThat(result).isEqualTo(SiteReadiness.NeedsAuth(SiteAuthState.Unprovisionable(hadCredentials = false)))
        verify(editorSettingsRepository, never()).fetchEditorCapabilitiesForSite(any())
    }

    @Test
    fun `given mint fails, then the failure is tracked once per site`() = test {
        stubHasStoredCredentials(false)
        stubMintFailure()

        source.await(site)
        source.invalidate(site)
        source.await(site)

        verify(siteStore, times(2)).createApplicationPassword(any())
        verify(analyticsTrackerWrapper, times(1)).track(
            Stat.APPLICATION_PASSWORD_BACKGROUND_CREATION_FAILED,
            site,
            mapOf("not_supported" to false, "had_credentials" to false)
        )
    }

    @Test
    fun `given mint succeeds, then no failure is tracked`() = test {
        stubHasStoredCredentials(false)
        stubMintSuccess()
        stubCapabilityProbe(ok = true)

        source.await(site)

        verify(analyticsTrackerWrapper, never()).track(
            eq(Stat.APPLICATION_PASSWORD_BACKGROUND_CREATION_FAILED),
            any<SiteModel>(),
            any<Map<String, Any?>>()
        )
    }

    @Test
    fun `given stored credentials that fail to mint, then needs re-auth`() = test {
        stubHasStoredCredentials(true)
        stubValidate(ApplicationPasswordValidator.Outcome.Invalid)
        stubMintFailure()

        val result = source.await(site)

        assertThat(result).isEqualTo(SiteReadiness.NeedsAuth(SiteAuthState.Unprovisionable(hadCredentials = true)))
        verify(siteStore).deleteStoredApplicationPasswordCredentials(any())
    }

    @Test
    fun `given a transient validation error while offline, then provisioning and no mint or probe`() = test {
        stubHasStoredCredentials(true)
        stubValidate(ApplicationPasswordValidator.Outcome.NetworkUnavailable)
        whenever(networkUtilsWrapper.isNetworkAvailable()).thenReturn(false)

        val result = source.await(site)

        assertThat(result).isEqualTo(SiteReadiness.NeedsAuth(SiteAuthState.Provisioning))
        verify(siteStore, never()).createApplicationPassword(any())
        verify(editorSettingsRepository, never()).fetchEditorCapabilitiesForSite(any())
    }

    @Test
    fun `given the site is gone from the store, then unprovisionable`() = test {
        whenever(siteStore.getSiteByLocalId(TEST_SITE_LOCAL_ID)).thenReturn(null)

        val result = source.await(site)

        assertThat(result).isEqualTo(SiteReadiness.NeedsAuth(SiteAuthState.Unprovisionable(hadCredentials = false)))
    }

    @Test
    fun `given a WPCom Simple site, then it detects capabilities without minting`() = test {
        val simple = SiteModel().apply {
            id = TEST_SITE_LOCAL_ID
            url = "https://simple.wordpress.com"
            setIsWPCom(true) // isWPComSimpleSite = isWPCom && !isWPComAtomic
            wpApiRestUrl = "https://simple.wordpress.com/wp-json"
        }
        whenever(siteStore.getSiteByLocalId(TEST_SITE_LOCAL_ID)).thenReturn(simple)
        stubCapabilityProbe(ok = true)

        assertThat(source.await(simple)).isEqualTo(SiteReadiness.Ready)
        // No application password applies — it must not validate or mint, just probe via the proxy.
        verify(applicationPasswordValidator, never()).validate(any())
        verify(siteStore, never()).createApplicationPassword(any())
    }

    // endregion

    // region recovery + capability stages

    @Test
    fun `given provisioned with a missing REST root, then it recovers and persists the url`() = test {
        site.wpApiRestUrl = ""
        stubHasStoredCredentials(true)
        stubValidate(ApplicationPasswordValidator.Outcome.Valid)
        whenever(siteApiRestUrlRecoverer.discoverApiRootUrl(site.url))
            .thenReturn("https://test.example.com/custom-rest")
        stubCapabilityProbe(ok = true)

        source.await(site)

        verify(siteApiRestUrlRecoverer).persistApiRootUrl(eq(site.id), eq("https://test.example.com/custom-rest"))
    }

    @Test
    fun `given a provisioned self-hosted site without XML-RPC, then it recovers and persists xmlRpcUrl`() = test {
        val selfHosted = SiteModel().apply {
            id = TEST_SITE_LOCAL_ID
            url = "https://selfhosted.example.com"
            wpApiRestUrl = "https://selfhosted.example.com/wp-json" // REST branch short-circuits
            // not WP.com and no xmlRpcUrl → the XML-RPC branch runs
        }
        whenever(siteStore.getSiteByLocalId(TEST_SITE_LOCAL_ID)).thenReturn(selfHosted)
        stubHasStoredCredentials(true)
        stubValidate(ApplicationPasswordValidator.Outcome.Valid)
        stubCapabilityProbe(ok = true)
        whenever(siteXmlRpcUrlRecoverer.discoverAndVerifyXmlRpcUrl(selfHosted))
            .thenReturn(XmlRpcRecovery.Recovered("https://selfhosted.example.com/xmlrpc.php"))

        source.await(selfHosted)

        verify(siteXmlRpcUrlRecoverer)
            .persistXmlRpcUrl(eq(TEST_SITE_LOCAL_ID), eq("https://selfhosted.example.com/xmlrpc.php"))
        assertThat(source.isXmlRpcUnavailable(TEST_SITE_LOCAL_ID)).isFalse
    }

    @Test
    fun `given the XML-RPC column write throws, then a successful probe still settles Ready`() = test {
        // Recovery is best effort and ends in an unguarded WellSql update. Left to propagate, that
        // throw cancels the sibling capability probe through the enclosing coroutineScope and the
        // whole site settles Unreachable — discarding a probe that already succeeded (#22944 review).
        val selfHosted = selfHostedWithoutXmlRpc()
        whenever(siteXmlRpcUrlRecoverer.discoverAndVerifyXmlRpcUrl(selfHosted))
            .thenReturn(XmlRpcRecovery.Recovered("https://selfhosted.example.com/xmlrpc.php"))
        whenever(siteXmlRpcUrlRecoverer.persistXmlRpcUrl(any(), any()))
            .thenThrow(RuntimeException("database is locked"))

        assertThat(source.await(selfHosted)).isEqualTo(SiteReadiness.Ready)
    }

    @Test
    fun `given the REST root write throws, then a successful probe still settles Ready`() = test {
        // Same hole on the other branch, where the write runs before detectCapabilities.
        val site = SiteModel().apply {
            id = TEST_SITE_LOCAL_ID
            url = "https://test.example.com"
            xmlRpcUrl = "https://test.example.com/xmlrpc.php" // XML-RPC branch short-circuits
            // no wpApiRestUrl -> the REST recovery branch runs
        }
        whenever(siteStore.getSiteByLocalId(TEST_SITE_LOCAL_ID)).thenReturn(site)
        stubHasStoredCredentials(true)
        stubValidate(ApplicationPasswordValidator.Outcome.Valid)
        stubCapabilityProbe(ok = true)
        whenever(siteApiRestUrlRecoverer.discoverApiRootUrl(any()))
            .thenReturn("https://test.example.com/custom-rest")
        whenever(siteApiRestUrlRecoverer.persistApiRootUrl(any(), any()))
            .thenThrow(RuntimeException("database is locked"))

        assertThat(source.await(site)).isEqualTo(SiteReadiness.Ready)
    }

    @Test
    fun `given XML-RPC recovery reaches a definitive negative, then the site is flagged unavailable`() = test {
        val selfHosted = selfHostedWithoutXmlRpc()
        whenever(siteXmlRpcUrlRecoverer.discoverAndVerifyXmlRpcUrl(selfHosted))
            .thenReturn(XmlRpcRecovery.Unavailable)

        source.await(selfHosted)

        verify(siteXmlRpcUrlRecoverer, never()).persistXmlRpcUrl(any(), any())
        assertThat(source.isXmlRpcUnavailable(TEST_SITE_LOCAL_ID)).isTrue
    }

    @Test
    fun `given XML-RPC recovery is inconclusive, then the site is not flagged unavailable`() = test {
        // A transient discovery failure (e.g. a 429) must not license the XML-RPC-disabled card.
        val selfHosted = selfHostedWithoutXmlRpc()
        whenever(siteXmlRpcUrlRecoverer.discoverAndVerifyXmlRpcUrl(selfHosted))
            .thenReturn(XmlRpcRecovery.Inconclusive)

        source.await(selfHosted)

        verify(siteXmlRpcUrlRecoverer, never()).persistXmlRpcUrl(any(), any())
        assertThat(source.isXmlRpcUnavailable(TEST_SITE_LOCAL_ID)).isFalse
    }

    private suspend fun selfHostedWithoutXmlRpc(): SiteModel {
        val selfHosted = SiteModel().apply {
            id = TEST_SITE_LOCAL_ID
            url = "https://selfhosted.example.com"
            wpApiRestUrl = "https://selfhosted.example.com/wp-json" // REST branch short-circuits
            // not WP.com and no xmlRpcUrl → the XML-RPC branch runs
        }
        whenever(siteStore.getSiteByLocalId(TEST_SITE_LOCAL_ID)).thenReturn(selfHosted)
        stubHasStoredCredentials(true)
        stubValidate(ApplicationPasswordValidator.Outcome.Valid)
        stubCapabilityProbe(ok = true)
        return selfHosted
    }

    @Test
    fun `given probe fails while offline, then transient error`() = test {
        stubHasStoredCredentials(true)
        stubValidate(ApplicationPasswordValidator.Outcome.Valid)
        stubCapabilityProbe(ok = false)
        whenever(networkUtilsWrapper.isNetworkAvailable()).thenReturn(false)

        assertThat(source.await(site)).isEqualTo(SiteReadiness.TransientError)
    }

    @Test
    fun `given probe fails while online, then unreachable`() = test {
        stubHasStoredCredentials(true)
        stubValidate(ApplicationPasswordValidator.Outcome.Valid)
        stubCapabilityProbe(ok = false)
        whenever(networkUtilsWrapper.isNetworkAvailable()).thenReturn(true)

        assertThat(source.await(site)).isEqualTo(SiteReadiness.Unreachable)
    }

    @Test
    fun `given probe fails but capabilities are cached, then ready`() = test {
        stubHasStoredCredentials(true)
        stubValidate(ApplicationPasswordValidator.Outcome.Valid)
        stubCapabilityProbe(ok = false, cached = true)

        assertThat(source.await(site)).isEqualTo(SiteReadiness.Ready)
    }

    // endregion

    // region single-flight / dedup / invalidate / clear

    @Test
    fun `given a prior ready run, when awaited again, then it does not re-run`() = test {
        stubHasStoredCredentials(true)
        stubValidate(ApplicationPasswordValidator.Outcome.Valid)
        stubCapabilityProbe(ok = true)

        source.await(site)
        source.await(site)

        verify(applicationPasswordValidator, times(1)).validate(any())
    }

    @Test
    fun `given a prior cache-only ready run, when awaited again, then it re-probes`() = test {
        stubHasStoredCredentials(true)
        stubValidate(ApplicationPasswordValidator.Outcome.Valid)
        // Ready served from stale cache (live probe failing) must NOT latch the dedup gate, so the
        // next access re-probes and can refresh / surface a genuine failure (#22944 c3).
        stubCapabilityProbe(ok = false, cached = true)

        source.await(site)
        source.await(site)

        verify(applicationPasswordValidator, times(2)).validate(any())
    }

    @Test
    fun `given a prior ready run, when invalidated, then it re-runs`() = test {
        stubHasStoredCredentials(true)
        stubValidate(ApplicationPasswordValidator.Outcome.Valid)
        stubCapabilityProbe(ok = true)

        source.await(site)
        source.invalidate(site)
        source.await(site)

        verify(applicationPasswordValidator, times(2)).validate(any())
    }

    @Test
    fun `given a ready site, when cleared, then the next run re-runs`() = test {
        stubHasStoredCredentials(true)
        stubValidate(ApplicationPasswordValidator.Outcome.Valid)
        stubCapabilityProbe(ok = true)

        source.await(site)
        source.clear()
        source.await(site)

        verify(applicationPasswordValidator, times(2)).validate(any())
    }

    // endregion

    // region invalid-auth re-provisioning

    @Test
    fun `registers as an invalid-auth listener on construction`() {
        verify(wpAppNotifierHandler).addListener(source)
    }

    @Test
    fun `given a ready site, when auth is reported invalid, then it re-runs`() = test {
        stubHasStoredCredentials(true)
        stubValidate(ApplicationPasswordValidator.Outcome.Valid)
        stubCapabilityProbe(ok = true)

        source.await(site)
        source.onRequestedWithInvalidAuthentication(site)
        source.await(site)

        verify(applicationPasswordValidator, times(2)).validate(any())
    }

    @Test
    fun `given a 401-triggered heal succeeds, then no reauth is requested`() = test {
        stubHasStoredCredentials(true)
        stubValidate(ApplicationPasswordValidator.Outcome.Invalid) // creds revoked -> wiped
        stubMintSuccess() // re-mint heals silently (WP.com-connected)
        stubCapabilityProbe(ok = true)

        source.onRequestedWithInvalidAuthentication(site)
        source.await(site)

        verify(siteStore).createApplicationPassword(any())
        verify(applicationPasswordReauthNotifier, never()).notifyReauthRequired(any())
    }

    @Test
    fun `given a 401-triggered heal fails, then reauth is requested`() = test {
        stubReauthListenerPresent()
        stubHasStoredCredentials(true)
        stubValidate(ApplicationPasswordValidator.Outcome.Invalid)
        stubMintFailure()

        source.onRequestedWithInvalidAuthentication(site)
        source.await(site)

        verify(applicationPasswordReauthNotifier).notifyReauthRequired(site.url)
    }

    @Test
    fun `given the reauth notifier throws, then the pipeline still settles off probing`() = test {
        stubHasStoredCredentials(true)
        stubValidate(ApplicationPasswordValidator.Outcome.Invalid)
        stubMintFailure()
        // The post-settle reauth escalation runs on the non-supervisor appScope; a throw here must be
        // contained, not allowed to cancel the scope and wedge provisioning for every site (#22944 c1).
        whenever(applicationPasswordReauthNotifier.notifyReauthRequired(any()))
            .thenThrow(RuntimeException("boom"))

        source.onRequestedWithInvalidAuthentication(site)
        val result = source.await(site)

        assertThat(result)
            .isEqualTo(SiteReadiness.NeedsAuth(SiteAuthState.Unprovisionable(hadCredentials = true)))
    }

    @Test
    fun `given a 401 during an active run, the deferred heal still escalates a dead credential`() = test {
        stubReauthListenerPresent()
        stubHasStoredCredentials(true)
        // The active run validates the not-yet-revoked credential (Valid -> Ready); the deferred re-heal
        // then sees it revoked (Invalid) and can't re-mint, so it must escalate rather than be swallowed
        // by the run that was already in flight when the 401 arrived (#22944 c2).
        whenever(applicationPasswordValidator.validate(any()))
            .thenReturn(ApplicationPasswordValidator.Outcome.Valid)
            .thenReturn(ApplicationPasswordValidator.Outcome.Invalid)
        stubCapabilityProbe(ok = true)
        stubMintFailure()

        source.stateFor(site)                                 // launch the run; it stays active (not yet run)
        source.onRequestedWithInvalidAuthentication(site) // 401 while the run is active -> defer the heal
        testScheduler.advanceUntilIdle()                      // run the active run, then the deferred heal

        verify(applicationPasswordReauthNotifier).notifyReauthRequired(site.url)
    }

    @Test
    fun `given no listener for the re-auth prompt, then the episode is not consumed`() = test {
        // Activities register their listener in onResume, so a heal settling while the app is
        // backgrounded has nobody to tell. Recording it as prompted would burn the single
        // per-episode escalation on an empty listener map (#22944 review).
        stubHasStoredCredentials(true)
        stubValidate(ApplicationPasswordValidator.Outcome.Invalid)
        stubMintFailure()
        whenever(applicationPasswordReauthNotifier.notifyReauthRequired(any())).thenReturn(false)

        source.onRequestedWithInvalidAuthentication(site) // heal settles while nothing is listening
        source.await(site)

        // The app comes back to the foreground: an activity registers, and the onResume run retries
        // the prompt even though it is a routine run.
        stubReauthListenerPresent()
        source.invalidate(site)
        testScheduler.advanceUntilIdle()

        verify(applicationPasswordReauthNotifier, atLeast(2)).notifyReauthRequired(site.url)
    }

    @Test
    fun `given the pipeline throws while offline, then transient rather than unreachable`() = test {
        // The connectivity banner would otherwise stack on the global no-connection banner.
        stubHasStoredCredentials(true)
        whenever(applicationPasswordValidator.validate(any())).thenThrow(RuntimeException("boom"))
        whenever(networkUtilsWrapper.isNetworkAvailable()).thenReturn(false)

        assertThat(source.await(site)).isEqualTo(SiteReadiness.TransientError)
    }

    @Test
    fun `given the pipeline throws while online, then unreachable`() = test {
        stubHasStoredCredentials(true)
        whenever(applicationPasswordValidator.validate(any())).thenThrow(RuntimeException("boom"))
        whenever(networkUtilsWrapper.isNetworkAvailable()).thenReturn(true)

        assertThat(source.await(site)).isEqualTo(SiteReadiness.Unreachable)
    }

    @Test
    fun `given a 401 on a WPCom Simple site, then it is ignored`() = test {
        val simple = SiteModel().apply {
            id = TEST_SITE_LOCAL_ID
            url = "https://simple.wordpress.com"
            setIsWPCom(true) // isWPComSimpleSite = isWPCom && !isWPComAtomic -> bearer-only
        }

        source.onRequestedWithInvalidAuthentication(simple)

        verify(applicationPasswordValidator, never()).validate(any())
        verify(applicationPasswordReauthNotifier, never()).notifyReauthRequired(any())
    }

    @Test
    fun `given an already-unprovisionable site, when 401 arrives, then it does not re-run`() = test {
        stubHasStoredCredentials(false)
        stubMintFailure()

        source.await(site) // settles NeedsAuth(Unprovisionable)
        source.onRequestedWithInvalidAuthentication(site)

        verify(siteStore, times(1)).createApplicationPassword(any())
    }

    @Test
    fun `given a routine run settles unprovisionable, then no reauth is requested`() = test {
        stubHasStoredCredentials(true)
        stubValidate(ApplicationPasswordValidator.Outcome.Invalid)
        stubMintFailure()

        source.await(site) // not 401-triggered, so the failure must not pop re-auth

        verify(applicationPasswordReauthNotifier, never()).notifyReauthRequired(any())
    }

    @Test
    fun `given the site is unreachable while online, then unreachable rather than provisioning`() = test {
        // The validator collapses DNS / timeout / refused / 5xx into NetworkUnavailable so it never
        // wipes credentials on a guess. With the device online that means the *site* is down, which is
        // the connectivity banner's case — reporting Provisioning here hides the banner entirely and
        // loses the one state it was written for (#22944 c2).
        stubHasStoredCredentials(true)
        stubValidate(ApplicationPasswordValidator.Outcome.NetworkUnavailable)
        whenever(networkUtilsWrapper.isNetworkAvailable()).thenReturn(true)

        val result = source.await(site)

        assertThat(result).isEqualTo(SiteReadiness.Unreachable)
        verify(siteStore, never()).createApplicationPassword(any())
        verify(editorSettingsRepository, never()).fetchEditorCapabilitiesForSite(any())
    }

    @Test
    fun `given the pipeline's own request 401s every run, then healing stops instead of looping`() = test {
        // The WP.com bearer client used for capability detection raises the same invalid-auth
        // notification as a revoked application password. With a rejected bearer token the app password
        // validates fine every run, so an unguarded heal relaunches the pipeline forever (#22944 c1).
        stubHasStoredCredentials(true)
        stubValidate(ApplicationPasswordValidator.Outcome.Valid)
        whenever(editorSettingsRepository.fetchEditorCapabilitiesForSite(any())).thenAnswer {
            source.onRequestedWithInvalidAuthentication(site)
            true
        }

        source.await(site)
        testScheduler.advanceUntilIdle()

        // One routine run plus exactly one heal; the heal proved re-provisioning changes nothing.
        verify(applicationPasswordValidator, times(2)).validate(any())
        verify(siteStore, never()).createApplicationPassword(any())
    }

    @Test
    fun `given validation's own 401 during a successful heal, then no redundant re-heal and healing stays enabled`() =
        test {
            // The heal's validate sees the revoked credential (Invalid) and its notifier fires mid-run;
            // the mint then succeeds. The deferred heal must notice the run already re-minted and stand
            // down, or it re-validates the fresh password, records "changed nothing", and permanently
            // disables healing for the site (#22944 review c2).
            val selfHosted = SiteModel().apply {
                id = TEST_SITE_LOCAL_ID
                url = "https://test.example.com"
                wpApiRestUrl = "https://test.example.com/wp-json"
                xmlRpcUrl = "https://test.example.com/xmlrpc.php"
            }
            whenever(siteStore.getSiteByLocalId(TEST_SITE_LOCAL_ID)).thenReturn(selfHosted)
            stubHasStoredCredentials(true)
            stubValidateFiringNotifierOn401(ApplicationPasswordValidator.Outcome.Invalid)
            stubMintSuccess()
            stubCapabilityProbe(ok = true)

            source.onRequestedWithInvalidAuthentication(site)
            source.await(site)
            testScheduler.advanceUntilIdle()

            // Exactly one heal: the deferred one stood down because the run had already re-minted.
            verify(siteStore, times(1)).createApplicationPassword(any())
            verify(applicationPasswordReauthNotifier, never()).notifyReauthRequired(any())
        }

    @Test
    fun `given a mint that never sticks, then heals stop after the budget is spent`() = test {
        // A host that mints happily but never accepts the result would otherwise re-mint on every
        // 401 forever, accumulating application passwords on the user's account (#22944 review c1).
        stubHasStoredCredentials(true)
        stubValidateFiringNotifierOn401(ApplicationPasswordValidator.Outcome.Invalid)
        stubMintSuccess()
        stubCapabilityProbe(ok = true)

        source.onRequestedWithInvalidAuthentication(site)
        source.await(site)
        repeat(5) {
            source.onRequestedWithInvalidAuthentication(site)
            testScheduler.advanceUntilIdle()
        }

        // Bounded by MAX_CONSECUTIVE_HEALS rather than growing with the number of 401s.
        verify(siteStore, atMost(2)).createApplicationPassword(any())
    }

    @Test
    fun `given an explicit retry while a run is active, then the heal budget is still cleared`() = test {
        // MySiteViewModel.refresh builds the application-password card first, which starts a run
        // synchronously on Main.immediate — so invalidate lands mid-run for exactly the sites that
        // need clearing. The clears must sit above the in-flight guard (#22944 review c4).
        //
        // The site must settle Unreachable, not Ready: Ready latches (so stateFor wouldn't start a
        // run at all) and also resets the budget on its own, either of which hides the bug.
        stubHasStoredCredentials(true)
        stubValidate(ApplicationPasswordValidator.Outcome.Valid)
        stubCapabilityProbe(ok = false, cached = false)
        whenever(networkUtilsWrapper.isNetworkAvailable()).thenReturn(true)

        source.onRequestedWithInvalidAuthentication(site) // heal #1: ConfirmedUnchanged -> budget spent
        source.await(site)
        assertThat(source.await(site)).isEqualTo(SiteReadiness.Unreachable) // never latches
        source.stateFor(site)                             // a run is now in flight, as after buildCard
        source.invalidate(site)                           // pull-to-refresh lands mid-run
        testScheduler.advanceUntilIdle()

        val validationsBeforeRetry = mockingDetails(applicationPasswordValidator).invocations
            .count { it.method.name == "validate" }

        source.onRequestedWithInvalidAuthentication(site) // must be honoured again
        testScheduler.advanceUntilIdle()

        val validationsAfterRetry = mockingDetails(applicationPasswordValidator).invocations
            .count { it.method.name == "validate" }
        assertThat(validationsAfterRetry)
            .describedAs("the 401 after an explicit retry should have started a fresh heal")
            .isGreaterThan(validationsBeforeRetry)
    }

    @Test
    fun `given a heal changed no credentials, then later 401s are ignored`() = test {
        stubHasStoredCredentials(true)
        stubValidate(ApplicationPasswordValidator.Outcome.Valid)
        stubCapabilityProbe(ok = true)

        source.onRequestedWithInvalidAuthentication(site) // heal #1: validates Valid, changes nothing
        source.await(site)
        source.onRequestedWithInvalidAuthentication(site) // must be dropped, not healed again
        testScheduler.advanceUntilIdle()

        verify(applicationPasswordValidator, times(1)).validate(any())
    }

    @Test
    fun `given an explicit retry after a futile heal, then 401s are honoured again`() = test {
        stubHasStoredCredentials(true)
        stubValidate(ApplicationPasswordValidator.Outcome.Valid)
        stubCapabilityProbe(ok = true)

        source.onRequestedWithInvalidAuthentication(site)
        source.await(site)
        source.invalidate(site) // pull-to-refresh clears the futile verdict
        testScheduler.advanceUntilIdle()
        source.onRequestedWithInvalidAuthentication(site)
        testScheduler.advanceUntilIdle()

        // Futile heal, then the invalidate run, then the re-enabled heal.
        verify(applicationPasswordValidator, times(3)).validate(any())
    }

    @Test
    fun `given a heal re-minted the credentials, then later 401s still heal`() = test {
        // A heal that actually replaced the password did something, so it must not be recorded as
        // futile — otherwise one genuine revocation permanently disables healing for the site.
        stubHasStoredCredentials(true)
        stubValidate(ApplicationPasswordValidator.Outcome.Invalid)
        stubMintSuccess()
        stubCapabilityProbe(ok = true)

        source.onRequestedWithInvalidAuthentication(site)
        source.await(site)
        source.onRequestedWithInvalidAuthentication(site)
        testScheduler.advanceUntilIdle()

        verify(siteStore, times(2)).createApplicationPassword(any())
    }

    @Test
    fun `given an unreachable site during a heal, then the heal is not recorded as futile`() = test {
        // The heal never got far enough to confirm the credentials, so it's inconclusive rather than
        // proof that re-provisioning can't help.
        stubHasStoredCredentials(true)
        stubValidate(ApplicationPasswordValidator.Outcome.NetworkUnavailable)
        whenever(networkUtilsWrapper.isNetworkAvailable()).thenReturn(true)

        source.onRequestedWithInvalidAuthentication(site)
        source.await(site)
        source.onRequestedWithInvalidAuthentication(site)
        testScheduler.advanceUntilIdle()

        verify(applicationPasswordValidator, times(2)).validate(any())
    }

    @Test
    fun `given a routine run settles unprovisionable with a 401 pending, then it escalates once`() = test {
        // A routine run never arms the heal flag, so its own tail skips escalation. The deferred handler
        // used to return "already escalated" on that outcome and swallow the 401 entirely, leaving no
        // interactive re-auth and dropping every later 401 via the Unprovisionable guard (#22944 c3).
        stubReauthListenerPresent()
        stubHasStoredCredentials(true)
        stubValidate(ApplicationPasswordValidator.Outcome.Invalid)
        stubMintFailure()

        source.stateFor(site)                            // routine run, still active
        source.onRequestedWithInvalidAuthentication(site) // 401 mid-run -> deferred
        testScheduler.advanceUntilIdle()

        verify(applicationPasswordReauthNotifier, times(1)).notifyReauthRequired(site.url)
        // The run already made a terminal mint attempt; relaunching would only re-fail it.
        verify(siteStore, times(1)).createApplicationPassword(any())
    }

    // endregion

    // region blocked Authorization header

    private suspend fun stubNewlyIssuedMint() =
        whenever(siteStore.createApplicationPassword(any())).thenReturn(
            OnApplicationPasswordCreated(
                site,
                ApplicationPasswordCredentials("user", "pass", uuid = "u"),
                isNewlyIssued = true,
            )
        )

    private suspend fun stubAuthorizationHeaderBlocked(blocked: Boolean) {
        whenever(applicationPasswordLoginHelper.isAuthorizationHeaderBlocked(any(), any())).thenReturn(blocked)
        if (blocked) {
            whenever(siteStore.revokeApplicationPassword(any(), any())).thenReturn(OnApplicationPasswordDeleted(site))
        }
    }

    @Test
    fun `given the server blocks the Authorization header, then the minted password is revoked`() = test {
        stubHasStoredCredentials(false)
        stubNewlyIssuedMint()
        stubAuthorizationHeaderBlocked(true)

        assertThat(source.await(site))
            .isEqualTo(SiteReadiness.NeedsAuth(SiteAuthState.AuthorizationHeaderBlocked))
        verify(siteStore).revokeApplicationPassword(site, "u")
        verify(editorSettingsRepository, never()).fetchEditorCapabilitiesForSite(any())
    }

    @Test
    fun `given the server blocks the Authorization header, then later runs do not mint again`() = test {
        stubHasStoredCredentials(false)
        stubNewlyIssuedMint()
        stubAuthorizationHeaderBlocked(true)

        source.await(site)
        source.await(site)

        verify(siteStore, times(1)).createApplicationPassword(any())
    }

    @Test
    fun `given the server blocked the Authorization header, when invalidated, then it mints again`() = test {
        stubHasStoredCredentials(false)
        stubNewlyIssuedMint()
        stubAuthorizationHeaderBlocked(true)

        source.await(site)
        source.invalidate(site)
        source.await(site)

        verify(siteStore, times(2)).createApplicationPassword(any())
    }

    @Test
    fun `given the server blocked the Authorization header, when invalidated mid-run, then it still mints again`() =
        test {
            // Pull-to-refresh builds the card first, which starts a run, and only then invalidates. Here
            // invalidate lands right after that run read the blocked verdict, so the run itself can't retry.
            stubHasStoredCredentials(false)
            stubNewlyIssuedMint()
            stubAuthorizationHeaderBlocked(true)
            source.await(site)
            var invalidated = false
            whenever(appLogWrapper.d(any(), any())).thenAnswer { invocation ->
                if (!invalidated && invocation.getArgument<String>(1).contains("Authorization header is blocked")) {
                    invalidated = true
                    source.invalidate(site)
                }
                Unit
            }

            source.await(site)
            testScheduler.advanceUntilIdle()

            assertThat(invalidated).isTrue()
            verify(siteStore, times(2)).createApplicationPassword(any())
        }

    @Test
    fun `given the server blocked the Authorization header, when a 401 arrives, then it never prompts re-auth`() =
        test {
            // Upgrading users may still hold a password the host blocks: validation 401s through the
            // notifier, the run re-mints and finds the header blocked. Re-authenticating would only mint
            // another unusable password.
            stubReauthListenerPresent()
            stubHasStoredCredentials(true)
            stubValidateFiringNotifierOn401(ApplicationPasswordValidator.Outcome.Invalid)
            stubNewlyIssuedMint()
            stubAuthorizationHeaderBlocked(true)

            source.stateFor(site)
            testScheduler.advanceUntilIdle()
            source.onRequestedWithInvalidAuthentication(site)
            testScheduler.advanceUntilIdle()

            assertThat(source.stateFor(site).value)
                .isEqualTo(SiteReadiness.NeedsAuth(SiteAuthState.AuthorizationHeaderBlocked))
            verify(siteStore).revokeApplicationPassword(site, "u")
            verify(applicationPasswordReauthNotifier, never()).notifyReauthRequired(any())
            verify(siteStore, times(1)).createApplicationPassword(any())
        }

    @Test
    fun `given the server passes the Authorization header, then the minted password is kept`() = test {
        stubHasStoredCredentials(false)
        stubNewlyIssuedMint()
        stubAuthorizationHeaderBlocked(false)
        stubCapabilityProbe(ok = true)

        assertThat(source.await(site)).isEqualTo(SiteReadiness.Ready)
        verify(siteStore, never()).revokeApplicationPassword(any(), any())
    }

    @Test
    fun `given the mint returned stored credentials, then the Authorization header is not checked`() = test {
        // A revoked password gets the same response as a blocked header, so only a password the site
        // issued in this call can be checked.
        stubHasStoredCredentials(false)
        stubMintSuccess()
        stubCapabilityProbe(ok = true)

        assertThat(source.await(site)).isEqualTo(SiteReadiness.Ready)
        verify(applicationPasswordLoginHelper, never()).isAuthorizationHeaderBlocked(any(), any())
    }

    // endregion

    // region password-created notice

    @Test
    fun `given a newly issued password, then the site gets a notice to explain the email`() = test {
        stubHasStoredCredentials(false)
        stubNewlyIssuedMint()
        stubAuthorizationHeaderBlocked(false)
        stubCapabilityProbe(ok = true)

        source.await(site)

        assertThat(applicationPasswordCreatedNotifier.pendingSiteIds.value).containsExactly(TEST_SITE_LOCAL_ID)
    }

    @Test
    fun `given the mint returned stored credentials, then there is no notice`() = test {
        // Nothing was added to the user's profile, so the site sent no email to explain.
        stubHasStoredCredentials(false)
        stubMintSuccess()
        stubCapabilityProbe(ok = true)

        source.await(site)

        assertThat(applicationPasswordCreatedNotifier.pendingSiteIds.value).isEmpty()
    }

    @Test
    fun `given valid stored credentials, then there is no notice`() = test {
        stubHasStoredCredentials(true)
        stubValidate(ApplicationPasswordValidator.Outcome.Valid)
        stubCapabilityProbe(ok = true)

        source.await(site)

        assertThat(applicationPasswordCreatedNotifier.pendingSiteIds.value).isEmpty()
    }

    @Test
    fun `given the server blocks the Authorization header, then there is no notice`() = test {
        // The password was revoked again, and the site's own email already names it; a notice saying
        // the app connects with it would be wrong, because it never could.
        stubHasStoredCredentials(false)
        stubNewlyIssuedMint()
        stubAuthorizationHeaderBlocked(true)

        source.await(site)

        assertThat(applicationPasswordCreatedNotifier.pendingSiteIds.value).isEmpty()
    }

    @Test
    fun `given a pending notice, when cleared, then it survives`() = test {
        // clear() runs on a WP.com sign-out, which leaves self-hosted sites in place. Their notice
        // is never regenerated, so dropping it here would lose the only explanation for the email.
        stubHasStoredCredentials(false)
        stubNewlyIssuedMint()
        stubAuthorizationHeaderBlocked(false)
        stubCapabilityProbe(ok = true)
        source.await(site)
        assertThat(applicationPasswordCreatedNotifier.pendingSiteIds.value).containsExactly(TEST_SITE_LOCAL_ID)

        source.clear()

        assertThat(applicationPasswordCreatedNotifier.pendingSiteIds.value).containsExactly(TEST_SITE_LOCAL_ID)
    }

    // endregion

    // region failure containment

    @Test
    fun `given a stage throws, when awaited, then it settles off Probing`() = test {
        // An unhandled throw inside the pipeline (here getSiteByLocalId failing like a SQLiteException)
        // must not escape launchPipeline's appScope.launch: if it does, flow.value is never assigned, so
        // every consumer is wedged on Probing and the shared appScope is cancelled. The run has to turn
        // an unexpected failure into a terminal readiness instead.
        whenever(siteStore.getSiteByLocalId(TEST_SITE_LOCAL_ID))
            .thenThrow(RuntimeException("DB read failed"))

        assertThat(source.await(site)).isNotEqualTo(SiteReadiness.Probing)
    }

    // endregion
}
