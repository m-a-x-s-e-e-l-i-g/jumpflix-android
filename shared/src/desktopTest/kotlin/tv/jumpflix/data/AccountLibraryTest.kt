// SPDX-License-Identifier: GPL-3.0-only
package tv.jumpflix.data

import kotlin.test.*
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import tv.jumpflix.auth.AccountProfile
import tv.jumpflix.auth.AuthSession
import tv.jumpflix.xpop.XpopApi

class AccountLibraryTest {
    private val session = AuthSession("access", "refresh", Long.MAX_VALUE, AccountProfile("owner", "a@example.test", "Viewer"))
    private val server = MockWebServer()
    private val api = XpopApi(server.url("/").toString(), "public")
    private fun respond(body: String) = server.enqueue(MockResponse().setBody(body))
    @AfterTest fun close() { server.shutdown() }

    @Test fun historyNormalizesProvidersAndKeepsEpisodesSeparate() {
        respond("""[
          {"media_id":"movie:9:yt:abc","position_seconds":50,"duration_seconds":80,"watched_at":"2026-03-01T10:00:00Z"},
          {"media_id":"movie:9:vimeo:42","position_seconds":25,"duration_seconds":80,"watched_at":"2026-03-02T10:00:00Z"},
          {"media_id":"series:4:ep:yt:abc","position_seconds":35,"duration_seconds":90,"watched_at":"2026-03-03T10:00:00Z"},
          {"media_id":"series:4:ep:def","is_watched":true},
          {"media_id":"movie:7","is_watched":true},
          {"media_id":"movie:7:yt:abc","position_seconds":20,"duration_seconds":45,"watched_at":"2026-03-01T10:00:00Z"}
        ]""")
        val history = api.history(session)
        assertEquals(listOf("series:4:ep:abc", "movie:9"), history.progress.map { it.key })
        assertEquals(25000L, history.progress.last().positionMs)
        assertEquals("series:4:ep:abc", resumeKey("series:4:season:2:ep:abc"))
        assertTrue("series:4:ep:def" in history.watched)
        assertEquals("eq.owner", server.takeRequest().requestUrl!!.queryParameter("user_id"))
    }

    @Test fun positionWritesCannotReplaceNewerProgressOrCompletedRows() {
        respond("[]")
        respond("")
        val value = Progress("movie:7", "movie:7", "Title", 31000, 80000, 100000)
        api.savePosition(session, "movie:7:yt:abc", value)
        val patch = server.takeRequest()
        assertEquals("PATCH", patch.method)
        assertEquals("eq.false", patch.requestUrl!!.queryParameter("is_watched"))
        assertEquals("lt.1970-01-01T00:01:40Z", patch.requestUrl!!.queryParameter("watched_at"))
        assertEquals("eq.active", patch.requestUrl!!.queryParameter("status"))
        val insert = server.takeRequest()
        assertContains(insert.getHeader("Prefer")!!, "ignore-duplicates")
        val data = JSONObject(insert.body.readUtf8())
        assertEquals(31, data.getInt("position_seconds"))
        assertFalse(data.getBoolean("is_watched"))
        api.savePosition(session, "movie:7", value.copy(positionMs = 70000))
        assertFailsWith<IllegalArgumentException> { api.savePosition(session, "movie:8", value) }
        assertEquals(2, server.requestCount)
    }

    @Test fun bookmarksCreateOnlyAPrivateOwnerListAndOnlyOnSave() {
        respond("[]")
        assertTrue(api.savedTitles(session).isEmpty())
        server.takeRequest()
        respond("[]")
        respond("")
        respond("""[{"is_public":false}]""")
        respond("")
        api.saveTitle(session, "movie:7", true)
        val lookup = server.takeRequest().requestUrl!!
        assertEquals("eq.owner", lookup.queryParameter("user_id"))
        val list = JSONObject(server.takeRequest().body.readUtf8())
        assertFalse(list.getBoolean("is_public"))
        assertEquals(privateListId("owner"), list.getString("id"))
        assertNotEquals(privateListId("other"), list.getString("id"))
        server.takeRequest()
        val item = JSONObject(server.takeRequest().body.readUtf8())
        assertEquals(7, item.getInt("media_id"))
        assertEquals(list.getString("id"), item.getString("list_id"))
    }

    @Test fun publicListIsNeverUsedForPrivateSaves() {
        respond("""[{"is_public":true}]""")
        assertFailsWith<java.io.IOException> { api.saveTitle(session, "movie:7", true) }
        assertEquals(1, server.requestCount)
    }

    @Test fun remoteListContainsMoviesAndSeriesAndDeleteIsScoped() {
        respond("""[{"is_public":false}]""")
        respond("""[{"media_id":8,"media":{"type":"series"}},{"media_id":9,"media":{"type":"movie"}}]""")
        assertEquals(setOf("series:8","movie:9"), api.savedTitles(session))
        server.takeRequest(); server.takeRequest()
        respond("""[{"is_public":false}]""")
        respond("")
        api.saveTitle(session, "series:8", false)
        server.takeRequest()
        val delete = server.takeRequest()
        assertEquals("DELETE", delete.method)
        assertEquals("eq.8", delete.requestUrl!!.queryParameter("media_id"))
        assertEquals("eq.${privateListId("owner")}", delete.requestUrl!!.queryParameter("list_id"))
    }
}
