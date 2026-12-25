package com.brainage04.idaccompanion.parity

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.brainage04.idaccompanion.app.LaunchOptions
import com.brainage04.idaccompanion.app.Tab
import com.brainage04.idaccompanion.catalog.Catalog
import com.brainage04.idaccompanion.catalog.EntryKind
import com.brainage04.idaccompanion.platform.FetchResult
import com.brainage04.idaccompanion.platform.Fetcher
import com.brainage04.idaccompanion.resources.Res
import com.brainage04.idaccompanion.ui.AppEnvironment
import com.brainage04.idaccompanion.ui.IdacApp
import kotlin.time.TimeSource
import kotlinx.coroutines.runBlocking

/** One fixed-size, fixed-density, fixed-data screen. The frame excludes native window chrome and system insets. */
class Scene(val name: String, val widthDp: Int, val heightDp: Int, val density: Float, val options: LaunchOptions)

/** Where a platform puts what the harness produces, and where it reads the recorded data from. */
interface ParityPlatform {
    val name: String

    /** Repo-relative path such as `data/const.json`. */
    fun readData(path: String): ByteArray

    /** A directory that holds no `garage.json`. */
    fun freshDataDirectory(scene: String): String
    fun writePng(relativePath: String, width: Int, height: Int, argb: IntArray)
    fun writeText(relativePath: String, text: String)

    /** Runs [block] inside a Compose test whose root is at least [widthPx] by [heightPx] pixels. */
    fun runTest(widthPx: Int, heightPx: Int, density: Float, block: ComposeUiTest.() -> Unit)
}

const val FRAME_TAG = "parity.frame"
private const val SETTLE_MS = 700L
private const val TIMEOUT_MS = 30_000L
private const val ANIMATION_FLUSH_MS = 2_000L

private const val PHONE_WIDTH_DP = 411
private const val PHONE_HEIGHT_DP = 891
private const val PHONE_DENSITY = 2f
private const val WIDE_WIDTH_DP = 1000
private const val WIDE_HEIGHT_DP = 700
private const val WIDE_DENSITY = 1f

fun scenes(firstCarId: Int, firstCourseId: Int): List<Scene> {
    fun phone(name: String, options: LaunchOptions) = Scene(name, PHONE_WIDTH_DP, PHONE_HEIGHT_DP, PHONE_DENSITY, options)
    fun wide(name: String, options: LaunchOptions) = Scene(name, WIDE_WIDTH_DP, WIDE_HEIGHT_DP, WIDE_DENSITY, options)
    val light = LaunchOptions(darkTheme = false)
    val dark = LaunchOptions(darkTheme = true)
    return listOf(
        phone("rankings-phone-light", light.copy(tab = Tab.Rankings)),
        phone("rankings-phone-dark", dark.copy(tab = Tab.Rankings)),
        phone("catalog-phone-light", light.copy(tab = Tab.Catalog)),
        phone("catalog-phone-dark", dark.copy(tab = Tab.Catalog)),
        phone("catalog-search-phone-light", light.copy(tab = Tab.Catalog, catalogQuery = "ae86")),
        phone("catalog-car-phone-light", light.copy(tab = Tab.Catalog, catalogSelect = "car:$firstCarId")),
        phone("catalog-course-phone-dark", dark.copy(tab = Tab.Catalog, catalogSelect = "course:$firstCourseId")),
        phone("garage-phone-light", light.copy(tab = Tab.Garage)),
        phone("garage-phone-dark", dark.copy(tab = Tab.Garage)),
        wide("rankings-wide-light", light.copy(tab = Tab.Rankings)),
        wide("catalog-wide-light", light.copy(tab = Tab.Catalog)),
        wide("catalog-car-wide-dark", dark.copy(tab = Tab.Catalog, catalogSelect = "car:$firstCarId")),
        wide("garage-wide-light", light.copy(tab = Tab.Garage)),
    )
}

/** Serves the recorded SEGA files by URL suffix, as the app's own tests do. Anything else is a 404. */
private class RecordedFetcher(private val files: Map<String, ByteArray>) : Fetcher {
    override suspend fun get(url: String): FetchResult {
        val body = files.entries.firstOrNull { url.endsWith(it.key) }?.value ?: return FetchResult(404, "Not Found".encodeToByteArray())
        return FetchResult(200, body)
    }
}

private val RECORDED = mapOf(
    "/const.json" to "data/const.json",
    "timeTrial/ta_course-12_area-all_car-all.json" to "data/fixtures/ta_course-12_area-all_car-all.json",
    "timetrialEvent/timetrial/ttevent_no-41.json" to "data/fixtures/ttevent_timetrial-41.json",
    "timetrialEvent/point/ttevent_no-16.json" to "data/fixtures/ttevent_point-16.json",
)

@OptIn(ExperimentalTestApi::class)
class ParityHarness(private val platform: ParityPlatform) {
    fun runAll(only: Set<String> = emptySet()) {
        val catalog = Catalog.parse(runBlocking { Res.readBytes("files/catalog.bin") })
        val car = catalog.entries.first { it.kind == EntryKind.Car }
        val course = catalog.entries.first { it.kind == EntryKind.Course }
        val fetcher = RecordedFetcher(RECORDED.mapValues { platform.readData(it.value) })
        val all = scenes(car.id, course.id).filter { only.isEmpty() || it.name in only }
        check(all.isNotEmpty()) { "no scene matches $only" }
        for (scene in all) runScene(scene, fetcher)
    }

    private fun runScene(scene: Scene, fetcher: Fetcher) {
        val environment = AppEnvironment(platform.freshDataDirectory(scene.name), scene.options, fetcher = fetcher)
        val widthPx = (scene.widthDp * scene.density).toInt()
        val heightPx = (scene.heightDp * scene.density).toInt()
        platform.runTest(widthPx, heightPx, scene.density) {
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(scene.density, 1f)) {
                    Box(
                        Modifier.requiredSize(scene.widthDp.dp, scene.heightDp.dp)
                            .consumeWindowInsets(WindowInsets.safeDrawing)
                            .testTag(FRAME_TAG),
                    ) { IdacApp(environment) }
                }
            }
            settle()
            mainClock.advanceTimeBy(ANIMATION_FLUSH_MS)
            waitForIdle()
            val frame = onNodeWithTag(FRAME_TAG, useUnmergedTree = true)
            val image = frame.captureToImage().toPixelMap()
            platform.writePng("${platform.name}/${scene.name}.png", image.width, image.height, image.buffer)
            val root = frame.fetchSemanticsNode()
            platform.writeText("${platform.name}/${scene.name}.json", semanticsJson(scene, root, image.width, image.height))
        }
    }

    /** Waits until the semantics tree holds a tab and has not changed for [SETTLE_MS] of wall time. */
    private fun ComposeUiTest.settle() {
        val start = TimeSource.Monotonic.markNow()
        var last = ""
        var stableSince = start
        while (true) {
            waitForIdle()
            val print = runCatching { fingerprint(onNodeWithTag(FRAME_TAG, useUnmergedTree = true).fetchSemanticsNode()) }.getOrDefault("")
            val now = TimeSource.Monotonic.markNow()
            if (print != last) {
                last = print
                stableSince = now
            }
            if (".tab." in print && (now - stableSince).inWholeMilliseconds >= SETTLE_MS) return
            check((now - start).inWholeMilliseconds < TIMEOUT_MS) { "scene never settled" }
            mainClock.advanceTimeBy(FRAME_MS)
            // Real time must pass for the IO dispatchers behind Res.readBytes and the recorded fetcher.
            runBlocking { kotlinx.coroutines.delay(FRAME_MS) }
        }
    }

    private fun fingerprint(root: SemanticsNode): String = buildString {
        walk(root, root.boundsInRoot.topLeft) { n, o -> append(describe(n, o)).append('\n') }
    }
}

private const val FRAME_MS = 16L

private fun walk(node: SemanticsNode, origin: Offset, visit: (SemanticsNode, Offset) -> Unit) {
    visit(node, origin)
    for (child in node.children) walk(child, origin, visit)
}

private fun jsonString(value: String) = buildString {
    append('"')
    for (c in value) when {
        c == '"' -> append("\\\"")
        c == '\\' -> append("\\\\")
        c == '\n' -> append("\\n")
        c < ' ' -> append("\\u").append(c.code.toString(16).padStart(4, '0'))
        else -> append(c)
    }
    append('"')
}

/** One JSON object per node that carries a tag, text, role or content description, with bounds relative to the frame in pixels. */
private fun describe(node: SemanticsNode, origin: Offset): String {
    val config = node.config
    val tag = config.getOrNull(SemanticsProperties.TestTag)
    val text = config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }
    val description = config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString("|")
    val role = config.getOrNull(SemanticsProperties.Role)?.toString()
    if (tag == null && text == null && description == null && role == null) return ""
    val b = node.boundsInRoot
    return buildString {
        append("{\"tag\":").append(tag?.let(::jsonString) ?: "null")
        append(",\"text\":").append(text?.let(::jsonString) ?: "null")
        append(",\"desc\":").append(description?.let(::jsonString) ?: "null")
        append(",\"role\":").append(role?.let(::jsonString) ?: "null")
        append(",\"l\":").append(b.left - origin.x)
        append(",\"t\":").append(b.top - origin.y)
        append(",\"r\":").append(b.right - origin.x)
        append(",\"b\":").append(b.bottom - origin.y)
        append('}')
    }
}

private fun semanticsJson(scene: Scene, root: SemanticsNode, widthPx: Int, heightPx: Int): String {
    val nodes = ArrayList<String>()
    walk(root, root.boundsInRoot.topLeft) { n, o -> describe(n, o).takeIf { it.isNotEmpty() }?.let(nodes::add) }
    return buildString {
        append("{\"scene\":").append(jsonString(scene.name))
        append(",\"widthPx\":").append(widthPx).append(",\"heightPx\":").append(heightPx)
        append(",\"density\":").append(scene.density)
        append(",\"nodes\":[\n").append(nodes.joinToString(",\n")).append("\n]}\n")
    }
}
