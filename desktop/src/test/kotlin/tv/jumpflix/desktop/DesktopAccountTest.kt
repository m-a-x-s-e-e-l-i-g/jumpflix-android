// SPDX-License-Identifier: GPL-3.0-only
package tv.jumpflix.desktop

import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Test
import java.net.URI
import kotlin.test.*

internal fun MockWebServer.loginResponses() {
    enqueue(MockResponse().setBody("""{"access_token":"access","refresh_token":"refresh","expires_in":3600,"user":{"id":"a","email":"a@example.test"}}"""))
    enqueue(MockResponse().setBody("""[{"media_id":"movie:9:yt:abcdefghijk"},{"media_id":"series:2:ep:one"}]"""))
    enqueue(MockResponse().setBody("""{"found":true,"watched_items":2,"ratings_count":1}"""))
    enqueue(MockResponse().setBody("[]"))
}

class DesktopAccountTest {
    @Test fun `desktop loads existing history and clears it even when remote logout fails`() = runBlocking {
        MockWebServer().use { server ->
            server.loginResponses()
            server.enqueue(MockResponse().setResponseCode(503))
            val account = DesktopAccount(server.url("/").toString(), "public")
            account.signIn("a@example.test", "password")
            assertEquals("a", account.profile?.id)
            assertEquals(setOf("movie:9"), account.watched)
            assertEquals(25L, account.summary?.total)
            assertNull(account.error)
            account.signOut()
            assertNull(account.profile)
            assertNull(account.summary)
            assertTrue(account.watched.isEmpty())
            assertNotNull(account.error)
            Unit
        }
    }

    @Test fun `desktop Google handoff uses a fresh loopback callback and private verifier`() = runBlocking {
        MockWebServer().use { server ->
            server.loginResponses()
            val account = DesktopAccount(server.url("/").toString(), "public")
            var link = ""
            account.google { url ->
                link = url
                val callback = requireNotNull(url.toHttpUrl().queryParameter("redirect_to")).toHttpUrl()
                assertEquals("www.jumpflix.tv", callback.host)
                assertEquals("/auth/desktop", callback.encodedPath)
                val path = "http://127.0.0.1:${callback.queryParameter("port")}/jumpflix/${callback.queryParameter("nonce")}"
                assertFails { URI("$path/wrong?code=wrong").toURL().readText() }
                URI("$path?code=valid-code").toURL().readText()
            }
            assertEquals("a", account.profile?.id)
            val exchange = server.takeRequest()
            assertEquals("/auth/v1/token?grant_type=pkce", exchange.path)
            val body = JSONObject(exchange.body.readUtf8())
            assertEquals("valid-code", body.getString("auth_code"))
            assertFalse(link.contains(body.getString("code_verifier")))
        }
    }
}
