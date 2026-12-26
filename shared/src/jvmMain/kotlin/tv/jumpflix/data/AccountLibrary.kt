// SPDX-License-Identifier: GPL-3.0-only
package tv.jumpflix.data

import java.io.IOException
import java.time.Instant
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject
import tv.jumpflix.auth.AuthSession
import tv.jumpflix.xpop.XpopApi

/** The site keys films by provider and episodes by video ID. The Android cache also has a season. */
fun resumeKey(key: String): String = when {
    key.startsWith("movie:") -> key.split(':', limit = 3).take(2).joinToString(":")
    key.startsWith("series:") && ":ep:" in key ->
        key.substringBefore(":season:").substringBefore(":ep:") + ":ep:" + key.substringAfter(":ep:").removePrefix("yt:")
    else -> key
}

data class AccountHistory(val watched: Set<String>, val progress: List<Progress>)

private const val PAGE_SIZE = 500
private val itemPattern = Regex("(movie|series):[1-9][0-9]*")

private fun XpopApi.rows(session: AuthSession, table: String, filters: Map<String, String>, consume: (JSONObject) -> Unit) {
    var offset = 0
    do {
        val page = JSONArray(request(session, table, filters + mapOf("limit" to "$PAGE_SIZE", "offset" to "$offset")))
        for (i in 0 until page.length()) consume(page.getJSONObject(i))
        offset += page.length()
    } while (page.length() == PAGE_SIZE)
}

fun XpopApi.history(session: AuthSession): AccountHistory {
    val watched = mutableSetOf<String>()
    val progress = mutableMapOf<String, Progress>()
    rows(session, "watch_history", mapOf("user_id" to "eq.${session.profile.id}", "status" to "eq.active",
        "select" to "media_id,position_seconds,duration_seconds,watched_at,is_watched", "order" to "media_id.asc")) { row ->
        val mediaId = row.getString("media_id")
        val key = resumeKey(mediaId)
        if (row.optBoolean("is_watched")) {
            watched.add(mediaId)
            if (key.startsWith("series:")) watched.add(key)
            return@rows
        }
        val item = key.substringBefore(":ep:")
        if (!itemPattern.matches(item) || (item.startsWith("series:") && ":ep:" !in key)) return@rows
        val time = runCatching { Instant.parse(row.getString("watched_at")).toEpochMilli() }.getOrNull() ?: return@rows
        val value = Progress(key, item, "", row.optLong("position_seconds") * 1000,
            row.optLong("duration_seconds") * 1000, time)
        if (time > (progress[key]?.updatedAt ?: 0)) progress[key] = value
    }
    val complete = watched.mapTo(mutableSetOf(), ::resumeKey)
    return AccountHistory(watched, progress.values.filter { it.key !in complete && it.inProgress }.sortedByDescending { it.updatedAt })
}

/** Only advance an older unfinished row. A concurrent completion or newer device always wins. */
fun XpopApi.savePosition(session: AuthSession, mediaId: String, value: Progress) {
    require(itemPattern.matches(value.itemId) && resumeKey(mediaId) == resumeKey(value.key) &&
        resumeKey(mediaId).substringBefore(":ep:") == value.itemId)
    if (value.positionMs < 10_000 || value.durationMs <= 0 || value.positionMs.toDouble() / value.durationMs >= .85) return
    val time = Instant.ofEpochMilli(value.updatedAt).toString()
    val fields = JSONObject().put("position_seconds", value.positionMs / 1000).put("duration_seconds", value.durationMs / 1000)
        .put("percent_watched", value.positionMs.toDouble() / value.durationMs * 100).put("watched_at", time)
    val updated = request(session, "watch_history", mapOf("user_id" to "eq.${session.profile.id}", "media_id" to "eq.$mediaId",
        "status" to "eq.active", "is_watched" to "eq.false", "watched_at" to "lt.$time", "select" to "media_id"),
        fields, "PATCH", "return=representation")
    if (JSONArray(updated).length() != 0) return
    fields.put("user_id", session.profile.id).put("media_id", mediaId).put("status", "active")
        .put("media_type", if (":ep:" in mediaId) "episode" else "movie").put("is_watched", false)
    request(session, "watch_history", mapOf("on_conflict" to "user_id,media_id"), fields, "POST",
        "resolution=ignore-duplicates,return=minimal")
}

// Stable across devices. Do not select or edit a user's other lists by display name.
internal fun privateListId(owner: String) = UUID.nameUUIDFromBytes("tv.jumpflix/my-list/$owner".toByteArray()).toString()

private fun XpopApi.privateList(session: AuthSession, create: Boolean): String? {
    val owner = session.profile.id
    val id = privateListId(owner)
    fun lookup() = JSONArray(request(session, "profile_lists", mapOf("select" to "is_public",
        "id" to "eq.$id", "user_id" to "eq.$owner"))).optJSONObject(0)
    var row = lookup()
    if (row == null) {
        if (!create) return null
        request(session, "profile_lists", mapOf("on_conflict" to "id"),
            JSONObject().put("id", id).put("user_id", owner).put("title", "My list").put("is_public", false),
            "POST", "resolution=ignore-duplicates,return=minimal")
        row = lookup()
    }
    if (row == null || row.optBoolean("is_public", true)) throw IOException("My list must be private.")
    return id
}

fun XpopApi.savedTitles(session: AuthSession): Set<String> {
    val list = privateList(session, false) ?: return emptySet()
    val ids = linkedSetOf<String>()
    rows(session, "profile_list_items", mapOf("select" to "media_id,media:media_items(type)",
        "list_id" to "eq.$list", "order" to "added_at.desc,media_id.asc")) { row ->
        val type = row.optJSONObject("media")?.optString("type") ?: return@rows
        val id = "$type:${row.getLong("media_id")}"
        if (itemPattern.matches(id)) ids.add(id)
    }
    return ids
}

fun XpopApi.saveTitle(session: AuthSession, id: String, save: Boolean) {
    require(itemPattern.matches(id))
    val list = privateList(session, save) ?: return
    val media = id.substringAfter(':').toLong()
    if (save) request(session, "profile_list_items", mapOf("on_conflict" to "list_id,media_id"),
        JSONObject().put("list_id", list).put("media_id", media), "POST", "resolution=ignore-duplicates,return=minimal")
    else request(session, "profile_list_items", mapOf("list_id" to "eq.$list", "media_id" to "eq.$media"), method = "DELETE")
}
