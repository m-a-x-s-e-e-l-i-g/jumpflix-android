// SPDX-License-Identifier: GPL-3.0-only
package tv.jumpflix.data

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/** Same public author view as the website; never sends a session or reads account tables. */
class ReviewRepository(private val baseUrl: String, private val publicKey: String,
    private val client: OkHttpClient = publicCatalogClient) {

    suspend fun page(itemId: String, cursor: ReviewCursor? = null, pageSize: Int = 10): ReviewPage = withContext(Dispatchers.IO) {
        val mediaId = reviewMediaId(itemId)
        require(pageSize in 1..50)
        require(cursor == null || cursor.id > 0)
        val url = "$baseUrl/rest/v1/reviews_with_author".toHttpUrl().newBuilder()
            .addQueryParameter("select", "id,media_id,author_name,body,created_at,updated_at")
            .addQueryParameter("media_id", "eq.$mediaId").addQueryParameter("order", "updated_at.desc,id.desc")
            .addQueryParameter("limit", (pageSize + 1).toString())
        cursor?.let { url.addQueryParameter("or", "(updated_at.lt.${it.updated},and(updated_at.eq.${it.updated},id.lt.${it.id}))") }
        val request = Request.Builder().url(url.build()).header("apikey", publicKey).header("Accept", "application/json").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Reviews could not be loaded.")
            parseReviews(response.body?.string() ?: throw IOException("Review response was empty."), mediaId, pageSize)
        }
    }
}
