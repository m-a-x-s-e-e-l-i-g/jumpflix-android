// SPDX-License-Identifier: GPL-3.0-only
package tv.jumpflix

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import tv.jumpflix.auth.TvChannel
import tv.jumpflix.auth.TvPairing

class TvChannelTest {
    @Test fun liveDisposableTopicHasNoUserSession() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveTv") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val config = JSONObject(context.assets.open("auth-config.json").bufferedReader().use { it.readText() })
        val origin = config.getString("url")
        val key = config.getString("publishableKey")
        val pairing = TvPairing()
        runBlocking {
            val result = withTimeout(25_000) {
                TvChannel(origin, key).receive(pairing) {
                    launch(Dispatchers.IO) {
                        val topic = "tv-" + pairing.url.substringAfter('#').substringAfter('.')
                        val body = """{"messages":[{"topic":"$topic","event":"authorize","payload":{"code":"fixture-only"}}]}"""
                        val request = Request.Builder().url("$origin/realtime/v1/api/broadcast").header("apikey", key)
                            .post(body.toRequestBody("application/json".toMediaType())).build()
                        OkHttpClient().newCall(request).execute().use { assertTrue(it.isSuccessful) }
                    }
                }
            }
            assertEquals("fixture-only", result)
        }
    }
}
