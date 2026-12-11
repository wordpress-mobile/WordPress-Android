package org.wordpress.android.util

import org.assertj.core.api.Assertions.assertThat
import org.junit.Test

class AutolinkUtilsTest {
    @Test
    fun `given null text, when creating links, then null is returned`() {
        assertThat(AutolinkUtils.autoCreateLinks(null)).isNull()
    }

    @Test
    fun `given text with a url, when creating links, then the url is wrapped in an anchor`() {
        val result = AutolinkUtils.autoCreateLinks("Read https://example.com/post today")

        assertThat(result).isEqualTo("Read <a href=\"https://example.com/post\">https://example.com/post</a> today")
    }

    @Test
    fun `given text with an embeddable url, when creating links, then the url is left as plain text`() {
        val text = "Watch https://www.youtube.com/watch?v=abc123"

        assertThat(AutolinkUtils.autoCreateLinks(text)).isEqualTo(text)
    }

    @Test
    fun `given a url with a dollar sign, when creating links, then it is linked unchanged`() {
        val url = "https://example.com/?q=\$abc"

        val result = AutolinkUtils.autoCreateLinks("See $url")

        assertThat(result).isEqualTo("See <a href=\"$url\">$url</a>")
    }

    @Test
    fun `given a url with a dollar sign and digit, when creating links, then it is linked unchanged`() {
        val url = "https://example.com/?price=\$5"

        val result = AutolinkUtils.autoCreateLinks("See $url")

        assertThat(result).isEqualTo("See <a href=\"$url\">$url</a>")
    }

    @Test
    fun `given a url with a backslash, when creating links, then it is linked unchanged`() {
        val url = "https://example.com/a\\b"

        val result = AutolinkUtils.autoCreateLinks("See $url")

        assertThat(result).isEqualTo("See <a href=\"$url\">$url</a>")
    }

    @Test
    fun `given an embeddable url with a dollar sign, when creating links, then it is left as plain text`() {
        val text = "Watch https://www.youtube.com/watch?v=abc\$def"

        assertThat(AutolinkUtils.autoCreateLinks(text)).isEqualTo(text)
    }
}
