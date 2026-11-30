package org.wordpress.android.fluxc.network.rest.wpapi.site

import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.wordpress.android.fluxc.model.PostFormatModel
import org.wordpress.android.fluxc.model.SiteModel
import org.wordpress.android.fluxc.network.rest.wpapi.rs.WpApiClientProvider
import org.wordpress.android.fluxc.store.SiteStore.PostFormatsErrorType
import org.wordpress.android.fluxc.utils.AppLogWrapper
import rs.wordpress.api.kotlin.WpApiClient
import rs.wordpress.api.kotlin.WpRequestResult
import uniffi.wp_api.RequestMethod
import uniffi.wp_api.SparseThemeWithViewContext
import uniffi.wp_api.ThemeSupports
import uniffi.wp_api.ThemeSupportsData
import uniffi.wp_api.ThemesRequestFilterListWithViewContextResponse
import uniffi.wp_api.WpErrorCode
import uniffi.wp_api.WpNetworkHeaderMap

@RunWith(RobolectricTestRunner::class)
class SiteRsApiRestClientTest {
    @Mock private lateinit var appLogWrapper: AppLogWrapper
    @Mock private lateinit var wpApiClientProvider: WpApiClientProvider
    @Mock private lateinit var wpApiClient: WpApiClient

    private lateinit var client: SiteRsApiRestClient

    private val site = SiteModel().apply {
        id = 1
        url = "https://example.com"
    }

    @Before
    fun setUp() {
        MockitoAnnotations.openMocks(this)
        whenever(wpApiClientProvider.getWpApiClient(site)).thenReturn(wpApiClient)
        client = SiteRsApiRestClient(appLogWrapper, wpApiClientProvider)
    }

    @Test
    fun `the formats the active theme declares are returned with their display names`() = runTest {
        themeSupporting("standard", "aside", "gallery")

        val payload = client.fetchPostFormats(site)

        assertThat(payload.isError).isFalse
        assertThat(payload.postFormats.asPairs()).containsExactly(
            "standard" to "Standard",
            "aside" to "Aside",
            "gallery" to "Gallery"
        )
    }

    /**
     * `theme_supports.formats` is the theme's own declaration, which doesn't have to name
     * `standard` even though every theme supports it.
     */
    @Test
    fun `standard is included even when the theme does not declare it`() = runTest {
        themeSupporting("aside")

        val payload = client.fetchPostFormats(site)

        assertThat(payload.postFormats.asPairs()).containsExactly(
            "standard" to "Standard",
            "aside" to "Aside"
        )
    }

    /**
     * A theme declaring nothing is not a site without post formats: the XML-RPC path this replaces
     * answered with every format WordPress knows regardless of the theme, and both legacy pickers
     * show that set anyway.
     */
    @Test
    fun `a theme that declares no format support falls back to the formats core knows`() = runTest {
        themeSupporting()

        val payload = client.fetchPostFormats(site)

        assertThat(payload.isError).isFalse
        assertThat(payload.postFormats.map { it.slug }).containsExactly(
            "standard", "aside", "audio", "chat", "gallery", "image", "link", "quote", "status", "video"
        )
    }

    /**
     * Core has no endpoint reporting a format's display name, so a slug it doesn't know can only be
     * labelled from the slug itself -- and a raw slug is not something to put in a picker.
     */
    @Test
    fun `a format core does not know is labelled from its slug`() = runTest {
        themeSupporting("standard", "my-own-format")

        val payload = client.fetchPostFormats(site)

        assertThat(payload.postFormats.asPairs()).containsExactly(
            "standard" to "Standard",
            "my-own-format" to "My Own Format"
        )
    }

    /**
     * An empty list on a failed request would be stored as the site's formats, replacing the ones
     * already there, so the failure has to reach the payload.
     */
    @Test
    fun `a failed request reports the error rather than an empty format list`() = runTest {
        whenever(wpApiClient.request<ThemesRequestFilterListWithViewContextResponse>(any())).thenReturn(
            WpRequestResult.WpError(
                errorCode = WpErrorCode.CustomException("http_request_failed"),
                errorMessage = "cURL error 28: Operation timed out",
                statusCode = 500u,
                response = "",
                requestUrl = "",
                requestMethod = RequestMethod.GET
            )
        )

        val payload = client.fetchPostFormats(site)

        assertThat(payload.isError).isTrue
        assertThat(payload.error.type).isEqualTo(PostFormatsErrorType.GENERIC_ERROR)
        assertThat(payload.postFormats).isEmpty()
    }

    /**
     * Building the client throws rather than answering with a failed result when the site's stored
     * application-password credentials couldn't be decrypted -- and `SiteStore` dispatches this
     * from a coroutine scope with no exception handler, so a throw here would take the app down.
     */
    @Test
    fun `a client that cannot be built reports a failure rather than throwing`() = runTest {
        whenever(wpApiClientProvider.getWpApiClient(site))
            .thenThrow(NullPointerException("Parameter specified as non-null is null: username"))

        val payload = client.fetchPostFormats(site)

        assertThat(payload.isError).isTrue
        assertThat(payload.error.type).isEqualTo(PostFormatsErrorType.GENERIC_ERROR)
        assertThat(payload.postFormats).isEmpty()
    }

    @Test
    fun `a failed request reports a failure to the slug caller too`() = runTest {
        whenever(wpApiClient.request<ThemesRequestFilterListWithViewContextResponse>(any())).thenReturn(
            WpRequestResult.UnknownError(
                statusCode = 500u,
                response = "Internal Server Error",
                requestUrl = "",
                requestMethod = RequestMethod.GET
            )
        )

        assertThat(client.fetchPostFormatSlugs(site)).isInstanceOf(PostFormatSlugsResult.Failure::class.java)
    }

    private suspend fun themeSupporting(vararg slugs: String) {
        val themeSupports = if (slugs.isEmpty()) {
            emptyMap()
        } else {
            mapOf<ThemeSupports, ThemeSupportsData>(
                ThemeSupports.Formats to ThemeSupportsData.VecString(slugs.toList())
            )
        }
        whenever(wpApiClient.request<ThemesRequestFilterListWithViewContextResponse>(any())).thenReturn(
            WpRequestResult.Success(
                ThemesRequestFilterListWithViewContextResponse(
                    listOf(theme(themeSupports)),
                    mock<WpNetworkHeaderMap>()
                )
            )
        )
    }

    @Suppress("LongParameterList")
    private fun theme(
        themeSupports: Map<ThemeSupports, ThemeSupportsData>
    ) = SparseThemeWithViewContext(
        stylesheet = null,
        template = null,
        requiresPhp = null,
        requiresWp = null,
        textdomain = null,
        version = null,
        screenshot = null,
        author = null,
        authorUri = null,
        description = null,
        name = null,
        tags = null,
        themeUri = null,
        status = null,
        isBlockTheme = null,
        stylesheetUri = null,
        templateUri = null,
        themeSupports = themeSupports,
        defaultTemplateTypes = null
    )

    private fun List<PostFormatModel>.asPairs() = map { it.slug to it.displayName }
}
