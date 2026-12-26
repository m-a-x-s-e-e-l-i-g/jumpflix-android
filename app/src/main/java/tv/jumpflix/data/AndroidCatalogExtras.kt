// SPDX-License-Identifier: GPL-3.0-only
package tv.jumpflix.data

import android.content.Context
import java.io.File
import org.json.JSONObject
import tv.jumpflix.BuildConfig

private fun config(context: Context) = JSONObject(context.assets.open("auth-config.json").bufferedReader().use { it.readText() })

fun ReviewRepository(context: Context) = config(context).let {
    ReviewRepository(it.getString("url"), it.getString("publishableKey"))
}

fun MusicSearchRepository(context: Context) = config(context).let {
    MusicSearchRepository(File(context.filesDir, "music-search-v1.json"), it.getString("url"), it.getString("publishableKey"))
}

fun PersonRepository(context: Context) = config(context).let {
    PersonRepository(File(context.cacheDir, "people"), it.getString("url"), it.getString("publishableKey"))
}

fun VideoCreditsRepository(context: Context) = config(context).let {
    VideoCreditsRepository(File(context.cacheDir, "video-credits"), BuildConfig.CATALOG_BASE_URL,
        it.getString("url"), it.getString("publishableKey"), userAgent = "Jumpflix-Android/${BuildConfig.VERSION_NAME}")
}
