// SPDX-License-Identifier: GPL-3.0-only
package tv.jumpflix

import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import java.util.UUID
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import tv.jumpflix.auth.AccountProfile
import tv.jumpflix.auth.AuthSession
import tv.jumpflix.data.LibraryStore
import tv.jumpflix.xpop.XpopApi

class LibraryStoreTest {
    @Test fun queuedProgressAndEditsBelongOnlyToTheCurrentAccount() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val owner = UUID.randomUUID().toString()
        val other = UUID.randomUUID().toString()
        val session = AuthSession("test", "test", Long.MAX_VALUE, AccountProfile(owner, "", ""))
        try {
            val store = LibraryStore(context, owner)
            store.toggle("movie:7")
            store.record("series:4:season:2:ep:test", "series:4", "Episode", 20000, 70000, "series:4:ep:test")
            val second = LibraryStore(context, other)
            assertTrue(second.progress().isEmpty())
            assertTrue(second.saved().isEmpty())
            val reopened = LibraryStore(context, owner)
            assertEquals(20000L, reopened.progress().single().positionMs)
            assertTrue("movie:7" in reopened.saved())
            val requests = mutableListOf<String>()
            var offline = true
            val client = OkHttpClient.Builder().addInterceptor { chain ->
                val request = chain.request()
                if (offline) throw IOException("offline")
                requests.add(request.method)
                val response = when (request.method) {
                    "PATCH" -> """[{"media_id":"series:4:ep:test"}]"""
                    "GET" -> """[{"is_public":false}]"""
                    else -> ""
                }
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body(response.toResponseBody()).build()
            }.build()
            val api = XpopApi("https://example.test", "public", client)
            assertThrows(IllegalArgumentException::class.java) { second.flush(api, session) }
            assertThrows(IOException::class.java) { reopened.flush(api, session) }
            offline = false
            reopened.flush(api, session)
            reopened.flush(api, session)
            assertEquals(listOf("PATCH", "GET", "POST"), requests)
        } finally {
            context.deleteSharedPreferences("jumpflix-library-$owner")
            context.deleteSharedPreferences("jumpflix-library-$other")
        }
    }
}
