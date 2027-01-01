// SPDX-License-Identifier: GPL-3.0-only
package tv.jumpflix.data

import java.io.IOException
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CommunityApiTest {
    @Test fun separatePublicAndOwnerRequests() = MockWebServer().use { server ->
        val api = CommunityApi(server.url("/community").toString())
        server.enqueue(MockResponse().setBody("""{"leaders":[]}"""))
        api.load("")
        assertNull(server.takeRequest().getHeader("Authorization"))
        assertThrows(IllegalArgumentException::class.java) { api.load("me") }
        assertThrows(IllegalArgumentException::class.java) { api.load("", "secret") }
        assertThrows(IllegalArgumentException::class.java) { api.load("", change = JSONObject()) }
        server.enqueue(MockResponse().setBody("""{"ok":true}"""))
        server.enqueue(MockResponse().setBody("""{"lists":[{"title":"Trips"}]}"""))
        val result = api.load("me", "session", JSONObject().put("action","create").put("title","Trips"))
        assertEquals("Trips",result.getJSONArray("lists").getJSONObject(0).getString("title"))
        val write = server.takeRequest()
        assertEquals("POST",write.method)
        assertEquals("Bearer session",write.getHeader("Authorization"))
        val read = server.takeRequest()
        assertEquals("/community?id=me",read.path)
        assertEquals("Bearer session",read.getHeader("Authorization"))
    }

    @Test fun noRedirectOfCredentialsOrReplayOfEdits() = MockWebServer().use { server ->
        val api = CommunityApi(server.url("/community").toString())
        server.enqueue(MockResponse().setResponseCode(307).setHeader("Location",server.url("/elsewhere")))
        assertThrows(IOException::class.java) { api.load("me","session",JSONObject().put("action","create")) }
        assertEquals(1,server.requestCount)
    }
}
