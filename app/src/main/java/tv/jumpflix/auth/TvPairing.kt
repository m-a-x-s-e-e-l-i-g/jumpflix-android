// SPDX-License-Identifier: GPL-3.0-only
package tv.jumpflix.auth

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject

internal const val TV_PAGE = "https://www.jumpflix.tv/auth/tv"
internal class PairingUnavailable : IOException()

internal class TvPairing {
    private val transaction = GoogleOAuth.create()
    private val channel = GoogleOAuth.create().verifier
    val verifier get() = transaction.verifier
    val topic = "realtime:tv-$channel"
    val label = transaction.challenge.take(6).uppercase(java.util.Locale.ROOT)
    val url = TV_PAGE + "#" + transaction.challenge + "." + channel
    fun matrix() = QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, 0, 0)

    fun authorization(message: JSONObject): String? {
        if (message.optString("topic") != topic || message.optString("event") != "broadcast") return null
        val body = message.optJSONObject("payload") ?: return null
        if (body.optString("event") != "authorize") return null
        return (body.optJSONObject("payload")?.opt("code") as? String)
            ?.takeIf { it.matches(Regex("[A-Za-z0-9._~-]{1,2048}")) }
    }
    override fun toString() = "TvPairing([redacted])"
}

// The random topic carries one PKCE code only. The session and verifier never leave the TV.
internal class TvChannel(private val base: String, private val publicKey: String) {
    private val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS).pingInterval(20, TimeUnit.SECONDS).build()

    // Do not invite a scan until this deployment supports the PKCE hand-off.
    fun requirePage() {
        val request = Request.Builder().url(TV_PAGE).head().build()
        client.newCall(request).execute().use {
            if (!it.isSuccessful || it.header("X-Jumpflix-TV") != "pkce-v1") throw PairingUnavailable()
        }
    }

    suspend fun receive(pair: TvPairing, ready: () -> Unit): String = coroutineScope {
        val joined = CompletableDeferred<Unit>()
        val code = CompletableDeferred<String>()
        val endpoint = base.toHttpUrl().newBuilder().addPathSegments("realtime/v1/websocket")
            .addQueryParameter("apikey", publicKey).addQueryParameter("vsn", "1.0.0").build()
        require(endpoint.isHttps)
        fun fail() {
            val error = IOException("TV sign-in disconnected")
            joined.completeExceptionally(error)
            code.completeExceptionally(error)
        }
        val socket = client.newWebSocket(Request.Builder().url(endpoint).build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val config = JSONObject().put("broadcast", JSONObject().put("self", false))
                    .put("presence", JSONObject().put("enabled", false)).put("private", false)
                webSocket.send(JSONObject().put("topic", pair.topic).put("event", "phx_join")
                    .put("payload", JSONObject().put("config", config)).put("ref", "1").toString())
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                if (text.length > 8192) return
                val msg = runCatching { JSONObject(text) }.getOrNull() ?: return
                if (msg.optString("topic") != pair.topic) return
                when (msg.optString("event")) {
                    "phx_reply" -> if (msg.optString("ref") == "1") {
                        if (msg.optJSONObject("payload")?.optString("status") == "ok") joined.complete(Unit) else fail()
                    }
                    "phx_close", "phx_error" -> fail()
                    "broadcast" -> if (joined.isCompleted) pair.authorization(msg)?.let { code.complete(it) }
                }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = fail()
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) = fail()
        })
        val heartbeat = launch {
            var ref = 2
            while (true) {
                delay(20_000)
                if (!socket.send("""{"topic":"phoenix","event":"heartbeat","payload":{},"ref":"${ref++}"}""")) fail()
            }
        }
        try {
            withTimeout(15_000) { joined.await() }
            ready()
            code.await()
        } finally {
            heartbeat.cancel()
            socket.cancel()
        }
    }
}
