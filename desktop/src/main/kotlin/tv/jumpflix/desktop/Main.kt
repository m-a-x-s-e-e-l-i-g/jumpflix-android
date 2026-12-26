// SPDX-License-Identifier: GPL-3.0-only
package tv.jumpflix.desktop

import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import java.awt.Desktop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.io.File
import java.net.URI
import tv.jumpflix.data.CatalogClient
import org.jetbrains.compose.resources.painterResource
import tv.jumpflix.desktop.resources.Res
import tv.jumpflix.desktop.resources.mascot

internal fun cacheDirectory(os: String = System.getProperty("os.name"), home: String = System.getProperty("user.home"),
    environment: Map<String, String> = System.getenv()): File {
    val base = when {
        os.startsWith("Windows") -> environment["LOCALAPPDATA"]?.takeIf { File(it).isAbsolute }?.let(::File) ?: File(home, "AppData/Local")
        os.startsWith("Mac") -> File(home, "Library/Caches")
        else -> environment["XDG_CACHE_HOME"]?.takeIf { File(it).isAbsolute }?.let(::File) ?: File(home, ".cache")
    }
    return File(base, "Jumpflix")
}

internal fun browserUri(url: String): URI {
    val uri = URI(url)
    require(uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null) { "This video link cannot be opened safely." }
    return uri
}

fun main() = application {
    val state = rememberWindowState(width = 1280.dp, height = 800.dp)
    val account = remember { DesktopAccount.configured() }
    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    Window(onCloseRequest = {
        if (!closing) {
            closing = true
            val upload = scope.launch { account.flush() }
            scope.launch {
                withTimeoutOrNull(3000) { upload.join() }
                exitApplication()
            }
        }
    }, title = "JUMPFLIX", state = state,
        icon = painterResource(Res.drawable.mascot)) {
        SideEffect { window.minimumSize = java.awt.Dimension(960, 640) }
        DisposableEffect(window) {
            val titleBar = object : WindowAdapter() {
                override fun windowOpened(event: WindowEvent) { darkWindowsTitleBar(window) }
            }
            window.addWindowListener(titleBar)
            if (window.isDisplayable) darkWindowsTitleBar(window)
            onDispose { window.removeWindowListener(titleBar) }
        }
        val repository = remember {
            CatalogClient(File(cacheDirectory(), "catalog-v1.json"),
                { requireNotNull(Thread.currentThread().contextClassLoader.getResourceAsStream("catalog-seed.json")).bufferedReader().use { it.readText() } },
                "https://www.jumpflix.tv", "Jumpflix-Desktop/0.1.0-alpha31")
        }
        DesktopApp(repository, account, fullscreen = state.placement == WindowPlacement.Fullscreen,
            toggleFullscreen = {
                state.placement = if (state.placement == WindowPlacement.Fullscreen) WindowPlacement.Floating else WindowPlacement.Fullscreen
            }, openUrl = { url ->
                val uri = browserUri(url)
                check(Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) { "No browser is available on this computer." }
                Desktop.getDesktop().browse(uri)
            })
    }
}

