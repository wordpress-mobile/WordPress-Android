package org.wordpress.android.ui.reader.views.compose.article

import android.util.LruCache
import android.webkit.WebView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/** The object the page reports its height to */
private const val HEIGHT_BRIDGE = "ReaderEmbedHeight"

/** A frame shorter than this is still loading, so the post hasn't rendered yet */
private const val MIN_RENDERED_HEIGHT = 80
private const val MAX_CARD_LINES = 8
private const val MAX_REMEMBERED_HEIGHTS = 64

/**
 * Taller than any real post, but within what a layout can measure: the quote can carry its own styles, so a page
 * could otherwise report a height that crashes the measure
 */
private const val MAX_RENDERED_HEIGHT = 3000

/**
 * The heights social posts rendered at, keyed by [heightKey], so one that scrolls back into view (which reloads it)
 * takes its space straight away rather than pushing the text around again
 */
private val renderedHeights = LruCache<String, Int>(MAX_REMEMBERED_HEIGHTS)

/** The post's address, or for a quote without one, a hash of the quote rather than the whole of it */
private val ReaderArticleBlock.Social.heightKey get() = url ?: html.hashCode().toString()

private val canReportHeight by lazy { WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) }

/**
 * A social post, rendered by its platform's own script while [isActive] and on screen, and sized to whatever that
 * draws. Until it has rendered, or if it can't, the post shows as a card of its text that opens it.
 */
@Composable
internal fun ReaderArticleSocial(social: ReaderArticleBlock.Social, isActive: Boolean) {
    val isDark = articleColors.isDark
    // state is the block's own, since ReaderArticleBlockView keys each block's composition
    var height by remember { mutableStateOf<Int?>(renderedHeights[social.heightKey]) }
    var isRendererGone by remember { mutableStateOf(false) }
    var isOnScreen by remember { mutableStateOf(false) }
    val canRender = isActive && isOnScreen && !isRendererGone && canReportHeight
    // the page starts over each time it's shown, as does a page for the other theme
    var isRendered by remember(canRender, isDark) { mutableStateOf(false) }
    val knownHeight = height
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .then(if (knownHeight != null) Modifier.height(knownHeight.dp) else Modifier)
            .onScreenChanged { isOnScreen = it }
    ) {
        // the page loads behind the card, which sizes the box until the page knows its height
        if (canRender) {
            key(isDark) {
                PlayerWebView(
                    html = socialHtml(social, isDark),
                    baseUrl = PLAYER_ORIGIN,
                    modifier = Modifier.matchParentSize(),
                    onRendererGone = { isRendererGone = true },
                    configure = { webView ->
                        listenForHeight(webView) {
                            renderedHeights.put(social.heightKey, it)
                            height = it
                            isRendered = true
                        }
                    },
                )
            }
        }
        if (!isRendered) {
            SocialCard(
                social,
                Modifier
                    .fillMaxWidth()
                    .then(if (knownHeight != null) Modifier.fillMaxHeight() else Modifier)
            )
        }
    }
}

private fun listenForHeight(webView: WebView, onHeight: (Int) -> Unit) {
    if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return
    // only the page itself gets the object, not the platform's frames inside it
    WebViewCompat.addWebMessageListener(webView, HEIGHT_BRIDGE, setOf(PLAYER_ORIGIN)) { _, message, _, isMain, _ ->
        if (isMain) message.data?.toIntOrNull()?.takeIf { it > 0 }?.coerceAtMost(MAX_RENDERED_HEIGHT)?.let(onHeight)
    }
}

/**
 * A page holding the post's quote and its platform's script, which reports the page's height once the post has
 * rendered: when the script has put in a frame of some height. The script is the platform's, not the one the post
 * came with.
 */
private fun socialHtml(social: ReaderArticleBlock.Social, isDark: Boolean): String {
    val theme = if (isDark) "dark" else "light"
    // X and Bluesky read these; Instagram and TikTok only have a light theme
    val quote = social.html.replaceFirst(
        "<blockquote",
        "<blockquote data-theme=\"$theme\" data-bluesky-embed-color-mode=\"$theme\""
    )
    return """
        <!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
        <style>html,body{margin:0;background:transparent;overflow:hidden}body{display:flow-root}</style></head>
        <body>$quote
        <script async src="${social.platform.script}"></script>
        <script>
        var rendered = false, last = 0;
        new ResizeObserver(function () {
          rendered = rendered || Array.prototype.some.call(document.querySelectorAll('iframe'), function (f) {
            return f.getBoundingClientRect().height >= $MIN_RENDERED_HEIGHT;
          });
          var height = Math.ceil(document.body.getBoundingClientRect().height);
          if (!rendered || height === last) return;
          last = height;
          $HEIGHT_BRIDGE.postMessage(String(height));
        }).observe(document.body);
        </script></body></html>
    """.trimIndent()
}

/** The post's text, as the quote carries it, with the platform's name */
@Composable
private fun SocialCard(social: ReaderArticleBlock.Social, modifier: Modifier) {
    val colors = articleColors
    val uriHandler = LocalUriHandler.current
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier
            .clip(shape)
            .background(colors.background)
            .border(1.dp, colors.outline, shape)
            .then(social.url?.let { url -> Modifier.clickable { uriHandler.openUri(url) } } ?: Modifier)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(social.platform.label, style = ui(12.5f, 600), color = colors.textSecondary)
        if (social.text.isNotBlank()) {
            Text(
                social.text,
                style = ui(15f),
                color = colors.text,
                maxLines = MAX_CARD_LINES,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
