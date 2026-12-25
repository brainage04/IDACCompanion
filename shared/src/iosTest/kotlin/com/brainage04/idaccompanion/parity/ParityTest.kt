package com.brainage04.idaccompanion.parity

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.test.runSkikoComposeUiTest
import kotlin.test.Test
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.writeToFile
import platform.posix.memcpy

private const val BYTES_PER_PIXEL = 4

/**
 * Runs through `./gradlew :shared:iosSimulatorArm64Test` on a Mac. The Gradle task passes the repo root and the output directory as
 * `IDAC_PARITY_ROOT` and `IDAC_PARITY_OUT` (simctl hands `SIMCTL_CHILD_` variables to the simulator process without the prefix).
 */
@OptIn(ExperimentalTestApi::class, ExperimentalForeignApi::class, BetaInteropApi::class)
class ParityTest {
    private fun env(name: String) = checkNotNull(NSProcessInfo.processInfo.environment[name] as String?) { "$name is not set" }

    private val root = env("IDAC_PARITY_ROOT")
    private val out = env("IDAC_PARITY_OUT")

    private fun write(relativePath: String, data: NSData) {
        val file = "$out/$relativePath"
        check(NSFileManager.defaultManager.createDirectoryAtPath(file.substringBeforeLast('/'), true, null, null)) { "cannot create dir for $file" }
        check(data.writeToFile(file, true)) { "cannot write $file" }
    }

    private fun ByteArray.toNSData(): NSData = usePinned { NSData.create(bytes = it.addressOf(0), length = size.toULong()) }

    private val platform = object : ParityPlatform {
        override val name = "ios"

        override fun readData(path: String): ByteArray {
            val data = checkNotNull(NSData.dataWithContentsOfFile("$root/$path")) { "missing $root/$path" }
            return ByteArray(data.length.toInt()).also { bytes -> bytes.usePinned { memcpy(it.addressOf(0), data.bytes, data.length) } }
        }

        override fun freshDataDirectory(scene: String): String {
            val dir = "$out/ios-data/$scene"
            NSFileManager.defaultManager.removeItemAtPath(dir, null)
            return dir
        }

        override fun writePng(relativePath: String, width: Int, height: Int, argb: IntArray) {
            val bytes = ByteArray(width * height * BYTES_PER_PIXEL)
            for (i in argb.indices) {
                val p = argb[i]
                bytes[i * 4] = p.toByte()
                bytes[i * 4 + 1] = (p shr 8).toByte()
                bytes[i * 4 + 2] = (p shr 16).toByte()
                bytes[i * 4 + 3] = (p shr 24).toByte()
            }
            val bitmap = Bitmap()
            check(bitmap.installPixels(ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.UNPREMUL), bytes, width * BYTES_PER_PIXEL)) { "installPixels failed" }
            val png = checkNotNull(Image.makeFromBitmap(bitmap).encodeToData(EncodedImageFormat.PNG)) { "PNG encode failed" }
            write(relativePath, png.bytes.toNSData())
        }

        override fun writeText(relativePath: String, text: String) {
            write(relativePath, text.encodeToByteArray().toNSData())
        }

        override fun runTest(widthPx: Int, heightPx: Int, density: Float, block: ComposeUiTest.() -> Unit) =
            runSkikoComposeUiTest(Size(widthPx.toFloat(), heightPx.toFloat())) { block() }
    }

    @Test
    fun renderEveryScene() {
        ParityHarness(platform).runAll()
        platform.writeText("ios/meta.json", """{"platform":"ios","os":"${NSProcessInfo.processInfo.operatingSystemVersionString}"}""")
    }
}
