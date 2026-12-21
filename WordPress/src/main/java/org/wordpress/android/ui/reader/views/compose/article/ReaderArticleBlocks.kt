package org.wordpress.android.ui.reader.views.compose.article

import org.jsoup.Jsoup
import org.jsoup.nodes.Comment
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale

/**
 * A piece of a post's body that the native post detail lays out on its own. Ported from WPFolio's ArticleBlocks.
 */
sealed interface ReaderArticleBlock {
    data class Paragraph(val html: String) : ReaderArticleBlock
    /** [html] is the heading's inline HTML, so its links and emphasis survive */
    data class Heading(val html: String, val level: Int) : ReaderArticleBlock

    /** [width] and [height] come from the HTML, so space can be reserved before the image loads */
    data class Image(
        val url: String,
        val caption: String?,
        val width: Int? = null,
        val height: Int? = null,
    ) : ReaderArticleBlock {
        val aspectRatio: Float? get() = if (width != null && height != null) width.toFloat() / height else null
    }

    /** A WordPress gallery, shown as a grid of [columns]. [caption] belongs to the whole gallery */
    data class Gallery(val images: List<Image>, val columns: Int, val caption: String?) : ReaderArticleBlock

    /** [citation] is the quote's attribution; [pull] marks a pullquote, which stands apart from the text */
    data class Quote(val html: String, val citation: String? = null, val pull: Boolean = false) : ReaderArticleBlock

    /** Rows of cells as inline HTML; the first [headerRows] rows are headings */
    data class Table(val rows: List<List<String>>, val headerRows: Int, val caption: String?) : ReaderArticleBlock
    data class ListItem(val html: String, val marker: String, val depth: Int) : ReaderArticleBlock
    data class Code(val text: String) : ReaderArticleBlock
    data object Rule : ReaderArticleBlock

    /** A WordPress button block: a call to action that opens [url] */
    data class Button(val label: String, val url: String) : ReaderArticleBlock

    /** A `<details>` section, collapsed to its [summary] until tapped */
    data class Details(val summary: String?, val blocks: List<ReaderArticleBlock>) : ReaderArticleBlock

    /**
     * A video played in place on tap. [id] is the host's video ID, or the file URL for [VideoHost.FILE].
     */
    data class Video(
        val host: VideoHost,
        val id: String,
        val poster: String?,
        val width: Int? = null,
        val height: Int? = null,
    ) : ReaderArticleBlock {
        val aspectRatio: Float get() = videoRatio(width, height)
    }

    /**
     * An embed's player (Spotify, SoundCloud, a map, a video host the app doesn't know), loaded live in place.
     * [width] and [height] are the iframe's declared size in CSS pixels; [baseUrl] is the post's site, so the
     * player sees the site as the page embedding it.
     */
    data class Frame(
        val url: String,
        val title: String?,
        val width: Int?,
        val height: Int?,
        val baseUrl: String?,
    ) : ReaderArticleBlock {
        /**
         * The height to use as is: when it's the only size known (as with Spotify's 100%-wide player), or for a
         * wide strip like Bandcamp's, whose controls don't shrink with it and would be cut off if it were scaled
         */
        val fixedHeight: Int? get() = height?.takeIf { width == null || width > it * PLAYER_STRIP_RATIO }
        val aspectRatio: Float get() = videoRatio(width, height)
    }

    /** An audio file, played with the browser's controls */
    data class Audio(val url: String) : ReaderArticleBlock

    /**
     * A social post embedded as a quote, which the [platform]'s script turns into the post. [html] is the quote,
     * stripped of scripts and handlers; [text] and [url] show it as a card until then, or if it never renders.
     */
    data class Social(
        val platform: SocialPlatform,
        val html: String,
        val text: String,
        val url: String?,
    ) : ReaderArticleBlock

    /** Embedded content that can't play in place (cleartext media, an embed WordPress couldn't render), as a link */
    data class Embed(val url: String, val title: String?) : ReaderArticleBlock
}

private const val DEFAULT_VIDEO_RATIO = 16f / 9f
private const val PLAYER_STRIP_RATIO = 2.5f

private fun videoRatio(width: Int?, height: Int?) =
    if (width != null && height != null) width.toFloat() / height else DEFAULT_VIDEO_RATIO

/** [label] is the host's name, or null for a video file, which is labelled with a translated "Video" */
enum class VideoHost(val label: String?) {
    YOUTUBE("YouTube"),
    VIMEO("Vimeo"),
    VIDEOPRESS("VideoPress"),
    FILE(null),
}

/** [className] marks the platform's quote in a post, and [script] turns it into the post */
enum class SocialPlatform(val label: String, val className: String, val script: String) {
    X("X", "twitter-tweet", "https://platform.x.com/widgets.js"),
    INSTAGRAM("Instagram", "instagram-media", "https://www.instagram.com/embed.js"),
    BLUESKY("Bluesky", "bluesky-embed", "https://embed.bsky.app/static/embed.js"),
    TIKTOK("TikTok", "tiktok-embed", "https://www.tiktok.com/embed.js"),
}

/** Why a post opened in the web view rather than as native blocks; each is a gap the blocks could close */
enum class ReaderArticleFallback {
    CLEARTEXT_MEDIA,
    IMAGE_IN_QUOTE,
    IMAGE_IN_LIST,
    IMAGE_IN_TABLE,
    PLUGIN_OBJECT,
    SVG,
    MERGED_CELLS,
    LOST_PLAYER,
    PARSE_ERROR,
}

/** A post's [blocks], or null with every reason in [fallbacks] if it should open in the web view */
data class ReaderArticleParse(
    val blocks: List<ReaderArticleBlock>?,
    val fallbacks: Set<ReaderArticleFallback> = emptySet(),
)

/** Recognises videos from embed, watch and file URLs */
object ReaderVideoLinks {
    private val YOUTUBE = Regex(
        """(?:youtube(?:-nocookie)?\.com/(?:embed/|shorts/|v/|watch\?(?:[^#]*&)?v=)|youtu\.be/)([A-Za-z0-9_-]+)"""
    )
    private val VIMEO = Regex("""(?:player\.vimeo\.com/video/|//(?:www\.)?vimeo\.com/)(\d+)""")
    private val VIDEOPRESS = Regex("""(?:video\.wordpress\.com|videopress\.com)/(?:embed|v)/([A-Za-z0-9]+)""")
    private val FILE = Regex("""\.(?:mp4|m4v|webm|mov)(?:[?#]|$)""", RegexOption.IGNORE_CASE)

    @Suppress("ReturnCount")
    fun parse(
        url: String,
        poster: String? = null,
        width: Int? = null,
        height: Int? = null,
    ): ReaderArticleBlock.Video? {
        fun video(host: VideoHost, id: String, poster: String?) =
            ReaderArticleBlock.Video(host, id, poster, width, height)
        YOUTUBE.find(url)?.groupValues?.get(1)?.let { id ->
            val thumbnail = poster ?: "https://img.youtube.com/vi/$id/hqdefault.jpg"
            return video(VideoHost.YOUTUBE, id, thumbnail)
        }
        VIMEO.find(url)?.groupValues?.get(1)?.let { id ->
            return video(VideoHost.VIMEO, id, poster)
        }
        VIDEOPRESS.find(url)?.groupValues?.get(1)?.let { id ->
            return video(VideoHost.VIDEOPRESS, id, poster)
        }
        // only https files: the player can't load cleartext
        if (url.startsWith("https://") && FILE.containsMatchIn(url)) {
            return video(VideoHost.FILE, url, poster)
        }
        return null
    }
}

/**
 * Splits post HTML into blocks that Compose can lay out natively. Inline markup inside a block stays as HTML for
 * AnnotatedString.fromHtml. Videos become play-in-place blocks, other iframes and audio become live players, and
 * scripts and forms are dropped. Ported from WPFolio.
 */
@Suppress("TooManyFunctions")
object ReaderArticleBlocks {
    private val SKIP = setOf("script", "style", "noscript", "object", "embed", "form", "button", "svg", "input")
    /** What a social post's quote is swapped for before parsing, carrying the post's block in its attributes */
    private const val SOCIAL_TAG = "reader-social"
    /** Elements that become players, including the social posts [replaceSocialQuotes] leaves */
    private const val MEDIA = "iframe, video, audio, $SOCIAL_TAG"
    private val CELLS = setOf("td", "th")


    /** Block-editor, classic shortcode and Jetpack tiled galleries */
    private val GALLERIES = setOf("wp-block-gallery", "gallery", "tiled-gallery", "wp-block-jetpack-tiled-gallery")
    private val GALLERY_SELECTOR = GALLERIES.joinToString { ".$it" }
    private const val GALLERY_ITEM = "figure, .gallery-item, .tiled-gallery-item"
    private val GALLERY_COLUMNS = Regex("""^(?:gallery-)?columns-(\d+)$""")
    private const val MAX_GALLERY_COLUMNS = 3

    /** Widgets WordPress sometimes leaves in content that aren't part of the post */
    private val WIDGET_HOSTS = listOf("widgets.wp.com", "jetpack.wordpress.com")

    /** Images that count views rather than show anything */
    private val TRACKERS = listOf("feeds.feedburner.com", "pixel.wp.com", "stats.wordpress.com", "gravatar.com/avatar")
    private val INLINE = setOf(
        "a", "abbr", "b", "br", "cite", "code", "del", "em", "i", "ins", "kbd", "mark", "q", "s", "small", "span",
        "strong", "sub", "sup", "time", "u",
    )
    private const val MAX_ALT_CAPTION_LENGTH = 200

    /** Footnote markers link here, followed by the note's HTML, URL-encoded */
    private const val FOOTNOTE_SCHEME = "footnote:"

    /** Social posts embedded as quotes, which only look like the post once the host's script styles them */
    private val SOCIAL_EMBEDS = SocialPlatform.entries.joinToString { "blockquote.${it.className}" }


    /** Left out of a social post's quote before its script runs on it */
    private const val UNSAFE_IN_EMBED =
        "script, iframe, object, embed, style, link, meta, base, form, noscript, noembed, noframes, " +
            "animate, set, animateMotion, animateTransform"

    /** URL schemes that run code rather than load something, left out of a social post's quote */
    private val SCRIPT_SCHEMES = listOf("javascript:", "vbscript:", "data:")

    /** A width or height in pixels in an inline style, where a bare number (`width:0`) is pixels too */
    private val STYLE_SIZE =
        Regex("""(?:^|;)\s*(width|height)\s*:\s*(\d+)(?:px)?\s*(?:!important)?\s*(?=;|$)""", RegexOption.IGNORE_CASE)

    /** An inline style that hides the element, as embeds waiting on a script to show them do */
    private val HIDDEN_STYLE =
        Regex("""(?:^|;)\s*(?:display\s*:\s*none|visibility\s*:\s*(?:hidden|collapse))""", RegexOption.IGNORE_CASE)

    /** Blocks that keep only their text, so they lose any image inside them */
    private const val TEXT_ONLY_BLOCKS = "blockquote, li, td, th"

    /**
     * Images inside blocks that keep only their text. Emoji are left out, since they become text; gallery images
     * are left out by the caller, since galleries (some laid out as lists) are blocks of their own.
     */
    private const val INLINE_BLOCK_IMAGES =
        ":is($TEXT_ONLY_BLOCKS) img:not(.wp-smiley):not(.emoji)"

    /** Why [body] can't be shown as blocks yet; checked before [parse] rewrites the tree */
    private fun unsupportedContent(body: Element): Set<ReaderArticleFallback> = buildSet {
        if (body.select(MEDIA).any { media(it) is ReaderArticleBlock.Embed }) {
            add(ReaderArticleFallback.CLEARTEXT_MEDIA)
        }
        body.select(INLINE_BLOCK_IMAGES).filter { it.closest(GALLERY_SELECTOR) == null }.forEach { img ->
            // the nearest block decides, so an image in a quote inside a list item counts for the quote
            add(
                when (img.closest(TEXT_ONLY_BLOCKS)?.tagName()) {
                    "blockquote" -> ReaderArticleFallback.IMAGE_IN_QUOTE
                    "li" -> ReaderArticleFallback.IMAGE_IN_LIST
                    else -> ReaderArticleFallback.IMAGE_IN_TABLE
                }
            )
        }
        if (body.selectFirst("object, embed") != null) add(ReaderArticleFallback.PLUGIN_OBJECT)
        if (body.select("svg").any { it.closest("a, button") == null }) add(ReaderArticleFallback.SVG)
        val hasMergedCells = body.select(CELLS.joinToString()).any { cell ->
            listOf("colspan", "rowspan").any { (cell.attr(it).trim().toIntOrNull() ?: 1) > 1 }
        }
        if (hasMergedCells) add(ReaderArticleFallback.MERGED_CELLS)
    }


    /**
     * The note's HTML if [url] is a footnote marker's link, else null. A marker whose note can't be decoded (only
     * possible in unsanitized HTML) gives an empty note, so it's ignored rather than opened as a link.
     */
    fun footnote(url: String): String? = if (url.startsWith(FOOTNOTE_SCHEME)) {
        runCatching { URLDecoder.decode(url.removePrefix(FOOTNOTE_SCHEME), "UTF-8") }.getOrDefault("")
    } else {
        null
    }

    /**
     * The post's blocks, or null blocks with the reasons if it has content they can't show yet and it should use
     * the web view. Every reason is collected, not just the first, so a post that needs several gaps closed says so.
     */
    fun parseIfComplete(html: String, baseUrl: String): ReaderArticleParse {
        if (html.isBlank()) return ReaderArticleParse(emptyList())
        val body = Jsoup.parseBodyFragment(html, baseUrl).body()
        // first, since the posts replace their quotes and none of the checks below apply to what's in them
        replaceSocialQuotes(body)
        // emoji WordPress drew as images go back to the characters in their alt text, since text can't hold
        // images; done before the players are counted, so an emoji in an embed's caption isn't taken for an image
        body.select("img.wp-smiley, img.emoji").forEach { it.replaceWith(TextNode(it.attr("alt"))) }
        // checked before parsing, which rewrites the tree
        val unsupported = unsupportedContent(body)
        val players = body.select("$MEDIA, figure.wp-block-embed").filter(::isShown).count {
            if (it.tagName() == "figure") {
                // as block() does: an image it can show wins over the embed's link
                it.selectFirst("img")?.let { img -> image(img, caption = null) } == null &&
                    unrenderedEmbedUrl(it) != null
            } else {
                media(it) != null
            }
        }
        // a post that already needs the web view is only parsed to learn whether it would lose a player too
        val blocks = if (unsupported.isNotEmpty() && players == 0) null else parse(body)
        // a player somewhere its block keeps only text or one thing (a list item, a quote, a figure with an
        // image) is lost, so the post needs the web view to show it
        val isPlayerLost = blocks != null && countPlayers(blocks) < players
        val fallbacks = if (isPlayerLost) unsupported + ReaderArticleFallback.LOST_PLAYER else unsupported
        return ReaderArticleParse(blocks.takeIf { fallbacks.isEmpty() }, fallbacks)
    }

    /** Whether the blocks show [el], which they don't when it's inside something they drop (a <noscript>) */
    private fun isShown(el: Element) = el.parents().none { it.tagName() in SKIP }

    /** The URL an embed WordPress couldn't render leaves in its wrapper */
    private fun unrenderedEmbedUrl(figure: Element): String? =
        figure.takeIf { it.hasClass("wp-block-embed") && it.selectFirst(MEDIA) == null }
            ?.selectFirst(".wp-block-embed__wrapper")?.text()?.trim()?.takeIf { it.startsWith("http") }

    private fun countPlayers(blocks: List<ReaderArticleBlock>): Int = blocks.sumOf {
        when (it) {
            is ReaderArticleBlock.Details -> countPlayers(it.blocks)
            is ReaderArticleBlock.Video, is ReaderArticleBlock.Frame, is ReaderArticleBlock.Audio,
            is ReaderArticleBlock.Social, is ReaderArticleBlock.Embed -> 1
            else -> 0
        }
    }

    private fun parse(body: Element): List<ReaderArticleBlock> {
        // links stay in the text's HTML as written, so they're resolved against the post here: links into the post
        // itself become in-page links, which the footnotes below handle, and relative ones become absolute
        val postUrl = samePageKey(body.baseUri())
        body.select("a[href]:not([href^=#])").forEach { link ->
            val url = link.absUrl("href").ifEmpty { return@forEach }
            val fragment = url.substringAfter('#', "")
            link.attr("href", if (fragment.isNotEmpty() && samePageKey(url) == postUrl) "#$fragment" else url)
        }
        linkFootnotes(body)
        return mutableListOf<ReaderArticleBlock>().also { walk(body, it, depth = 0) }
    }

    /** The URL without its fragment, scheme or trailing slash, so links to the same page compare equal */
    private fun samePageKey(url: String) =
        url.substringBefore('#').substringAfter("://").trimEnd('/').lowercase(Locale.ROOT)


    /*
     * In-page links have nowhere to go in a native view. Footnote markers (links to a list item elsewhere in the
     * post) instead carry their note, so tapping one can show it in place; the notes' links back to their markers
     * are dropped, and any other in-page link becomes text.
     */
    private fun linkFootnotes(body: Element) {
        val items = body.select("li[id]").associateBy { it.id() }
        val links = body.select("a[href^=#]")
        val notes = links.mapNotNull { items[it.attr("href").drop(1)] }.toSet()
        notes.forEach { it.select("a[href^=#]").remove() }
        for (link in links) {
            if (link.parent() == null) continue // a back-link, removed above
            val note = items[link.attr("href").drop(1)]?.takeIf { it in notes }?.html()?.trim()
            if (note.isNullOrEmpty()) {
                link.unwrap()
            } else {
                link.attr("href", FOOTNOTE_SCHEME + URLEncoder.encode(note, "UTF-8"))
            }
        }
    }

    private fun walk(parent: Element, out: MutableList<ReaderArticleBlock>, depth: Int) {
        val inline = StringBuilder()
        fun flush() {
            if (inline.isBlank()) {
                inline.clear()
                return
            }
            val text = inline.toString()
            if (Jsoup.parse(text).text().isNotBlank()) out += ReaderArticleBlock.Paragraph(text.trim())
            inline.clear()
        }
        for (node in parent.childNodes()) {
            when {
                node is TextNode -> inline.append(node.outerHtml())
                node !is Element -> Unit
                node.tagName() in SKIP -> Unit
                // inline wrappers can hold a video (WordPress's <span class="embed-youtube">) or an image
                // (Blogger's <a href="full.jpg"><img></a>), which need blocks of their own
                node.tagName() in INLINE && node.selectFirst("$MEDIA, img") == null ->
                    inline.append(node.outerHtml())
                else -> {
                    flush()
                    block(node, out, depth)
                }
            }
        }
        flush()
    }

    @Suppress("CyclomaticComplexMethod", "LongMethod", "NestedBlockDepth", "ReturnCount")
    private fun block(el: Element, out: MutableList<ReaderArticleBlock>, depth: Int) {
        if (el.classNames().any { it in GALLERIES }) return gallery(el, out)
        if (el.hasClass("wp-block-buttons") || el.hasClass("wp-block-button")) return buttons(el, out)
        when (el.tagName()) {
            "details" -> {
                val summary = el.children().firstOrNull { it.tagName() == "summary" }
                // without a summary of its own, the block shows a translated title
                val title = summary?.text()?.ifEmpty { null }
                summary?.remove()
                val inner = mutableListOf<ReaderArticleBlock>().also { walk(el, it, depth) }
                if (inner.isNotEmpty()) out += ReaderArticleBlock.Details(title, inner)
            }
            "p" -> {
                val images = el.select("img").mapNotNull { image(it, caption = null) }
                // not the copies in a <noscript>, which the player count leaves out
                val media = el.select(MEDIA).filter(::isShown).mapNotNull(::media)
                el.select("img, $MEDIA").remove()
                if (el.text().isNotBlank()) out += ReaderArticleBlock.Paragraph(el.html().trim())
                out += images
                out += media
            }
            "h1", "h2", "h3", "h4", "h5", "h6" -> {
                // text can't hold images, so a heading's (a site's banner, often linked) follow it as blocks of their
                // own, as a paragraph's do
                val images = el.select("img").mapNotNull { image(it, caption = null) }
                // a button keeps its label (an accordion's question); players and the rest of what [SKIP] drops
                // elsewhere go (a script's code would show as text), and colours come from the reading theme rather
                // than inline styles picked for the site's own background
                el.select("button").unwrap()
                el.select("img, $MEDIA, ${SKIP.joinToString()}").remove()
                el.select("[style]").removeAttr("style")
                el.select("font").unwrap()
                // checked after the removals, so a heading whose only text was in a dropped player isn't left empty
                if (el.text().isNotBlank()) {
                    out += ReaderArticleBlock.Heading(el.html().trim(), el.tagName()[1].digitToInt())
                }
                out += images
            }
            "img" -> image(el, el.attr("alt").takeIf { it.isNotBlank() && it.length < MAX_ALT_CAPTION_LENGTH })
                ?.let { out += it }
            "iframe", "video", "audio", SOCIAL_TAG -> media(el)?.let { out += it }
            "table" -> table(el, caption = null)?.let { out += it }
            "figure" -> {
                val caption = el.selectFirst("figcaption")?.text()?.takeIf { it.isNotBlank() }
                el.selectFirst("table")?.let { table ->
                    table(table, caption)?.let { out += it }
                    return
                }
                val img = el.selectFirst("img")?.let { image(it, caption) }
                val embedUrl = unrenderedEmbedUrl(el)
                when {
                    img != null -> out += img
                    embedUrl != null -> out += ReaderVideoLinks.parse(embedUrl)
                        ?: ReaderArticleBlock.Embed(embedUrl, caption)
                    else -> walk(el, out, depth)
                }
            }
            "blockquote" -> {
                val cites = el.children().filter { it.tagName() == "cite" }
                val citation = cites.joinToString(" ") { it.text() }.takeIf { it.isNotBlank() }
                cites.forEach { it.remove() }
                val paragraphs = el.select("p")
                val html = if (paragraphs.isEmpty()) el.html() else paragraphs.joinToString("<br><br>") { it.html() }
                val pull = el.hasClass("wp-block-pullquote") || el.parent()?.hasClass("wp-block-pullquote") == true
                if (Jsoup.parse(html).text().isNotBlank()) out += ReaderArticleBlock.Quote(html.trim(), citation, pull)
            }
            "ul", "ol" -> el.children().filter { it.tagName() == "li" }.forEachIndexed { i, li ->
                val nested = li.children().filter { it.tagName() == "ul" || it.tagName() == "ol" }
                nested.forEach { it.remove() }
                if (li.text().isNotBlank()) {
                    val marker = if (el.tagName() == "ol") "${i + 1}." else "•"
                    out += ReaderArticleBlock.ListItem(li.html().trim(), marker, depth)
                }
                nested.forEach { block(it, out, depth + 1) }
            }
            "pre" -> out += ReaderArticleBlock.Code(el.wholeText().trimEnd())
            "hr" -> out += ReaderArticleBlock.Rule
            else -> walk(el, out, depth)
        }
    }

    private fun gallery(el: Element, out: MutableList<ReaderArticleBlock>) {
        val images = el.select("img").mapNotNull { img ->
            val item = img.parents().takeWhile { it !== el }.firstOrNull { it.`is`(GALLERY_ITEM) }
            val caption = item?.selectFirst("figcaption, .gallery-caption, .tiled-gallery-caption")?.text()
            image(img, caption?.takeIf { it.isNotBlank() })
        }.distinctBy { it.url }
        val caption = el.selectFirst(".blocks-gallery-caption")?.text()?.takeIf { it.isNotBlank() }
        if (images.size < 2) {
            images.singleOrNull()?.let { out += it.copy(caption = it.caption ?: caption) }
            return
        }
        // phones are too narrow for the wider layouts a site may ask for
        val declared = el.classNames().firstNotNullOfOrNull {
            GALLERY_COLUMNS.matchEntire(it)?.groupValues?.get(1)?.toIntOrNull()
        }
        val columns = minOf(declared ?: MAX_GALLERY_COLUMNS, MAX_GALLERY_COLUMNS, images.size).coerceAtLeast(1)
        out += ReaderArticleBlock.Gallery(images, columns, caption)
    }

    /**
     * Swaps each social post's quote for a [SOCIAL_TAG] holding what its block needs. Any [SOCIAL_TAG] the post
     * came with goes first, so only these quotes, cleaned here, reach a player.
     */
    private fun replaceSocialQuotes(body: Element) {
        body.select(SOCIAL_TAG).remove()
        for (quote in body.select(SOCIAL_EMBEDS)) {
            val platform = SocialPlatform.entries.firstOrNull { quote.hasClass(it.className) } ?: continue
            // TikTok cites the post, Instagram links it in an attribute, and the others end with a link to it
            val url = quote.absUrl("cite").ifEmpty { quote.absUrl("data-instgrm-permalink") }.ifEmpty {
                quote.select("a[href]").lastOrNull { it.absUrl("href").startsWith("http") }?.absUrl("href").orEmpty()
            }
            val text = quote.text()
            quote.select(UNSAFE_IN_EMBED).remove()
            // the browser reads a comment's end differently inside some elements than jsoup does, which could
            // turn text here into markup there
            quote.allElements.flatMap { it.childNodes() }.filterIsInstance<Comment>().forEach { it.remove() }
            for (child in quote.allElements) {
                child.attributes().asList().filter { isScript(it.key, it.value) }.forEach { child.removeAttr(it.key) }
            }
            quote.replaceWith(
                Element(SOCIAL_TAG)
                    .attr("platform", platform.name)
                    .attr("html", quote.outerHtml())
                    .attr("text", text)
                    .attr("url", url)
            )
        }
    }

    /**
     * Whether an attribute runs code: an event handler, or a URL with a scheme that does, which browsers read
     * after dropping whitespace and control characters (so `java&#9;script:` still counts) in any attribute that
     * takes a URL (`href`, `xlink:href`, an SVG animation's `to`)
     */
    private fun isScript(key: String, value: String): Boolean {
        if (key.startsWith("on", ignoreCase = true)) return true
        val url = value.filterNot { it.isWhitespace() || it.isISOControl() }
        return SCRIPT_SCHEMES.any { url.startsWith(it, ignoreCase = true) }
    }

    private fun social(el: Element) = ReaderArticleBlock.Social(
        platform = SocialPlatform.valueOf(el.attr("platform")),
        html = el.attr("html"),
        text = el.attr("text"),
        url = el.attr("url").ifEmpty { null },
    )

    private fun buttons(el: Element, out: MutableList<ReaderArticleBlock>) {
        for (link in el.select("a[href]")) {
            val url = link.absUrl("href")
            val label = link.text()
            if (url.startsWith("http") && label.isNotEmpty()) out += ReaderArticleBlock.Button(label, url)
        }
    }

    private fun table(table: Element, caption: String?): ReaderArticleBlock.Table? {
        val rows = table.select("tr").map { row ->
            row.children().filter { it.tagName() in CELLS }.map { it.html().trim() }
        }.filter { it.isNotEmpty() }
        if (rows.isEmpty()) return null
        // header rows are those in <thead>, or a first row made only of <th>
        val headerRows = (
            table.select("thead tr").count { row -> row.children().any { it.tagName() in CELLS } }
                .takeIf { it > 0 }
                ?: if (table.selectFirst("tr")?.children()?.all { it.tagName() == "th" } == true) 1 else 0
            ).coerceAtMost(rows.size)
        return ReaderArticleBlock.Table(rows, headerRows, caption)
    }

    @Suppress("ReturnCount")
    private fun media(el: Element): ReaderArticleBlock? {
        // hidden frames wait on a script to show them, as a WordPress post embed's does (its quote carries the
        // link), and media inside something hidden (a tracker's or consent frame's wrapper) isn't shown either
        if (el.hasClass("wp-embedded-content") || isHidden(el) || el.parents().any(::isHidden)) return null
        // zero- and one-pixel frames are trackers, not content: a side that size in the attributes, or both sides
        // in the style. Responsive embeds (Datawrapper's charts) set only a style width that small, with a
        // min-width, and their real width is the page's.
        val attributes = listOf("width", "height").map { el.attr(it).trim().toIntOrNull() }
        val sizes = listOf("width", "height").map { dimension(el, it) }
        if (attributes.any(::isTrackerSize) || sizes.all(::isTrackerSize)) return null
        val (width, height) = sizes.map { it?.takeIf { size -> size > 1 } }
        val src = el.absUrl("src").ifEmpty { el.selectFirst("source[src]")?.absUrl("src").orEmpty() }
        return when (el.tagName()) {
            SOCIAL_TAG -> social(el)
            "audio" -> playable(src, title = null) { ReaderArticleBlock.Audio(src) }
            "video" -> {
                val poster = el.absUrl("poster").ifEmpty { null }
                // the tag says it's a video, whatever the file's extension
                ReaderVideoLinks.parse(src, poster, width, height) ?: playable(src, title = null) {
                    ReaderArticleBlock.Video(VideoHost.FILE, src, poster, width, height)
                }
            }
            else -> {
                val frameSrc = el.absUrl("src").ifEmpty { el.absUrl("data-src") }
                if (WIDGET_HOSTS.any { it in frameSrc }) return null
                val title = el.attr("title").takeIf { it.isNotBlank() }
                ReaderVideoLinks.parse(frameSrc, width = width, height = height)
                    ?: playable(frameSrc, title) {
                        ReaderArticleBlock.Frame(frameSrc, title, width, height, origin(el.baseUri()))
                    }
            }
        }
    }

    /**
     * [player] for https media. Players load in a page of their own, which can't load cleartext, so http media is
     * a link, and anything else is dropped.
     */
    private fun playable(src: String, title: String?, player: () -> ReaderArticleBlock): ReaderArticleBlock? = when {
        src.startsWith("https://") -> player()
        src.startsWith("http") -> ReaderArticleBlock.Embed(src, title)
        else -> null
    }

    /** The scheme and host of [url], or null if it has none */
    private fun origin(url: String): String? = runCatching { URI(url) }.getOrNull()
        ?.takeIf { it.scheme != null && it.host != null }
        ?.let { "${it.scheme}://${it.host}" }

    private fun isTrackerSize(size: Int?) = size == 0 || size == 1

    private fun isHidden(el: Element) = el.hasAttr("hidden") || HIDDEN_STYLE.containsMatchIn(el.attr("style"))

    /** A size in pixels from the attribute, or else from the inline style (Bandcamp's `width: 350px`) */
    private fun dimension(el: Element, name: String): Int? =
        el.attr(name).trim().toIntOrNull()
            ?: STYLE_SIZE.findAll(el.attr("style")).firstOrNull { it.groupValues[1].equals(name, ignoreCase = true) }
                ?.groupValues?.get(2)?.toIntOrNull()

    @Suppress("ReturnCount")
    private fun image(img: Element, caption: String?): ReaderArticleBlock.Image? {
        val (attr, src) = listOf("data-orig-file", "data-src", "data-lazy-src", "src")
            .map { it to img.absUrl(it) }
            .firstOrNull { (_, url) -> url.isNotEmpty() && !url.startsWith("data:") }
            ?: return null
        if (img.attr("width") == "1" || img.attr("height") == "1" || TRACKERS.any { it in src }) return null
        // width/height describe the displayed (possibly cropped) size; when loading the original, WordPress's
        // data-orig-size ("w,h") gives that image's real shape
        val size = img.attr("data-orig-size").split(',').mapNotNull { it.trim().toIntOrNull() }
            .takeIf { attr == "data-orig-file" && it.size == 2 }
            ?: listOf(img.attr("width"), img.attr("height")).map { it.trim().toIntOrNull() }
        val (width, height) = size.map { it?.takeIf { d -> d > 0 } }
        return ReaderArticleBlock.Image(src, caption, width, height)
    }
}
