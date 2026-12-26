// SPDX-License-Identifier: GPL-3.0-only
package tv.jumpflix.data

import android.content.Context
import org.json.JSONObject
import tv.jumpflix.auth.AuthSession
import tv.jumpflix.xpop.XpopApi

/** Alpha 28's device-only records remain in the guest library. Never attribute them to a login. */
class LibraryStore(context: Context, private val owner: String? = null) {
    private val prefs = context.getSharedPreferences("jumpflix-library" + (owner?.let { "-$it" } ?: ""), Context.MODE_PRIVATE)
    private fun json(name: String) = runCatching { JSONObject(prefs.getString(name, "{}") ?: "{}") }.getOrDefault(JSONObject())
    fun saved(): Set<String> = prefs.getStringSet("saved", emptySet())?.toSet().orEmpty()

    fun toggle(id: String): Set<String> = synchronized(lock) {
        val ids = saved().toMutableSet()
        if (!ids.remove(id)) ids.add(id)
        val edit = prefs.edit().putStringSet("saved", ids)
        if (owner != null) edit.putString("edits", json("edits").put(id, id in ids).toString())
        edit.apply()
        ids
    }

    private fun decode(key: String, entry: JSONObject) = Progress(key, entry.getString("itemId"), entry.optString("title"),
        entry.optLong("positionMs"), entry.optLong("durationMs"), entry.optLong("updatedAt"))

    private fun encode(value: Progress) = JSONObject().put("itemId", value.itemId).put("title", value.title)
        .put("positionMs", value.positionMs).put("durationMs", value.durationMs).put("updatedAt", value.updatedAt)

    fun progress(): List<Progress> {
        val entries = json("progress")
        return entries.keys().asSequence().mapNotNull { key ->
            runCatching { decode(key, entries.getJSONObject(key)) }.getOrNull()
        }.sortedByDescending { it.updatedAt }.toList()
    }

    fun record(key: String, itemId: String, title: String, positionMs: Long, durationMs: Long, mediaId: String = "") {
        if (positionMs <= 0 || durationMs <= 0) return
        val localKey = if (owner == null) key else resumeKey(key)
        synchronized(lock) {
            val entries = json("progress")
            if (entries.optJSONObject(localKey)?.optLong("positionMs") == positionMs) return
            val value = Progress(localKey, itemId, title, positionMs, durationMs, System.currentTimeMillis())
            val data = encode(value)
            if (owner != null && mediaId.isNotBlank() && positionMs >= 10_000 && positionMs.toDouble() / durationMs < .85)
                data.put("pending", mediaId)
            prefs.edit().putString("progress", entries.put(localKey, data).toString()).apply()
        }
    }

    /** Snapshot changes before doing IO. Acknowledgements never clear a later tap or seek. */
    fun flush(api: XpopApi, session: AuthSession) {
        require(owner == session.profile.id)
        val entries = json("progress")
        for (key in entries.keys()) {
            val entry = entries.getJSONObject(key)
            val mediaId = entry.optString("pending").takeIf { it.isNotBlank() } ?: continue
            api.savePosition(session, mediaId, decode(key, entry))
            synchronized(lock) {
                val current = json("progress")
                val latest = current.optJSONObject(key)
                if (latest != null && latest.optLong("updatedAt") == entry.optLong("updatedAt")) {
                    latest.remove("pending")
                    prefs.edit().putString("progress", current.toString()).apply()
                }
            }
        }
        val edits = json("edits")
        for (id in edits.keys()) {
            val saved = edits.getBoolean(id)
            api.saveTitle(session, id, saved)
            synchronized(lock) {
                val remaining = json("edits")
                if (remaining.opt(id) == saved) {
                    remaining.remove(id)
                    prefs.edit().putString("edits", remaining.toString()).apply()
                }
            }
        }
    }

    fun pull(api: XpopApi, session: AuthSession) {
        require(owner == session.profile.id)
        val history = api.history(session)
        synchronized(lock) {
            val merged = JSONObject()
            history.progress.forEach { merged.put(it.key, encode(it)) }
            val local = json("progress")
            for (key in local.keys()) {
                val row = local.getJSONObject(key)
                if (row.has("pending")) merged.put(key, row)
            }
            prefs.edit().putString("progress", merged.toString()).apply()
        }
        val ids = api.savedTitles(session).toMutableSet()
        synchronized(lock) {
            val edits = json("edits")
            for (id in edits.keys()) if (edits.getBoolean(id)) ids.add(id) else ids.remove(id)
            prefs.edit().putStringSet("saved", ids).apply()
        }
    }

    private companion object { val lock = Any() }
}
