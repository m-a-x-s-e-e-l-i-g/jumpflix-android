// SPDX-License-Identifier: GPL-3.0-only
package tv.jumpflix.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import ca.weblite.webview.WebViewDownloadEvent
import ca.weblite.webview.WebViewDownloadHandler
import ca.weblite.webview.swing.WebViewComponent
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URI
import java.util.UUID
import javax.swing.JPanel
import javax.swing.SwingUtilities
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import tv.jumpflix.data.PlaybackSource
import tv.jumpflix.data.CreditReference
import tv.jumpflix.data.resumeKey
import tv.jumpflix.data.CatalogItem
import tv.jumpflix.data.Season
import tv.jumpflix.data.Episode
import tv.jumpflix.xpop.watchKey

internal data class DesktopPlayback(val title: String, val source: PlaybackSource, val fallbackUrl: String, val websiteUrl: URI,
    val mediaId: String, val startSeconds: Long = 0) {
    val credits: CreditReference? get() {
        val key = resumeKey(mediaId)
        return CreditReference.from(key.substringBefore(":ep:"), key.substringAfter(":ep:", "").ifEmpty { null })
    }
}

internal fun CatalogItem.desktopEpisode(season: Season, episode: Episode, start: Long): DesktopPlayback? {
    val source = episode.playback?.takeIf { it.embeddedOnDesktop } ?: return null
    if (paid || !available) return null
    return DesktopPlayback(episode.title, source, if (source.native) url else source.url,
        websitePlayerUrl(slug, season.number, episode.position, start), watchKey(id, null, episode.id), start)
}

internal class PlaybackTimeline {
    var playing by mutableStateOf(false)
        private set
    var ended by mutableStateOf(false)
        private set
    var interaction by mutableIntStateOf(0)
        private set
    fun status(event: String) {
        when (event) {
            "playing" -> { playing = true; ended = false }
            "pause" -> playing = false
            "ended" -> { playing = false; ended = true }
            "error", "seeking" -> { playing = false; ended = false }
            "interaction" -> interaction++
        }
    }

    var seconds by mutableLongStateOf(-1L)
        private set
    private var durationMs by mutableLongStateOf(0L)
    var seekTo: ((Long) -> Unit)? by mutableStateOf(null)

    fun update(position: Long, duration: Long) {
        seconds = position / 1000
        durationMs = duration
    }

    fun canSeek(time: Long) = seekTo != null && time in 0..86400 && time * 1000 < durationMs
    fun seek(time: Long) {
        if (canSeek(time)) {
            ended = false
            seekTo?.invoke(time)
        }
    }
}

internal fun URI.withStart(seconds: Long): URI {
    require(seconds in 0..86400)
    val params = query.orEmpty().split('&').filter { it.isNotBlank() && !it.startsWith("start=") }
    return URI(scheme, authority, path, (params + "start=$seconds").joinToString("&"), null)
}

internal fun websitePlayerUrl(slug: String, season: Int? = null, episode: Int? = null, start: Long = 0): URI {
    val kind = if (season == null) "movie" else "series"
    val query = listOfNotNull(season?.let { "season=$it&episode=$episode" },
        start.takeIf { it > 0 }?.let { "start=$it" }).joinToString("&").ifEmpty { null }
    return URI("https", "www.jumpflix.tv", "/player/$kind/$slug", query, null)
}

internal val PlaybackSource.embeddedOnDesktop: Boolean
    get() = native || kind in setOf("youtube", "vimeo") && providerId != null

internal fun providerEmbed(source: PlaybackSource): String? {
    val id = source.providerId ?: return null
    return when (source.kind) {
        "youtube" -> "https://www.youtube.com/embed/$id?autoplay=1&playsinline=1&fs=0&widget_referrer=https%3A%2F%2Ftv.jumpflix.desktop"
        "vimeo" -> "https://player.vimeo.com/video/$id?autoplay=1" +
            source.vimeoPrivacyHash?.let { "&h=$it" }.orEmpty()
        else -> null
    }
}

private val playerProbe = OkHttpClient.Builder().callTimeout(3, TimeUnit.SECONDS).followRedirects(false).build()

// Do not display a website error page while the player route is unavailable.
internal suspend fun websitePlayerAvailable(url: URI) = withContext(Dispatchers.IO) {
    try {
        playerProbe.newCall(Request.Builder().url(url.toASCIIString()).head().build()).execute().use { it.isSuccessful }
    } catch (_: java.io.IOException) { false }
}

@Composable
internal fun EmbeddedVideo(playback: DesktopPlayback, timeline: PlaybackTimeline, onPosition: (Long, Long) -> Unit) {
    val report by rememberUpdatedState(onPosition)
    var ready by remember(playback) { mutableStateOf(false) }
    var error by remember(playback) { mutableStateOf<String?>(null) }
    var page by remember(playback) { mutableStateOf<PlayerPage?>(null) }
    var view by remember(playback) { mutableStateOf<WebViewComponent?>(null) }
    var hosted by remember(playback) { mutableStateOf(false) }
    var hostedUrl by remember(playback) { mutableStateOf(playback.websiteUrl) }
    DisposableEffect(view, ready, error, hosted) {
        val engine = view
        if (engine != null && ready && error == null) {
            timeline.seekTo = { seconds ->
                if (hosted) {
                    // The website accepts a start position on the same player route.
                    hostedUrl = playback.websiteUrl.withStart(seconds)
                    engine.setUrl(hostedUrl.toASCIIString())
                } else engine.eval("window.jumpflixSeek?.($seconds)")
            }
        }
        onDispose { timeline.seekTo = null }
    }
    DisposableEffect(playback) {
        val session = runCatching { PlayerPage(playback.source, playback.startSeconds) }.getOrNull()
        page = session
        if (session == null) error = "Could not open this video."
        onDispose {
            val engine = view
            view = null
            try { engine?.dispose() }
            finally { session?.close() }
        }
    }
    LaunchedEffect(view) {
        val engine = view ?: return@LaunchedEffect
        if (websitePlayerAvailable(playback.websiteUrl)) {
            engine.setUrl(playback.websiteUrl.toASCIIString())
            delay(5_000)
        }
        if (!ready && error == null) page?.let { engine.setUrl(it.url) }
        delay(15_000)
        if (!ready && error == null) error = "The video player could not start. Try opening the video in your browser."
    }
    val session = page
    val message = error
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        if (session != null && message == null) {
            SwingPanel(background = Color.Black, modifier = Modifier.fillMaxSize(), factory = {
                try {
                    WebViewComponent.create().apply {
                        setPopupHandler(null)
                        setDownloadHandler(object : WebViewDownloadHandler {
                            override fun downloadRequested(event: WebViewDownloadEvent) = null
                        })
                        setPermissionHandler { it.deny() }
                        setPasswordManagerEnabled(false)
                        setDefaultContextMenuEnabled(false)
                        setNavigationHandler { event ->
                            session.allowsNavigation(event.url()) || allowsWebsitePlayerNavigation(event.url(), hostedUrl)
                        }
                        addJavascriptCallback("jumpflixPosition") { payload ->
                            val point = parsePlayerPosition(payload) ?: return@addJavascriptCallback
                            SwingUtilities.invokeLater {
                                if (view === this) {
                                    timeline.update(point.first, point.second)
                                    report(point.first, point.second)
                                }
                            }
                        }
                        addJavascriptCallback("jumpflixPlayerStatus") { payload ->
                            val status = runCatching { JSONObject(payload).getJSONArray("args").getString(0) }.getOrNull()
                            SwingUtilities.invokeLater {
                                if (view !== this) return@invokeLater
                                if (status != null) timeline.status(status)
                                when (status) {
                                    "ready", "hosted-ready" -> {
                                        hosted = status == "hosted-ready"
                                        if (hosted) eval(hostedPlayerEvents)
                                        ready = true
                                    }
                                    "error" -> error = "This stream could not be played here. Try opening it in your browser."
                                }
                            }
                        }
                    }.also { view = it }
                } catch (_: Exception) {
                    error = "Could not start the system video player."
                    JPanel()
                } catch (_: LinkageError) {
                    error = "The system web engine is unavailable. Try opening the video in your browser."
                    JPanel()
                }
            })
        } else {
            Text(message.orEmpty(), color = Color.White, modifier = Modifier.padding(24.dp))
        }
    }
}

internal fun allowsWebsitePlayerNavigation(location: String, player: URI): Boolean {
    val target = runCatching { browserUri(location) }.getOrNull() ?: return false
    if (target == player) return true
    if (target.port != -1 && target.port != 443) return false
    return when (target.host) {
        "www.youtube.com", "www.youtube-nocookie.com" -> target.path.matches(Regex("/embed/[A-Za-z0-9_-]{11}"))
        "player.vimeo.com" -> target.path.matches(Regex("/video/[0-9]+"))
        else -> false
    }
}

// An HTTP page gives the provider iframe a referrer and serves the bundled HLS script.
// Each session binds only to loopback and accepts requests for its own unguessable path.
internal class PlayerPage(source: PlaybackSource, start: Long = 0) : AutoCloseable {
    private val embed = providerEmbed(source)
    private val path = "/${UUID.randomUUID()}/"
    private val html = playerHtml(source, embed, start.coerceAtLeast(0)).toByteArray(Charsets.UTF_8)
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val authority = "127.0.0.1:${server.address.port}"
    val url = "http://$authority$path"

    init {
        server.createContext(path) { exchange ->
            exchange.use {
                val valid = it.requestMethod == "GET" && it.requestHeaders.getFirst("Host") == authority
                val script = valid && source.kind == "hls" && it.requestURI.rawPath == "${path}hls.js"
                if (valid && it.requestURI.rawPath == path) {
                    it.responseHeaders.set("Content-Type", "text/html; charset=utf-8")
                    it.responseHeaders.set("Referrer-Policy", "strict-origin-when-cross-origin")
                    it.responseHeaders.set("Cache-Control", "no-store")
                    it.sendResponseHeaders(200, html.size.toLong())
                    it.responseBody.write(html)
                } else if (script) {
                    javaClass.getResourceAsStream("/META-INF/resources/_static/hls.js/1.7.4/dist/hls.min.js")?.use { body ->
                        it.responseHeaders.set("Content-Type", "text/javascript; charset=utf-8")
                        it.sendResponseHeaders(200, 0)
                        body.copyTo(it.responseBody)
                    } ?: it.sendResponseHeaders(404, -1)
                } else {
                    it.sendResponseHeaders(404, -1)
                }
            }
        }
        server.start()
    }

    fun allowsNavigation(location: String): Boolean {
        if (location == url || location == "about:blank") return true
        val provider = embed?.let(::URI) ?: return false
        val target = runCatching { browserUri(location) }.getOrNull() ?: return false
        return target.host == provider.host && target.path == provider.path && target.port in setOf(-1, 443)
    }

    override fun close() = server.stop(0)
}

// The embedded page supplies two numbers only. The native selection owns the media ID.
internal fun parsePlayerPosition(payload: String): Pair<Long, Long>? = runCatching {
    val args = JSONObject(payload).getJSONArray("args")
    val time = args.getDouble(0)
    val duration = args.getDouble(1)
    if (!duration.isFinite() || duration !in 1.0..86400.0 || time !in 0.0..duration) return null
    (time * 1000).toLong() to (duration * 1000).toLong()
}.getOrNull()

// The site emits hosted-ready on mount. Capture the media-player's events even if
// the custom element is rendered later. Never infer an ending from a time update.
private const val hostedPlayerEvents = """
    (() => {
        if (window.jumpflixEventsInstalled) return;
        window.jumpflixEventsInstalled = true;
        for (const name of ['playing', 'pause', 'ended', 'seeking', 'seeked']) {
            document.addEventListener(name, event => {
                const player = event.target;
                if (player.localName !== 'media-player') return;
                if (name === 'ended' && (player.seeking || !(player.duration > 0) ||
                    player.currentTime < player.duration - 1)) return;
                window.jumpflixPlayerStatus?.(name === 'seeked' ? (player.paused ? 'pause' : 'playing') : name);
            }, true);
        }
    })()
"""

private fun playerHtml(source: PlaybackSource, embed: String?, start: Long): String {
    require(source.embeddedOnDesktop)
    val content = if (embed != null) {
        val youtube = source.kind == "youtube"
        val url = embed + if (youtube) "&enablejsapi=1&start=$start" else "#t=${start}s"
        val frame = """<iframe id="video" title="Video player" src="$url" allow="autoplay; encrypted-media" referrerpolicy="strict-origin-when-cross-origin"></iframe>"""
        frame + if (youtube) """
            <script>
            function onYouTubeIframeAPIReady() {
                new YT.Player('video', {events: {onReady: ({target}) => {
                    window.jumpflixSeek = seconds => target.seekTo(seconds, true);
                    setInterval(() => report(target.getCurrentTime(), target.getDuration()), 1000);
                }, onStateChange: ({data}) => {
                    if (data === 0) window.jumpflixPlayerStatus?.('ended');
                    if (data === 1) window.jumpflixPlayerStatus?.('playing');
                    if (data === 2) window.jumpflixPlayerStatus?.('pause');
                }}});
            }
            </script><script src="https://www.youtube.com/iframe_api"></script>
        """ else """
            <script src="https://player.vimeo.com/api/player.js"></script>
            <script>
            const vimeo = new Vimeo.Player(document.getElementById('video'));
            window.jumpflixSeek = seconds => vimeo.setCurrentTime(seconds);
            vimeo.on('timeupdate', e => report(e.seconds, e.duration));
            vimeo.on('play', () => window.jumpflixPlayerStatus?.('playing'));
            vimeo.on('pause', () => window.jumpflixPlayerStatus?.('pause'));
            vimeo.on('ended', () => window.jumpflixPlayerStatus?.('ended'));
            </script>
        """
    } else {
        val url = JSONObject.quote(browserUri(source.url).toASCIIString()).replace("<", "\\u003c")
        val hls = if (source.kind == "hls") """<script src="hls.js"></script>""" else ""
        """
        <video id="video" controls autoplay playsinline></video>
        $hls
        <script>
        const video = document.getElementById('video');
        window.jumpflixSeek = seconds => { video.currentTime = seconds; };
        video.addEventListener('loadedmetadata', () => {
            if ($start > 0 && $start < video.duration) video.currentTime = $start;
        }, {once:true});
        video.addEventListener('timeupdate', () => report(video.currentTime, video.duration));
        video.addEventListener('playing', () => window.jumpflixPlayerStatus?.('playing'));
        video.addEventListener('pause', () => window.jumpflixPlayerStatus?.('pause'));
        video.addEventListener('ended', () => {
            if (video.ended && !video.seeking && video.duration > 0 && video.currentTime >= video.duration - 1)
                window.jumpflixPlayerStatus?.('ended');
        });
        video.addEventListener('error', () => window.jumpflixPlayerStatus?.('error'));
        if (${source.kind == "hls"} && !video.canPlayType('application/vnd.apple.mpegurl')) {
          if (window.Hls && Hls.isSupported()) {
            const player = new Hls();
            player.on(Hls.Events.ERROR, (_, info) => { if (info.fatal) window.jumpflixPlayerStatus?.('error'); });
            player.loadSource($url);
            player.attachMedia(video);
          } else {
            window.jumpflixPlayerStatus?.('error');
          }
        } else {
          video.src = $url;
        }
        </script>
        """.trimIndent()
    }
    val frames = embed?.let { "https://${URI(it).host}" } ?: "'none'"
    val sdk = if (embed == null) "" else frames
    return """
        <!doctype html><html lang="en"><head><meta charset="utf-8">
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <meta http-equiv="Content-Security-Policy" content="default-src 'none'; frame-src $frames; style-src 'unsafe-inline'; script-src 'self' 'unsafe-inline' $sdk; worker-src blob:; media-src https: blob:; connect-src https:;">
        <style>html,body,#video{margin:0;width:100%;height:100%;border:0;background:#000;display:block}</style>
        </head><body>
        <script>
        let last = -1;
        function report(seconds, duration) {
            if (duration > 0 && Math.floor(seconds) !== last) {
                last = Math.floor(seconds);
                window.jumpflixPosition?.(seconds, duration);
            }
        }
        window.jumpflixPlayerStatus?.('ready');
        </script>
        $content
        </body></html>
    """.trimIndent()
}
