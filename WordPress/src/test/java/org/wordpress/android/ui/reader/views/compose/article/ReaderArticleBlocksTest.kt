package org.wordpress.android.ui.reader.views.compose.article

import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import org.wordpress.android.ui.reader.views.compose.article.ReaderArticleFallback.CLEARTEXT_MEDIA
import org.wordpress.android.ui.reader.views.compose.article.ReaderArticleFallback.IMAGE_IN_LIST
import org.wordpress.android.ui.reader.views.compose.article.ReaderArticleFallback.IMAGE_IN_QUOTE
import org.wordpress.android.ui.reader.views.compose.article.ReaderArticleFallback.IMAGE_IN_TABLE
import org.wordpress.android.ui.reader.views.compose.article.ReaderArticleFallback.LOST_PLAYER
import org.wordpress.android.ui.reader.views.compose.article.ReaderArticleFallback.MERGED_CELLS
import org.wordpress.android.ui.reader.views.compose.article.ReaderArticleFallback.PLUGIN_OBJECT
import org.wordpress.android.ui.reader.views.compose.article.ReaderArticleFallback.SVG

class ReaderArticleBlocksTest {
    @Test
    fun `GIVEN supported content WHEN parsed THEN blocks and no fallbacks`() {
        val parsed = parse("<p>Hello</p><p><img src=\"https://example.com/a.jpg\"></p>")

        assertThat(parsed.blocks).isNotEmpty
        assertThat(parsed.fallbacks).isEmpty()
    }

    @Test
    fun `GIVEN blank html WHEN parsed THEN no blocks to show and no fallbacks`() {
        val parsed = parse("  ")

        assertThat(parsed.blocks).isEmpty()
        assertThat(parsed.fallbacks).isEmpty()
    }

    @Test
    fun `GIVEN cleartext audio WHEN parsed THEN cleartext media`() {
        assertFallbacks("<audio src=\"http://example.com/a.mp3\"></audio>", CLEARTEXT_MEDIA)
    }

    @Test
    fun `GIVEN image in a quote WHEN parsed THEN image in quote`() {
        assertFallbacks("<blockquote><p>Text</p><img src=\"$IMAGE\"></blockquote>", IMAGE_IN_QUOTE)
    }

    @Test
    fun `GIVEN image in a list item WHEN parsed THEN image in list`() {
        assertFallbacks("<ul><li>Text <img src=\"$IMAGE\"></li></ul>", IMAGE_IN_LIST)
    }

    @Test
    fun `GIVEN image in a table cell WHEN parsed THEN image in table`() {
        assertFallbacks("<table><tr><td><img src=\"$IMAGE\"></td><td>Text</td></tr></table>", IMAGE_IN_TABLE)
    }

    @Test
    fun `GIVEN image in a quote inside a list item WHEN parsed THEN the nearest block counts`() {
        assertFallbacks("<ul><li><blockquote><img src=\"$IMAGE\"></blockquote></li></ul>", IMAGE_IN_QUOTE)
    }

    @Test
    fun `GIVEN gallery laid out as a list WHEN parsed THEN no fallback`() {
        val html = "<ul class=\"wp-block-gallery\">" +
            "<li><figure><img src=\"https://example.com/a.jpg\"></figure></li>" +
            "<li><figure><img src=\"https://example.com/b.jpg\"></figure></li></ul>"

        assertThat(parse(html).fallbacks).isEmpty()
    }

    @Test
    fun `GIVEN emoji image in a quote WHEN parsed THEN no fallback`() {
        val html = "<blockquote><p>Hi <img class=\"emoji\" alt=\"x\" src=\"https://s.w.org/x.png\"></p></blockquote>"

        assertThat(parse(html).fallbacks).isEmpty()
    }

    @Test
    fun `GIVEN link in a heading WHEN parsed THEN heading keeps the link`() {
        val parsed = parse("<h2>See <a href=\"https://example.com/more\">more</a></h2>")

        assertThat(parsed.fallbacks).isEmpty()
        assertThat(parsed.blocks).containsExactly(
            ReaderArticleBlock.Heading("See <a href=\"https://example.com/more\">more</a>", 2)
        )
    }

    @Test
    fun `GIVEN coloured heading WHEN parsed THEN its inline colours are dropped`() {
        val parsed = parse("<h2><span style=\"color:#fff\">Light</span> <font color=\"red\">red</font></h2>")

        assertThat(parsed.blocks).containsExactly(ReaderArticleBlock.Heading("<span>Light</span> red", 2))
    }

    @Test
    fun `GIVEN script or style in a heading WHEN parsed THEN only the heading's text is kept`() {
        val parsed = parse("<h2><style>h2{color:red}</style><script>var x = 1;</script>Title</h2>")

        assertThat(parsed.blocks).containsExactly(ReaderArticleBlock.Heading("Title", 2))
    }

    @Test
    fun `GIVEN heading whose only text is in a hidden player WHEN parsed THEN no empty heading`() {
        val parsed = parse(
            "<h2><video style=\"display:none\" src=\"https://example.com/a.mp4\">Can't play this</video></h2>" +
                "<p>Text</p>"
        )

        assertThat(parsed.blocks).containsExactly(ReaderArticleBlock.Paragraph("Text"))
    }

    @Test
    fun `GIVEN linked image in a heading WHEN parsed THEN the image follows the heading`() {
        val parsed = parse("<h1><a href=\"https://example.com/\">Site <img src=\"$IMAGE\"></a></h1>")

        assertThat(parsed.fallbacks).isEmpty()
        assertThat(parsed.blocks).containsExactly(
            ReaderArticleBlock.Heading("<a href=\"https://example.com/\">Site </a>", 1),
            ReaderArticleBlock.Image(IMAGE, caption = null),
        )
    }

    @Test
    fun `GIVEN heading whose text is in a button WHEN parsed THEN the heading keeps it`() {
        val parsed = parse("<h3><button><span>Question</span></button></h3>")

        assertThat(parsed.blocks).containsExactly(ReaderArticleBlock.Heading("<span>Question</span>", 3))
    }

    @Test
    fun `GIVEN file block preview WHEN parsed THEN plugin object`() {
        val html = "<div class=\"wp-block-file\"><object data=\"https://example.com/a.pdf\"></object>" +
            "<a href=\"https://example.com/a.pdf\">a.pdf</a></div>"

        assertFallbacks(html, PLUGIN_OBJECT)
    }

    @Test
    fun `GIVEN drawing outside a link WHEN parsed THEN svg`() {
        assertFallbacks("<p>Text</p><svg><circle r=\"4\"></circle></svg>", SVG)
    }

    @Test
    fun `GIVEN icon inside a link WHEN parsed THEN no fallback`() {
        assertThat(parse("<p><a href=\"https://example.com\"><svg></svg>Link</a></p>").fallbacks).isEmpty()
    }

    @Test
    fun `GIVEN merged table cells WHEN parsed THEN merged cells`() {
        assertFallbacks(
            "<table><tr><td colspan=\"2\">a</td></tr><tr><td>b</td><td>c</td></tr></table>",
            MERGED_CELLS
        )
    }

    @Test
    fun `GIVEN player in a list item WHEN parsed THEN lost player`() {
        assertFallbacks(
            "<ul><li>Watch <iframe src=\"https://www.youtube.com/embed/abc123\"></iframe></li></ul>",
            LOST_PLAYER
        )
    }

    @Test
    fun `GIVEN several gaps WHEN parsed THEN every reason is reported`() {
        val html = "<p><svg></svg></p>" +
            "<ul><li>Text <img src=\"$IMAGE\"></li></ul>" +
            "<table><tr><td rowspan=\"2\">a</td><td>b</td></tr><tr><td>c</td></tr></table>" +
            "<blockquote>Watch <iframe src=\"https://www.youtube.com/embed/abc123\"></iframe></blockquote>"

        assertFallbacks(html, SVG, IMAGE_IN_LIST, MERGED_CELLS, LOST_PLAYER)
    }

    private fun parse(html: String) = ReaderArticleBlocks.parseIfComplete(html, BASE_URL)

    private fun assertFallbacks(html: String, vararg expected: ReaderArticleFallback) {
        val parsed = parse(html)

        assertThat(parsed.blocks).isNull()
        assertThat(parsed.fallbacks).containsExactlyInAnyOrder(*expected)
    }

    private companion object {
        const val BASE_URL = "https://example.com/post/"
        const val IMAGE = "https://example.com/image.jpg"
    }
}
