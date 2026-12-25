package com.brainage04.idaccompanion.parity

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith

/** `adb shell am instrument -w -e class ...ParityTest` renders every scene into the app's external files dir `parity/`. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ParityTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val out = File(checkNotNull(instrumentation.targetContext.getExternalFilesDir(null)), "parity")

    private val platform = object : ParityPlatform {
        override val name = "android"

        override fun readData(path: String) = instrumentation.context.assets.open(path.removePrefix("data/")).use { it.readBytes() }

        override fun freshDataDirectory(scene: String) = File(instrumentation.targetContext.cacheDir, "parity-data/$scene").also { it.deleteRecursively() }.path

        override fun writePng(relativePath: String, width: Int, height: Int, argb: IntArray) {
            val bitmap = Bitmap.createBitmap(argb, width, height, Bitmap.Config.ARGB_8888)
            val file = File(out, relativePath).also { it.parentFile!!.mkdirs() }
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) { "PNG encode failed" } }
        }

        override fun writeText(relativePath: String, text: String) {
            File(out, relativePath).also { it.parentFile!!.mkdirs() }.writeText(text)
        }

        override fun runTest(widthPx: Int, heightPx: Int, density: Float, block: ComposeUiTest.() -> Unit) = runComposeUiTest(block = block)
    }

    @Test
    fun renderEveryScene() {
        out.deleteRecursively()
        val only = InstrumentationRegistry.getArguments().getString("scenes").orEmpty().split(',').filter { it.isNotBlank() }.toSet()
        ParityHarness(platform).runAll(only)
        platform.writeText("android/meta.json", """{"platform":"android","os":"Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})","device":"${Build.MODEL}","abi":"${Build.SUPPORTED_ABIS.first()}"}""")
    }
}
