// SPDX-License-Identifier: GPL-3.0-only
package tv.jumpflix.desktop

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.*
import tv.jumpflix.data.Autoplay

internal class DesktopAutoplay(private val directory: File = File(System.getProperty("user.home"), ".jumpflix")) {
    private val file = File(directory, "autoplay-seconds")

    fun read(): Autoplay = runCatching {
        Autoplay.fromSeconds(file.readText().trim().toIntOrNull())
    }.getOrDefault(Autoplay.Default)

    fun save(option: Autoplay): Boolean = runCatching {
        directory.mkdirs()
        val tmp = File.createTempFile("autoplay-", ".tmp", directory)
        try {
            tmp.writeText(option.seconds.toString())
            Files.move(tmp.toPath(), file.toPath(), REPLACE_EXISTING, ATOMIC_MOVE)
        } finally {
            tmp.delete()
        }
    }.isSuccess
}
