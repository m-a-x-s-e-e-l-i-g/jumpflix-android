// SPDX-License-Identifier: GPL-3.0-only
package tv.jumpflix.data

import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient

internal val publicCatalogClient = OkHttpClient.Builder()
    .connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(15, TimeUnit.SECONDS)
    .callTimeout(25, TimeUnit.SECONDS)
    .build()
