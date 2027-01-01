// SPDX-License-Identifier: GPL-3.0-only
package tv.jumpflix.data

import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

internal class CommunityApi(
    private val endpoint: String = "https://www.jumpflix.tv/api/mobile/v1/community"
) {
    private val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .callTimeout(20, TimeUnit.SECONDS).retryOnConnectionFailure(false).build()

    fun load(id: String, token: String? = null, change: JSONObject? = null): JSONObject {
        require(id.isEmpty() || id == "me" || id.matches(Regex("[0-9a-fA-F-]{36}")))
        require((id == "me") == (token != null) && (change == null || token != null))
        val request = Request.Builder().url(endpoint).header("Accept", "application/json")
        if (token != null) request.header("Authorization", "Bearer $token")
        if (change != null) {
            val result = fetch(request.post(change.toString().toRequestBody("application/json".toMediaType())).build())
            check(result.getBoolean("ok"))
        }
        try {
            return fetch(request.get().url(endpoint + if (id.isEmpty()) "" else "?id=$id").build())
        } catch (e: IOException) {
            if (change != null) throw IOException("Saved. Reopen this screen to refresh.")
            throw e
        }
    }

    private fun fetch(request: Request): JSONObject = client.newCall(request).execute().use {
        if (!it.isSuccessful) throw IOException(when (it.code) {
            400 -> "Check the name, Instagram handle or YouTube channel."
            401 -> "Please sign in again."
            409 -> "List changed. Reopen it and try again."
            else -> "Could not load JUMPFLIX. Try again."
        })
        JSONObject(it.body!!.string())
    }
}
