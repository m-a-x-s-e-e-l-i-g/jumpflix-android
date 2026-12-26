// SPDX-License-Identifier: GPL-3.0-only
package tv.jumpflix.desktop

import androidx.compose.runtime.*
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.util.UUID
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import tv.jumpflix.auth.*
import tv.jumpflix.stats.UserStats
import tv.jumpflix.stats.UserStatsApi
import tv.jumpflix.data.*
import tv.jumpflix.xpop.WatchedItem
import tv.jumpflix.xpop.MediaAccountState
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tv.jumpflix.xpop.XpopApi
import tv.jumpflix.xpop.XpopSummary

private const val CALLBACK = "https://www.jumpflix.tv/auth/desktop"

// The browser returns a short-lived PKCE code. Only the app has the verifier.
internal class DesktopCallback : AutoCloseable {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val nonce = UUID.randomUUID().toString().replace("-", "")
    private val path = "/jumpflix/$nonce"
    private val authority = "127.0.0.1:${server.address.port}"
    val redirect = "$CALLBACK?port=${server.address.port}&nonce=$nonce"
    private val result = CompletableDeferred<String?>()

    init {
        server.createContext(path) { request ->
            request.use {
                val query = it.requestURI.rawQuery.orEmpty()
                val code = Regex("code=([A-Za-z0-9._~-]{1,2048})").matchEntire(query)?.groupValues?.get(1)
                if (it.requestMethod != "GET" || it.requestURI.rawPath != path ||
                    it.requestHeaders.getFirst("Host") != authority || (code == null && query != "error=cancelled")) {
                    it.sendResponseHeaders(400, -1)
                    return@use
                }
                val bytes = "Return to JUMPFLIX to finish signing in. You can close this tab.".toByteArray()
                it.responseHeaders.set("Content-Type", "text/plain; charset=utf-8")
                it.responseHeaders.set("Cache-Control", "no-store")
                it.responseHeaders.set("Referrer-Policy", "no-referrer")
                it.sendResponseHeaders(200, bytes.size.toLong())
                it.responseBody.use { stream -> stream.write(bytes) }
                result.complete(code)
            }
        }
        server.start()
    }

    suspend fun receive() = withTimeoutOrNull(300_000) { result.await() }
    override fun close() = server.stop(0)
}

// One account per running app. Never write desktop credentials or tokens to disk.
internal class DesktopAccount(private val origin: String, publicKey: String, cache: File = cacheDirectory(),
    site: String = "https://www.jumpflix.tv") {
    val credits = VideoCreditsRepository(File(cache, "video-credits"), site, origin, publicKey,
        userAgent = "Jumpflix-Desktop/0.1.0-alpha34")
    private val stats = UserStatsApi(origin, publicKey)
    val reviews = ReviewRepository(origin, publicKey)
    val people = PersonRepository(File(cache, "people"), origin, publicKey)
    val music = MusicSearchRepository(File(cache, "music-search-v1.json"), origin, publicKey)
    suspend fun googleAvailable() = origin.startsWith("https://") && supportsGoogle()
    private val api = AuthApi(origin, publicKey)
    private val xpop = XpopApi(origin, publicKey)
    private var session: AuthSession? = null
    private val writes = Mutex()
    private val pending = mutableMapOf<String, Progress>()
    var saved by mutableStateOf(emptySet<String>())
        private set
    var progress by mutableStateOf(emptyList<Progress>())
        private set
    var completed by mutableStateOf(emptySet<String>())
        private set
    fun seen(key: String) = resumeKey(key) in completed
    fun resume(key: String) = progress.firstOrNull { it.key == resumeKey(key) }?.positionMs?.div(1000) ?: 0L
    var profile by mutableStateOf<AccountProfile?>(null)
        private set
    var summary by mutableStateOf<XpopSummary?>(null)
        private set
    var watched by mutableStateOf(emptySet<String>())
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    suspend fun signIn(email: String, password: String) = authenticate {
        api.signIn(email, password)
    }

    suspend fun google(openUrl: (String) -> Unit) = authenticate {
        val transaction = GoogleOAuth.create()
        DesktopCallback().use { callback ->
            openUrl(GoogleOAuth.authorizationUrl(origin, transaction, callback.redirect))
            val code = callback.receive() ?: return@authenticate null
            api.exchangeCode(code, transaction.verifier)
        }
    }

    private suspend fun authenticate(login: suspend () -> AuthSession?) {
        if (busy || session != null) return
        busy = true
        error = null
        try {
            val current = withContext(Dispatchers.IO) { login() }
            if (current == null) {
                error = "Google sign-in cancelled or timed out."
                return
            }
            session = current
            profile = current.profile
            loadHistory(current)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: AuthFailure) {
            error = failure.message
        } catch (_: Exception) {
            error = "Could not sign in. Check your connection and try again."
        } finally { busy = false }
    }

    private suspend fun loadHistory(current: AuthSession) {
        try {
            val history = withContext(Dispatchers.IO) { xpop.history(current) }
            completed = history.watched.mapTo(mutableSetOf(), ::resumeKey)
            watched = watchedTitleIds(completed)
            progress = history.progress
            try {
                saved = withContext(Dispatchers.IO) { xpop.savedTitles(current) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = "Could not load My list. Check that the list is private." }
            summary = withContext(Dispatchers.IO) { xpop.summary(current) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error = "Could not load all your account activity."
        }
    }

    private suspend fun validSession(owner: String): AuthSession {
        val current = checkNotNull(session)
        check(current.profile.id == owner)
        if (current.expiresAt > System.currentTimeMillis() / 1000 + 60) return current
        val renewed = withContext(Dispatchers.IO) { api.refresh(current.refreshToken) }
        check(renewed.profile.id == owner && session === current)
        session = renewed
        return renewed
    }

    suspend fun loadStats(owner: String): UserStats {
        val current = writes.withLock { validSession(owner) }
        val result = withContext(Dispatchers.IO) { stats.load(current) }
        check(profile?.id == owner)
        return result
    }

    suspend fun feedback(owner: String, itemId: String): MediaAccountState = writes.withLock {
        val current = validSession(owner)
        withContext(Dispatchers.IO) { xpop.feedback(current, itemId) }
    }

    suspend fun saveFeedback(previous: MediaAccountState, rating: Int? = null, review: String? = null): MediaAccountState {
        val owner = requireNotNull(previous.ownerId)
        require(previous.loaded && ((rating != null) xor (review != null)))
        check(!busy && owner == profile?.id)
        val id = reviewMediaId(previous.itemId)
        busy = true
        try {
            return writes.withLock {
                val current = validSession(owner)
                if (rating != null) {
                    withContext(Dispatchers.IO) { xpop.saveRating(current, id, rating) }
                    if (previous.rating == null) summary = summary?.let { it.copy(ratings = it.ratings + 1) }
                    previous.copy(rating = rating)
                } else {
                    val body = requireNotNull(review).trim()
                    withContext(Dispatchers.IO) { xpop.saveReview(current, id, body) }
                    if (previous.review.isBlank()) summary = summary?.let { it.copy(reviews = it.reviews + 1) }
                    previous.copy(review = body)
                }
            }
        } finally { busy = false }
    }

    suspend fun toggle(id: String) {
        val owner = profile?.id ?: return
        if (busy) return
        busy = true
        error = null
        try {
            writes.withLock {
                val current = validSession(owner)
                val add = id !in saved
                withContext(Dispatchers.IO) { xpop.saveTitle(current, id, add) }
                saved = if (add) saved + id else saved - id
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { error = "Could not update your private list. Please try again." }
        finally { busy = false }
    }

    private suspend fun saveWatched(current: AuthSession, item: WatchedItem) {
        val added = withContext(Dispatchers.IO) { xpop.markWatched(current, item) }
        if (added) summary = summary?.let { it.copy(watching = it.watching + 1) }
    }

    suspend fun markWatched(mediaId: String) {
        val owner = profile?.id ?: return
        if (busy || seen(mediaId)) return
        busy = true
        error = null
        try {
            writes.withLock {
                if (seen(mediaId)) return@withLock
                val type = if (":ep:" in mediaId) "episode" else "movie"
                saveWatched(validSession(owner), WatchedItem(mediaId, type))
                val key = resumeKey(mediaId)
                pending.keys.removeAll { resumeKey(it) == key }
                progress = progress.filterNot { it.key == key }
                completed = completed + key
                watched = watchedTitleIds(completed)
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { error = "Could not mark as watched. Please try again." }
        finally { busy = false }
    }

    fun record(mediaId: String, title: String, position: Long, duration: Long) {
        if (profile == null || seen(mediaId) || duration <= 0 || position !in 1..duration) return
        if (position < 10_000 && position.toDouble() / duration < .85) return
        val key = resumeKey(mediaId)
        if (pending[mediaId]?.positionMs == position || progress.firstOrNull { it.key == key }?.positionMs == position) return
        val value = Progress(key, key.substringBefore(":ep:"), title, position, duration, System.currentTimeMillis())
        pending[mediaId] = value
        val remaining = progress.filterNot { it.key == key }
        if (position.toDouble() / duration >= .85) {
            completed = completed + key
            watched = watchedTitleIds(completed)
            progress = remaining
        } else progress = listOf(value) + remaining
    }

    private suspend fun sendPending(current: AuthSession) {
        for ((key, value) in pending.toMap()) {
            val type = if (":ep:" in key) "episode" else "movie"
            val item = WatchedItem.completed(key, type, value.positionMs, value.durationMs)
            if (item != null) saveWatched(current, item)
            else withContext(Dispatchers.IO) { xpop.savePosition(current, key, value) }
            if (pending[key] == value) pending.remove(key)
        }
    }

    suspend fun flush() {
        val owner = profile?.id ?: return
        if (pending.isEmpty()) return
        writes.withLock {
            if (profile?.id != owner) return
            try { sendPending(validSession(owner)) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = "Viewing progress will retry during this session." }
        }
    }

    suspend fun refresh() {
        val owner = profile?.id ?: return
        if (busy) return
        busy = true
        error = null
        try {
            writes.withLock {
                val current = validSession(owner)
                sendPending(current)
                loadHistory(current)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error = "Could not refresh your session. Try signing in again."
        } finally { busy = false }
    }

    suspend fun signOut() {
        if (busy || session == null) return
        busy = true
        flush()
        val old = checkNotNull(session)
        pending.clear()
        progress = emptyList()
        saved = emptySet()
        completed = emptySet()
        session = null
        profile = null
        error = null
        watched = emptySet()
        summary = null
        try {
            withContext(Dispatchers.IO) { api.signOut(old.accessToken) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error = "Signed out here. Could not revoke the remote session."
        } finally { busy = false }
    }

    companion object {
        fun configured(): DesktopAccount {
            val config = JSONObject(requireNotNull(DesktopAccount::class.java.getResourceAsStream("/auth-config.json"))
                .bufferedReader().use { it.readText() })
            return DesktopAccount(config.getString("url").also { require(it.startsWith("https://")) },
                config.getString("publishableKey"))
        }

        // Older website deployments cannot complete a browser handoff.
        private val availabilityClient = OkHttpClient.Builder().callTimeout(3, java.util.concurrent.TimeUnit.SECONDS).build()

        private suspend fun supportsGoogle(): Boolean = withContext(Dispatchers.IO) {
            try {
                availabilityClient.newCall(Request.Builder().url(CALLBACK).head().build()).execute().use {
                    it.isSuccessful && it.header("X-Jumpflix-Desktop") == "pkce-v1"
                }
            } catch (_: java.io.IOException) { false }
        }
    }
}
