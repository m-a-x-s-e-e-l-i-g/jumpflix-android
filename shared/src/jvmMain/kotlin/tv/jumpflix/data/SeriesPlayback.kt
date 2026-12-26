// SPDX-License-Identifier: GPL-3.0-only
package tv.jumpflix.data

data class EpisodeChoice(val season: Season, val episode: Episode, val action: String, val startSeconds: Long) {
    val label get() = "$action  ·  S${season.number} E${episode.position}"
}

/** Keep the catalog's order, including specials and non-contiguous episode numbers. */
fun CatalogItem.seriesPlayback(progress: List<Progress>, completed: Set<String>): EpisodeChoice? {
    if (type != "series" || paid || !available || availableSeasons.isEmpty()) return null
    val entries = availableSeasons.flatMap { season -> season.episodes.map { season to it } }
    val prefix = "$id:ep:"
    val local = progress.filter { it.itemId == id }
    val byKey = entries.associateBy { prefix + it.second.id }
    val latest = local.filter { it.inProgress && resumeKey(it.key) in byKey && resumeKey(it.key) !in completed }
        .maxByOrNull { it.updatedAt }
    if (latest != null) {
        val (season, episode) = byKey.getValue(resumeKey(latest.key))
        return EpisodeChoice(season, episode, "Resume", latest.positionMs / 1000)
    }
    val lastSeen = entries.indexOfLast { prefix + it.second.id in completed }
    val next = entries.getOrNull(lastSeen + 1)
        ?: entries.firstOrNull { prefix + it.second.id !in completed }
    if (next == null) return EpisodeChoice(entries.first().first, entries.first().second, "Rewatch", 0)
    val action = if (lastSeen >= 0 && lastSeen < entries.lastIndex) "Next episode" else "Play"
    return EpisodeChoice(next.first, next.second, action, 0)
}

/** Android guests have no server-side watched rows. Keep their completion threshold in sync with Progress. */
fun completedEpisodes(id: String, progress: List<Progress>, watched: Set<String>): Set<String> {
    val completed = watched.asSequence().filter { it.startsWith("$id:") }.map(::resumeKey).toMutableSet()
    return progress.asSequence().filter { it.itemId == id && it.finished }.mapTo(completed) { resumeKey(it.key) }
}

const val AUTOPLAY_SECONDS = 8

/** Follow the episode that actually ended, independent of the viewer's watch history. */
fun CatalogItem.nextEpisode(currentKey: String): EpisodeChoice? {
    if (type != "series" || paid || !available) return null
    val current = resumeKey(currentKey)
    var found = false
    for (season in availableSeasons) for (episode in season.episodes) {
        val key = "$id:ep:${episode.id}"
        if (key == current) {
            found = true
        } else if (found) {
            // Only an explicit user action can hand off to another app.
            if (episode.playback?.kind == "external") return null
            return EpisodeChoice(season, episode, "Next episode", 0)
        }
    }
    return null
}
