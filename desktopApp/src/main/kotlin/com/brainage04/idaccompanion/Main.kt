package com.brainage04.idaccompanion

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.res.loadImageBitmap
import androidx.compose.ui.res.useResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.brainage04.idaccompanion.app.AppController
import com.brainage04.idaccompanion.app.LaunchOptions
import com.brainage04.idaccompanion.app.Tab
import com.brainage04.idaccompanion.app.Zoom
import com.brainage04.idaccompanion.domain.DisplayLanguage
import com.brainage04.idaccompanion.catalog.CatalogFilter
import com.brainage04.idaccompanion.ui.AppEnvironment
import com.brainage04.idaccompanion.ui.IdacApp
import java.awt.Toolkit
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.system.exitProcess

private const val ICON_RESOURCE = "idac-icon.png"
private const val X11_TOOLKIT = "sun.awt.X11.XToolkit"

/** The window class the X11 taskbar and `StartupWMClass` in the .desktop file match on. */
private const val WINDOW_CLASS = "IDACCompanion"
private const val TRAINING_RUN_PROPERTY = "compose.aot.training-run"
private const val DEFAULT_WIDTH = 1100
private const val DEFAULT_HEIGHT = 760
private const val TRAINING_STEP_MS = 300L
private const val TRAINING_NETWORK_WAIT_MS = 1500L

private const val USAGE = """Usage: IDACCompanion [options]
  --data-dir DIR      folder for garage.json (default: ${'$'}XDG_DATA_HOME/idac-companion)
  --window WxH        window size in dp (default ${DEFAULT_WIDTH}x$DEFAULT_HEIGHT)
  --tab NAME          Rankings, Catalog, Garage or Crew
  --theme dark|light  override the system theme
  --query TEXT        catalog search text
  --select KIND:ID    open a catalog entry, for example car:0 or course:12
  --events            start the rankings on the Events mode
  --course ID         rankings course id
  --car ID            rankings car id
  --class DH|AR|HC    rankings class
  --language both|en|ja  game text language for this run
  --zoom FACTOR       interface zoom for this run, 0.75 to 2"""

private class Args(val options: LaunchOptions, val dataDir: File, val width: Int, val height: Int)

private fun parse(args: Array<String>): Args {
    val values = HashMap<String, String>()
    val flags = HashSet<String>()
    var i = 0
    while (i < args.size) {
        val key = args[i]
        when {
            key == "--help" -> {
                println(USAGE)
                exitProcess(0)
            }
            key == "--events" -> flags += key
            key.startsWith("--") && i + 1 < args.size -> values[key] = args[++i]
            else -> fail("unknown or incomplete argument '$key'")
        }
        i++
    }
    val unknown = values.keys - setOf("--data-dir", "--window", "--tab", "--theme", "--query", "--select", "--course", "--car", "--class", "--language", "--zoom")
    if (unknown.isNotEmpty()) fail("unknown argument '${unknown.first()}'")
    val (width, height) = values["--window"]?.split('x')?.map { it.toIntOrNull() ?: fail("bad --window") }?.takeIf { it.size == 2 }
        ?: listOf(DEFAULT_WIDTH, DEFAULT_HEIGHT)
    val options = LaunchOptions(
        tab = values["--tab"]?.let { name -> Tab.entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: fail("unknown tab '$name'") },
        darkTheme = values["--theme"]?.let { theme ->
            when (theme) {
                "dark" -> true
                "light" -> false
                else -> fail("--theme must be dark or light")
            }
        },
        catalogQuery = values["--query"],
        catalogSelect = values["--select"],
        rankingsEvents = "--events" in flags,
        rankingsCourseId = values["--course"]?.toIntOrNull(),
        rankingsCarId = values["--car"]?.toIntOrNull(),
        rankingsClass = values["--class"],
        language = values["--language"]?.let { name ->
            when (name) {
                "both" -> DisplayLanguage.Both
                "en" -> DisplayLanguage.English
                "ja" -> DisplayLanguage.Japanese
                else -> fail("--language must be both, en or ja")
            }
        },
        zoom = values["--zoom"]?.let { (it.toFloatOrNull() ?: fail("bad --zoom")).also { zoom -> if (zoom !in Zoom.MIN..Zoom.MAX) fail("--zoom must be ${Zoom.MIN} to ${Zoom.MAX}") } },
    )
    val training = System.getProperty(TRAINING_RUN_PROPERTY).toBoolean()
    val dataDir = when {
        training -> Files.createTempDirectory("idac-training").toFile()
        values["--data-dir"] != null -> File(values.getValue("--data-dir"))
        else -> defaultDataDir()
    }
    return Args(options, dataDir, width, height)
}

private fun fail(message: String): Nothing {
    System.err.println("IDACCompanion: $message\n$USAGE")
    exitProcess(2)
}

private fun defaultDataDir(): File {
    val base = System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() } ?: "${System.getProperty("user.home")}/.local/share"
    return File(base, "idac-companion")
}

/** Without a class AWT names the window after the main class, so the taskbar cannot match the .desktop entry and its icon. */
private fun setLinuxWindowClass() {
    val toolkit = Toolkit.getDefaultToolkit()
    if (toolkit.javaClass.name != X11_TOOLKIT) return
    val field = toolkit.javaClass.getDeclaredField("awtAppClassName")
    field.isAccessible = true
    field.set(toolkit, WINDOW_CLASS)
}

fun main(args: Array<String>) {
    val parsed = parse(args)
    setLinuxWindowClass()
    val training = System.getProperty(TRAINING_RUN_PROPERTY).toBoolean()
    application {
        val scope = rememberCoroutineScope()
        val icon = remember { BitmapPainter(useResource(ICON_RESOURCE, ::loadImageBitmap)) }
        Window(
            onCloseRequest = ::exitApplication,
            title = "IDAC Companion",
            icon = icon,
            state = rememberWindowState(position = WindowPosition(Alignment.Center), size = DpSize(parsed.width.dp, parsed.height.dp)),
        ) {
            val photoPicker = remember(window) { DesktopPhotoPicker(window) }
            IdacApp(
                environment = AppEnvironment(parsed.dataDir.path, parsed.options, zoomEnabled = true, photoPicker = photoPicker),
                onController = { app -> if (training) scope.launch { trainingRun(app); exitApplication() } },
            )
        }
    }
}

/** Exercises every screen once so the AOT cache records the classes a normal session loads. */
private suspend fun trainingRun(app: AppController) {
    delay(TRAINING_NETWORK_WAIT_MS)
    app.tab = Tab.Catalog
    delay(TRAINING_STEP_MS)
    app.catalogScreen.filter = CatalogFilter(text = "ae86")
    delay(TRAINING_STEP_MS)
    app.catalogScreen.results.firstOrNull()?.let { app.catalogScreen.selected = it }
    delay(TRAINING_STEP_MS)
    app.tab = Tab.Garage
    delay(TRAINING_STEP_MS)
    app.tab = Tab.Rankings
    delay(TRAINING_STEP_MS)
}
