package org.wordpress.android.util

import org.assertj.core.api.Assertions.assertThat
import org.junit.Test

class AutolinkUtilsTest {
    @Test
    fun `given null text, when creating links, then null is returned`() {
        assertThat(AutolinkUtils.autoCreateLinks(null)).isNull()
    }

    @Test
    fun `given empty text, when creating links, then it is returned unchanged`() {
        assertThat(AutolinkUtils.autoCreateLinks("")).isEmpty()
    }

    @Test
    fun `given text with a url, when creating links, then the url is wrapped in an anchor`() {
        val result = AutolinkUtils.autoCreateLinks("Read https://example.com/post today")

        assertThat(result).isEqualTo("Read <a href=\"https://example.com/post\">https://example.com/post</a> today")
    }

    @Test
    fun `given urls separated by a space, when creating links, then each url is wrapped`() {
        val result = AutolinkUtils.autoCreateLinks("http://test.com http://test.com")

        assertThat(result).isEqualTo("$TEST_LINK $TEST_LINK")
    }

    @Test
    fun `given urls separated by a newline, when creating links, then each url is wrapped`() {
        val result = AutolinkUtils.autoCreateLinks("http://test.com\nhttp://test.com")

        assertThat(result).isEqualTo("$TEST_LINK\n$TEST_LINK")
    }

    @Test
    fun `given text with an embeddable url, when creating links, then the url is left as plain text`() {
        val text = "Watch https://www.youtube.com/watch?v=abc123"

        assertThat(AutolinkUtils.autoCreateLinks(text)).isEqualTo(text)
    }

    @Test
    fun `given an embeddable url in another case, when creating links, then the url is left as plain text`() {
        val text = "http://youtube.com/WATCH?test"

        assertThat(AutolinkUtils.autoCreateLinks(text)).isEqualTo(text)
    }

    @Test
    fun `given a kickstarter project url, when creating links, then the url is left as plain text`() {
        val text = "testing https://www.kickstarter.com/projects/583173617/raspi-boy-retro-" +
                "handheld-emulation-console-electro ponies"

        assertThat(AutolinkUtils.autoCreateLinks(text)).isEqualTo(text)
    }

    @Test
    fun `given a kickstarter short url, when creating links, then the url is left as plain text`() {
        val text = "testing http://kck.st/2gNq7KK ponies"

        assertThat(AutolinkUtils.autoCreateLinks(text)).isEqualTo(text)
    }

    @Test
    fun `given embeddable and other urls in a sentence, when creating links, then only others are wrapped`() {
        val result = AutolinkUtils.autoCreateLinks("hey http://youtube.com/watch?test salut http://test.com hello")

        assertThat(result).isEqualTo("hey http://youtube.com/watch?test salut $TEST_LINK hello")
    }

    @Test
    fun `given alternating embeddable and other urls, when creating links, then only others are wrapped`() {
        val text = "http://test.com http://www.youtube.com/watch?test http://test.com http://youtu.be/wat"

        val result = AutolinkUtils.autoCreateLinks(text)

        assertThat(result).isEqualTo(
            "$TEST_LINK http://www.youtube.com/watch?test $TEST_LINK http://youtu.be/wat"
        )
    }

    @Test
    fun `given an existing anchor, when creating links, then it is left unchanged`() {
        assertThat(AutolinkUtils.autoCreateLinks(TEST_LINK)).isEqualTo(TEST_LINK)
    }

    @Test
    fun `given a url attached to a word, when creating links, then it is left unchanged`() {
        val text = "testhttp://test.com"

        assertThat(AutolinkUtils.autoCreateLinks(text)).isEqualTo(text)
    }

    @Test
    fun `given a url in quotes, when creating links, then it is left unchanged`() {
        val text = "\"http://test.com\""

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

    companion object {
        private const val TEST_LINK = "<a href=\"http://test.com\">http://test.com</a>"
    }
}
