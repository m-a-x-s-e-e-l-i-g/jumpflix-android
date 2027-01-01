// SPDX-License-Identifier: GPL-3.0-only
package tv.jumpflix.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import java.text.NumberFormat
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import tv.jumpflix.auth.AccountRepository
import tv.jumpflix.data.CatalogItem
import tv.jumpflix.data.CommunityApi

internal data class CommunityPage(val id: String, val film: CatalogItem? = null)
private fun JSONObject.rows(key: String) = optJSONArray(key)?.let { a ->
    List(a.length()) { a.getJSONObject(it) }
}.orEmpty()

private fun JSONObject.titles() = getJSONArray("items").let { a ->
    List(a.length()) { a.getLong(it) }
}

@Composable
internal fun CommunityDialog(page: CommunityPage, owner: String?, tv: Boolean, films: List<CatalogItem>,
    close: () -> Unit, select: (CatalogItem) -> Unit) {
    val context = LocalContext.current.applicationContext
    val api = remember { CommunityApi() }
    val scope = rememberCoroutineScope()
    val numbers = remember { NumberFormat.getIntegerInstance() }
    var target by remember { mutableStateOf(page.id) }
    var data by remember { mutableStateOf<JSONObject?>(null) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf("") }
    var listId by remember { mutableStateOf("") }
    var form by remember { mutableStateOf("") }
    val own = target == "me"
    val media = page.film?.id?.substringAfter(':')?.toLongOrNull()
    val catalog = remember(films) { films.associateBy { it.id.substringAfter(':').toLongOrNull() } }

    fun load(change: JSONObject? = null) {
        if (busy) return
        busy = true
        problem = ""
        val id = target
        scope.launch {
            try {
                data = if (id == "me") {
                    AccountRepository.get(context).authenticated(checkNotNull(owner)) {
                        api.load(id, it.accessToken, change)
                    }
                } else withContext(Dispatchers.IO) { api.load(id) }
                if (change?.optString("action") == "delete") listId = ""
                form = ""
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                problem = when (e.message) {
                    "Check the name, Instagram handle or YouTube channel.", "Please sign in again.",
                    "Saved. Reopen this screen to refresh.", "List changed. Reopen it and try again." -> e.message!!
                    else -> "Could not load JUMPFLIX. Try again."
                }
            } finally { busy = false }
        }
    }
    LaunchedEffect(target) { load() }
    fun back() {
        problem = ""
        when {
            busy -> close()
            form.isNotEmpty() -> form = ""
            listId.isNotEmpty() -> listId = ""
            target != page.id -> { data = null; target = page.id }
            else -> close()
        }
    }
    val lists = data?.rows("lists").orEmpty()
    val current = lists.find { it.optString("id") == listId }
    val heading = when {
        form == "profile" -> "Edit public profile"
        form == "create" -> "New list"
        form == "edit" -> "Edit list"
        form == "delete" -> "Delete list?"
        current != null -> current.optString("title")
        target.isEmpty() -> "Community stats"
        media != null -> "Add to a list"
        else -> data?.optString("name") ?: "Profile"
    }
    Dialog(::back, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.widthIn(max = 620.dp).fillMaxWidth(.93f).fillMaxHeight(.9f)
            .background(Background, RoundedCornerShape(20.dp)).padding(20.dp).imePadding()) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                AppAction(if (target == page.id && current == null && form.isEmpty()) "Close" else "Back", tv, action = ::back)
                Text(heading, Modifier.weight(1f), color = Ink, style = MaterialTheme.typography.titleLarge, maxLines = 2)
            }
            if (busy) Text("Syncing…", color = Muted)
            if (problem.isNotEmpty()) Text(problem, color = Ink)
            val info = data
            if (info == null) {
                if (!busy) AppAction("Retry", tv) { load() }
                return@Column
            }
            key(target, form, listId) {
                LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (target.isEmpty()) {
                        item {
                            Metrics(info, "members" to "Members", "ratings" to "Ratings", "reviews" to "Reviews")
                            Text("${info.optInt("movies")} films  ·  ${info.optInt("series")} series  ·  ${info.optInt("episodes")} episodes", color = Muted, modifier = Modifier.padding(top = 12.dp))
                            ActivityBars(info.rows("activity"))
                            Text("Top contributors", color = Ink, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 18.dp))
                        }
                        items(info.rows("leaders")) { row ->
                            AppAction("${row.optString("name")}   ·   ${numbers.format(row.optInt("points"))} XPOP", tv, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                                data = null
                                target = row.getString("id")
                            }
                        }
                        item { Text("Most watched", color = Ink, style = MaterialTheme.typography.titleLarge) }
                        items(info.rows("top")) { row ->
                            val film = catalog[row.optString("id").split(':').getOrNull(1)?.toLongOrNull()]
                            if (film != null) AppAction("${film.title}   ·   ${row.optInt("watchers")} viewers", tv) { select(film) }
                        }
                    } else if (form.isNotEmpty()) {
                        item { CommunityForm(form,info,current,tv,busy,::load) }
                    } else if (current != null) {
                        if (own) item {
                            AppAction("Edit list",tv,enabled = !busy) { form = "edit" }
                        }
                        val titles = current.titles().mapNotNull { catalog[it] }
                        if (titles.isEmpty()) item { Text(if (own) "Choose Lists on a film or series to add it." else "No available titles.", color = Muted) }
                        items(titles) { film ->
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                AppAction(film.title,tv,modifier = Modifier.weight(1f)) { select(film) }
                                if (own) AppAction("Remove",tv,enabled = !busy) {
                                    load(JSONObject().put("action","remove").put("list",listId).put("media",film.id.substringAfter(':').toLong()))
                                }
                            }
                        }
                        if (own) item { AppAction("Delete list",tv,enabled = !busy) { form = "delete" } }
                    } else {
                        if (media == null) {
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    if (!info.isNull("points")) XpopMark(numbers.format(info.optInt("points")), true)
                                    info.optString("credit").takeIf { it.isNotBlank() && it != heading }?.let {
                                        Text("Credited as $it", color = Muted)
                                    }
                                    info.optString("bio").takeIf { it.isNotBlank() }?.let { Text(it, color = Ink) }
                                    val socials = listOfNotNull(
                                        info.optString("instagram").takeIf { it.isNotBlank() }?.let { "Instagram  @$it" },
                                        info.optString("youtube").takeIf { it.isNotBlank() }?.let { "YouTube  " + it.removePrefix("https://www.youtube.com/") }
                                    )
                                    if (socials.isNotEmpty()) Text(socials.joinToString("   ·   "), color = Muted)
                                    Metrics(info, "watched" to "Watched", "ratings" to "Ratings", "reviews" to "Reviews")
                                }
                            }
                            if (own) item { AppAction("Edit profile",tv,enabled = !busy) { form = "profile" } }
                        } else item { Text(page.film?.title.orEmpty(), color = Ink) }
                        item { Text(if (own) "Your lists" else "Public lists", color = Ink,style = MaterialTheme.typography.titleLarge) }
                        if (own) item { AppAction("New list",tv,primary = true,enabled = !busy) { form = "create" } }
                        if (lists.isEmpty()) item { Text("No lists yet.",color = Muted) }
                        items(lists) { list ->
                            val ids = list.titles()
                            val included = media in ids
                            val visibility = if (list.optBoolean("visible")) "Public" else "Private"
                            val prefix = if (media == null) "" else if (included) "✓  " else "+  "
                            AppAction("$prefix${list.optString("title")}  ·  $visibility  ·  ${ids.size}",tv,enabled = !busy) {
                                if (media == null) listId = list.getString("id")
                                else load(JSONObject().put("action",if (included) "remove" else "add").put("list",list.getString("id")).put("media",media))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CommunityForm(action:String, info:JSONObject, list:JSONObject?, tv:Boolean, busy:Boolean, save:(JSONObject)->Unit) {
    var title by remember { mutableStateOf(list?.optString("title").orEmpty()) }
    var visible by remember { mutableStateOf(list?.optBoolean("visible") == true) }
    var bio by remember { mutableStateOf(info.optString("bio")) }
    var instagram by remember { mutableStateOf(info.optString("instagram")) }
    var youtube by remember { mutableStateOf(info.optString("youtube")) }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        when (action) {
            "profile" -> {
                Text("These details appear on your public profile.",color = Muted)
                OutlinedTextField(bio,{ bio = it.take(400) },Modifier.fillMaxWidth(),label = { Text("Bio") },maxLines = 4)
                OutlinedTextField(instagram,{ instagram = it.take(31) },Modifier.fillMaxWidth(),label = { Text("Instagram handle") },singleLine = true)
                OutlinedTextField(youtube,{ youtube = it.take(250) },Modifier.fillMaxWidth(),label = { Text("YouTube channel URL or @handle") },singleLine = true)
            }
            "delete" -> Text("Delete “$title” and all its entries? This cannot be undone.",color = Ink)
            else -> {
                OutlinedTextField(title,{ title = it.take(80) },Modifier.fillMaxWidth(),label = { Text("List name") },singleLine = true)
                AppAction(if (visible) "Public · Make private" else "Private · Make public",tv) { visible = !visible }
            }
        }
        AppAction(if (action == "delete") "Confirm deletion" else "Save",tv,primary = true,
            enabled = !busy && (action == "profile" || title.isNotBlank())) {
            val c = JSONObject().put("action",action)
            if (list != null) c.put("list",list.getString("id"))
            if (action == "profile") c.put("bio",bio).put("instagram",instagram).put("youtube",youtube)
            else if (action != "delete") c.put("title",title.trim()).put("visible",visible)
            save(c)
        }
    }
}

@Composable
private fun Metrics(info: JSONObject, vararg fields: Pair<String, String>) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        fields.forEach { (key, label) ->
            Column(Modifier.weight(1f).background(SurfaceRaised, RoundedCornerShape(12.dp)).padding(10.dp)) {
                Text(info.optInt(key).toString(), color = Ink, style = MaterialTheme.typography.titleLarge)
                Text(label, color = Muted, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun ActivityBars(activity: List<JSONObject>) {
    val peak = activity.maxOfOrNull { it.optInt("active") } ?: return
    if (peak == 0) return
    Text("Daily active viewers  ·  peak $peak", color = Ink, modifier = Modifier.padding(vertical = 8.dp))
    Row(Modifier.fillMaxWidth().height(40.dp), horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.Bottom) {
        activity.forEach {
            val height = it.optInt("active").toFloat() / peak
            Box(Modifier.weight(1f).fillMaxHeight(height).background(Accent, RoundedCornerShape(3.dp)))
        }
    }
}
