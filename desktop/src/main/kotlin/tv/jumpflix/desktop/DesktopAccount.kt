// SPDX-License-Identifier: GPL-3.0-only
package tv.jumpflix.desktop

import androidx.compose.runtime.*
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.UUID
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import tv.jumpflix.auth.*
import tv.jumpflix.data.watchedTitleIds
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
internal class DesktopAccount(private val origin: String, publicKey: String) {
    suspend fun googleAvailable() = origin.startsWith("https://") && supportsGoogle()
    private val api = AuthApi(origin, publicKey)
    private val xpop = XpopApi(origin, publicKey)
    private var session: AuthSession? = null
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
            watched = withContext(Dispatchers.IO) { watchedTitleIds(xpop.watchedItems(current)) }
            summary = withContext(Dispatchers.IO) { xpop.summary(current) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error = "Could not load all your account activity."
        }
    }

    suspend fun refresh() {
        var current = session ?: return
        if (busy) return
        busy = true
        error = null
        try {
            if (current.expiresAt <= System.currentTimeMillis() / 1000 + 60) {
                current = withContext(Dispatchers.IO) { api.refresh(current.refreshToken) }
                session = current
            }
            loadHistory(current)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error = "Could not refresh your session. Try signing in again."
        } finally { busy = false }
    }

    suspend fun signOut() {
        val old = session ?: return
        if (busy) return
        busy = true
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
