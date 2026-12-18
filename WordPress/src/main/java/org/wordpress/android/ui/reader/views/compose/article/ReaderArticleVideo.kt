package org.wordpress.android.ui.reader.views.compose.article

import android.annotation.SuppressLint
import android.app.Dialog
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.LruCache
import android.view.View
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import androidx.core.text.htmlEncode
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.android.volley.Request
import com.android.volley.toolbox.JsonObjectRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import org.wordpress.android.BuildConfig
import org.wordpress.android.R
import org.wordpress.android.WordPress
import org.wordpress.android.ui.reader.repository.awaitRestRequest
import org.wordpress.android.util.AppLog
import org.wordpress.android.util.AppLog.T
import java.util.concurrent.ConcurrentHashMap

/**
 * Sent as the referrer for embedded players. YouTube refuses to play in an app's WebView unless the request
 * identifies the app this way.
 */
internal val PLAYER_ORIGIN = "https://${BuildConfig.APPLICATION_ID}"

private const val POSTER_SCRIM_ALPHA = 0.55f
private const val PLAY_BUTTON_ALPHA = 0.6f
private const val HOST_LABEL_ALPHA = 0.9f

/** Posters looked up for embeds and files are fetched at most this wide */
private const val POSTER_WIDTH = 1280
private const val FIRST_FRAME_CACHE_BYTES = 16 * 1024 * 1024

/** Tall enough for the browser's audio controls */
private val AUDIO_HEIGHT = 56.dp

/**
 * A video shown as its poster with a play button. Tapping swaps in the player, so nothing heavy loads until the
 * reader asks for it. Scrolling it away, or the post stopping being [isActive] (the pager keeps neighbouring posts
 * alive), releases the player and stops playback. Ported from WPFolio.
 */
@Composable
internal fun ReaderArticleVideo(video: ReaderArticleBlock.Video, accent: Color, isActive: Boolean) {
    var isPlaying by remember(video) { mutableStateOf(false) }
    LaunchedEffect(isActive) { if (!isActive) isPlaying = false }
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .aspectRatio(video.aspectRatio)
            .clip(RoundedCornerShape(16.dp))
            .background(Color.Black),
    ) {
        if (isPlaying) {
            // if the WebView's renderer dies, fall back to the poster rather than crash
            PlayerWebView(
                html = playerHtml(video),
                baseUrl = PLAYER_ORIGIN,
                background = android.graphics.Color.BLACK,
                autoplay = true,
                modifier = Modifier.fillMaxSize(),
                onRendererGone = { isPlaying = false },
            )
        } else {
            VideoPoster(video, accent) { isPlaying = true }
        }
    }
}

@Composable
private fun VideoPoster(video: ReaderArticleBlock.Video, accent: Color, onPlay: () -> Unit) {
    // Vimeo and VideoPress embeds don't include a poster, and video files often don't, so look one up
    val poster by produceState<Any?>(video.poster, video) {
        if (value == null) {
            value = when (video.host) {
                VideoHost.VIDEOPRESS -> fetchVideoPressPoster(video.id)
                VideoHost.VIMEO -> fetchVimeoPoster(video.id)
                VideoHost.FILE -> fetchFirstFrame(video.id)
                VideoHost.YOUTUBE -> null
            }
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(accent)
            .clickable(onClick = onPlay)
    ) {
        AsyncImage(
            model = poster,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.6f to Color.Transparent,
                        1f to Color.Black.copy(alpha = POSTER_SCRIM_ALPHA)
                    )
                )
        )
        Box(
            Modifier
                .align(Alignment.Center)
                .size(64.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = PLAY_BUTTON_ALPHA)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.PlayArrow,
                stringResource(R.string.reader_article_play_video),
                tint = Color.White,
                modifier = Modifier.size(40.dp)
            )
        }
        Text(
            video.host.label ?: stringResource(R.string.reader_article_video),
            style = ui(12f, 600),
            color = Color.White.copy(alpha = HOST_LABEL_ALPHA),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(12.dp),
        )
    }
}

// posters already looked up, so a video scrolling back into view doesn't ask again
private val videoPressPosters = ConcurrentHashMap<String, String>()

private suspend fun fetchVideoPressPoster(guid: String): String? = videoPressPosters[guid]
    ?: awaitRestRequest(cancelWithCaller = true) { listener, errorListener ->
        WordPress.getRestClientUtilsV1_1().getWithLocale("videos/$guid", listener, errorListener)
    }.response?.optString("poster")?.takeIf { it.startsWith("http") }?.also { videoPressPosters[guid] = it }

private val vimeoPosters = ConcurrentHashMap<String, String>()

/** Vimeo's oEmbed endpoint is public and sizes the thumbnail to the requested width */
private suspend fun fetchVimeoPoster(id: String): String? = vimeoPosters[id] ?: awaitRestRequest(
    cancelWithCaller = true
) { listener, errorListener ->
    val url = "https://vimeo.com/api/oembed.json?url=https://vimeo.com/$id&width=$POSTER_WIDTH"
    JsonObjectRequest(Request.Method.GET, url, null, listener, errorListener).also { WordPress.requestQueue?.add(it) }
}.response?.optString("thumbnail_url")?.takeIf { it.startsWith("http") }?.also { vimeoPosters[id] = it }

// a few frames, which at up to POSTER_WIDTH wide are several MB each
private val firstFrames = object : LruCache<String, Bitmap>(FIRST_FRAME_CACHE_BYTES) {
    override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
}

/**
 * Frame reads in progress, and ones that failed so they aren't downloaded again. A read can't be interrupted, so
 * it runs on to fill the cache even if the poster that asked for it has gone, and a later ask waits on it.
 */
private val firstFrameReads = ConcurrentHashMap<String, Deferred<Bitmap?>>()
private val firstFrameScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/**
 * A video file's first frame. The retriever reads only as much of the file as it needs, where handing the URL to
 * Coil would download the whole video first. Android 8.0 can only read a frame at full size (tens of MB for 4K),
 * so it shows no poster.
 */
private suspend fun fetchFirstFrame(url: String): Bitmap? = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1) {
    null
} else {
    firstFrames[url] ?: firstFrameReads.computeIfAbsent(url) {
        firstFrameScope.async {
            readFirstFrame(url)?.also {
                firstFrames.put(url, it)
                firstFrameReads.remove(url)
            }
        }
    }.await()
}

@RequiresApi(Build.VERSION_CODES.O_MR1)
@Suppress("TooGenericExceptionCaught") // the retriever throws several RuntimeException types for unreadable files
private fun readFirstFrame(url: String): Bitmap? {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(url, emptyMap())
        retriever.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, POSTER_WIDTH, POSTER_WIDTH)
    } catch (e: RuntimeException) {
        AppLog.w(T.READER, "Video first frame failed: ${e.message}")
        null
    } finally {
        retriever.release()
    }
}

/**
 * An embed's player, loaded live while [isActive] and shown at the iframe's declared size. Scrolling it away or the
 * post stopping being [isActive] releases it, as with videos.
 */
@Composable
internal fun ReaderArticleFrame(frame: ReaderArticleBlock.Frame, isActive: Boolean) {
    val size = frame.fixedHeight?.let { Modifier.height(it.dp) } ?: Modifier.aspectRatio(frame.aspectRatio)
    InlinePlayer(
        fallback = ReaderArticleBlock.Embed(frame.url, frame.title),
        html = frameHtml(frame),
        baseUrl = frame.baseUrl ?: PLAYER_ORIGIN,
        isActive = isActive,
        // matches the rounding most players (Spotify's, for one) draw themselves
        modifier = size
            .clip(RoundedCornerShape(12.dp))
            .background(articleColors.divider),
    )
}

/** An audio file, with the browser's controls, loaded while [isActive] */
@Composable
internal fun ReaderArticleAudio(audio: ReaderArticleBlock.Audio, isActive: Boolean) = InlinePlayer(
    fallback = ReaderArticleBlock.Embed(audio.url, null),
    html = audioHtml(audio),
    baseUrl = PLAYER_ORIGIN,
    isActive = isActive,
    modifier = Modifier.height(AUDIO_HEIGHT),
)

/**
 * A player page that waits for a tap inside it, shown while [isActive] and on screen, or [fallback] as a link if
 * its renderer dies. Each block has a composition of its own, keyed by [ReaderArticleBlockView], so its state is its
 * own.
 */
@Composable
private fun InlinePlayer(
    fallback: ReaderArticleBlock.Embed,
    html: String,
    baseUrl: String,
    isActive: Boolean,
    modifier: Modifier = Modifier,
) {
    var isRendererGone by remember { mutableStateOf(false) }
    var isOnScreen by remember { mutableStateOf(false) }
    if (isRendererGone) {
        ReaderArticleEmbedCard(fallback)
        return
    }
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .then(modifier)
            .onScreenChanged { isOnScreen = it }
    ) {
        if (isActive && isOnScreen) {
            PlayerWebView(
                html = html,
                baseUrl = baseUrl,
                modifier = Modifier.fillMaxSize(),
                onRendererGone = { isRendererGone = true },
            )
        }
    }
}

/**
 * Tells [onChange] whether any of the element is on screen, within the bounds of every parent that scrolls it. Lazy
 * lists only compose what's near the screen, but a block's own children (a `<details>` section's) all compose.
 */
internal fun Modifier.onScreenChanged(onChange: (Boolean) -> Unit) =
    onGloballyPositioned { onChange(!it.boundsInWindow().isEmpty) }

/**
 * A WebView holding a single player page. [autoplay] lets the page start playing without a tap of its own, for
 * a video whose poster was tapped; embeds wait for a tap inside them. [configure] runs before the page loads.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
@Suppress("LongParameterList")
internal fun PlayerWebView(
    html: String,
    baseUrl: String,
    modifier: Modifier,
    background: Int = android.graphics.Color.TRANSPARENT,
    autoplay: Boolean = false,
    onRendererGone: () -> Unit,
    configure: (WebView) -> Unit = {},
) {
    val uriHandler = LocalUriHandler.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var webView by remember { mutableStateOf<WebView?>(null) }
    val chrome = remember { FullscreenChromeClient() }

    // pause with the app, so audio doesn't carry on in the background. Not keyed on the WebView: it's set while
    // the effect is first applied, so a key on it would dispose the effect, blanking the page, as soon as it loads.
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> webView?.onPause()
                Lifecycle.Event.ON_RESUME -> webView?.onResume()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            // a list keeps a scrolled-away item's view to reuse it, only detaching the WebView, which would play
            // on unseen. Its page is never shown again, since a new one is made if the item comes back.
            webView?.loadUrl("about:blank")
        }
    }

    AndroidView(
        factory = { context ->
            WebView(context).apply {
                // fill the box; a wrap-content WebView gives the page zero height, hiding the player
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                setBackgroundColor(background)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mediaPlaybackRequiresUserGesture = !autoplay
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                webChromeClient = chrome
                webViewClient = PlayerClient(uriHandler, onRendererGone)
                configure(this)
                loadDataWithBaseURL(baseUrl, html, "text/html", "utf-8", null)
                webView = this
            }
        },
        // runs when the block scrolls away or the post is swiped past, which stops playback
        onRelease = {
            chrome.exitFullscreen()
            it.destroy()
        },
        modifier = modifier,
    )
}

/** A page holding just the player, filling the WebView */
private fun playerHtml(video: ReaderArticleBlock.Video): String {
    val player = when (video.host) {
        // IDs are restricted to URL-safe characters by ReaderVideoLinks, so they can go straight in
        VideoHost.YOUTUBE -> iframe(
            "https://www.youtube.com/embed/${video.id}?autoplay=1&playsinline=1&rel=0&origin=$PLAYER_ORIGIN"
        )
        VideoHost.VIMEO -> iframe("https://player.vimeo.com/video/${video.id}?autoplay=1")
        VideoHost.VIDEOPRESS -> iframe(
            "https://videopress.com/embed/${video.id}?autoPlay=1&controls=1&playsinline=1"
        )
        VideoHost.FILE -> {
            val poster = video.poster?.let { " poster=\"${it.htmlEncode()}\"" }.orEmpty()
            "<video src=\"${video.id.htmlEncode()}\"$poster controls autoplay playsinline></video>"
        }
    }
    return playerPage(player)
}

/** A page holding just the embed's iframe; only its address and title are taken from the post */
private fun frameHtml(frame: ReaderArticleBlock.Frame): String {
    return playerPage(iframe(frame.url.htmlEncode(), frame.title?.htmlEncode()))
}

private fun audioHtml(audio: ReaderArticleBlock.Audio): String {
    val player = "<audio src=\"${audio.url.htmlEncode()}\" controls preload=\"metadata\"></audio>"
    return playerPage(player, colorScheme = true)
}

/** [colorScheme] has the browser's own controls follow the app's light or dark theme */
private fun playerPage(player: String, colorScheme: Boolean = false): String {
    val scheme = if (colorScheme) "<meta name=\"color-scheme\" content=\"light dark\">" else ""
    return """
        <!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">$scheme
        <style>html,body{margin:0;height:100%;background:transparent;overflow:hidden}
        iframe,video,audio{position:fixed;inset:0;border:0;width:100%;height:100%}</style></head>
        <body>$player</body></html>
    """.trimIndent()
}

/** [src] and [title] must already be safe in an attribute */
private fun iframe(src: String, title: String? = null): String {
    val titleAttribute = title?.let { " title=\"$it\"" }.orEmpty()
    return "<iframe src=\"$src\"$titleAttribute " +
        "allow=\"autoplay; clipboard-write; encrypted-media; fullscreen; picture-in-picture\" allowfullscreen></iframe>"
}

/** Keeps the player in place; links out of it (such as "Watch on YouTube") open as the post's links do */
private class PlayerClient(
    private val uriHandler: UriHandler,
    private val onRendererGone: () -> Unit,
) : WebViewClient() {
    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        onRendererGone()
        return true
    }

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        if (!request.isForMainFrame) return false
        uriHandler.openUri(request.url.toString())
        return true
    }
}

/** Shows the player's fullscreen view in a fullscreen dialog with the system bars hidden */
private class FullscreenChromeClient : WebChromeClient() {
    private var dialog: Dialog? = null

    override fun onShowCustomView(view: View, callback: CustomViewCallback) {
        exitFullscreen()
        dialog = Dialog(view.context, android.R.style.Theme_Black_NoTitleBar_Fullscreen).apply {
            setContentView(view)
            setOnDismissListener {
                dialog = null
                callback.onCustomViewHidden()
            }
            show()
            window?.let { window ->
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    hide(WindowInsetsCompat.Type.systemBars())
                    systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            }
        }
    }

    override fun onHideCustomView() = exitFullscreen()

    fun exitFullscreen() {
        dialog?.let {
            it.setOnDismissListener(null)
            dialog = null
            it.dismiss()
        }
    }
}

/** Embedded content that can't play in place (cleartext media, a player that crashed), as a card that opens it */
@Composable
internal fun ReaderArticleEmbedCard(embed: ReaderArticleBlock.Embed) {
    val colors = articleColors
    val uriHandler = LocalUriHandler.current
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .clip(shape)
            .border(1.dp, colors.outline, shape)
            .clickable { uriHandler.openUri(embed.url) }
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                embed.title ?: stringResource(R.string.reader_article_embedded_content),
                style = ui(15f, 600),
                color = colors.text,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                embed.url.toUri().host.orEmpty().removePrefix("www."),
                style = ui(12.5f, 500),
                color = colors.textSecondary,
                maxLines = 1,
            )
        }
        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, tint = colors.textSecondary)
    }
}
