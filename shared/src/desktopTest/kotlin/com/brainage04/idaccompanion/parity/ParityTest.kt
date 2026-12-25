package com.brainage04.idaccompanion.parity

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runDesktopComposeUiTest
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test

/** Runs through `./gradlew :shared:parityDesktop`; the plain `desktopTest` task skips it. */
@OptIn(ExperimentalTestApi::class)
class ParityTest {
    private val out = File(checkNotNull(System.getProperty("idac.parity.out")) { "run :shared:parityDesktop" })
    private val repoRoot = File(checkNotNull(System.getProperty("idac.repoRoot")))

    private val platform = object : ParityPlatform {
        override val name = checkNotNull(System.getProperty("idac.parity.platform"))

        override fun readData(path: String) = File(repoRoot, path).readBytes()

        override fun freshDataDirectory(scene: String) = File(out, "$name-data/$scene").also { it.deleteRecursively() }.path

        override fun writePng(relativePath: String, width: Int, height: Int, argb: IntArray) {
            val image = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
            image.setRGB(0, 0, width, height, argb, 0, width)
            val file = File(out, relativePath).also { it.parentFile.mkdirs() }
            check(ImageIO.write(image, "png", file)) { "no PNG writer" }
        }

        override fun writeText(relativePath: String, text: String) {
            File(out, relativePath).also { it.parentFile.mkdirs() }.writeText(text)
        }

        override fun runTest(widthPx: Int, heightPx: Int, density: Float, block: ComposeUiTest.() -> Unit) =
            runDesktopComposeUiTest(widthPx, heightPx) { block() }
    }

    @Test
    fun renderEveryScene() {
        val only = System.getProperty("idac.parity.scenes").orEmpty().split(',').filter { it.isNotBlank() }.toSet()
        ParityHarness(platform).runAll(only)
        platform.writeText(
            "${platform.name}/meta.json",
            """{"platform":"${platform.name}","os":"${System.getProperty("os.name")} ${System.getProperty("os.version")}","arch":"${System.getProperty("os.arch")}","java":"${System.getProperty("java.version")}"}""",
        )
    }
}
