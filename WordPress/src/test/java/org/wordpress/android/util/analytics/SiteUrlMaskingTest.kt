package org.wordpress.android.util.analytics

import org.junit.Test
import kotlin.test.assertEquals

class SiteUrlMaskingTest {
    @Test
    fun `yields one value per site`() {
        // The login screen passes the address as typed; the callback carries a normalised site_url.
        // Scheme, case, www, path, trailing slash or dot and IDN form must not split one site in two.
        assertMasked(
            "mysite.com" to "mxxxxe.com",
            "MySite.com" to "mxxxxe.com",
            "WWW.MySite.com/" to "mxxxxe.com",
            "http://mysite.com" to "mxxxxe.com",
            "mysite.com." to "mxxxxe.com",
            " https://mysite.com " to "mxxxxe.com",
            "mysite.com/wp-admin" to "mxxxxe.com",
            "mysite.com/wp-login.php?redirect_to=https://mysite.com/wp-admin" to "mxxxxe.com",
            "https://test.com:8080" to "txxt.com:8080",
            "münchen.de" to "xxxxxxxxxxxxxa.de",
            "https://xn--mnchen-3ya.de" to "xxxxxxxxxxxxxa.de",
            "my_site.com" to "mxxxxxe.com",
        )
    }

    @Test
    fun `masks the domain and keeps the TLD`() {
        assertMasked(
            "https://example.com" to "exxxxxe.com",
            "https://abc.com" to "axc.com",
            "https://a.com" to "x.com",
            "https://ab.com" to "xx.com",
        )
    }

    @Test
    fun `ships nothing but the masked host`() {
        assertMasked(
            "nick@example.com" to "exxxxxe.com",
            "https://user:pass@example.com" to "exxxxxe.com",
            "test.com:x@test.com" to "txxt.com",
            "example.com/~nick/blog?next=x#y" to "exxxxxe.com",
        )
    }

    @Test
    fun `drops a host that is not a domain name`() {
        assertMasked(
            "" to "",
            "https://localhost" to "",
            "192.168.1.5:8080" to "",
            "http://[fd00::1]/" to "",
            "http://[::ffff:192.168.1.5]" to "",
            "example.com:abc" to "",
            "mysite.com.." to "",
            "not a url" to "",
        )
    }

    private fun assertMasked(vararg cases: Pair<String, String>) {
        cases.forEach { (input, expected) ->
            assertEquals(expected, maskSiteUrl(input), input)
        }
    }
}
