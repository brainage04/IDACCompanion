import java.net.URI
import java.util.jar.Attributes
import java.util.jar.JarOutputStream
import java.util.jar.Manifest
import org.jetbrains.compose.desktop.application.dsl.AotMode
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
}

kotlin {
    jvmToolchain(25)
}

dependencies {
    implementation(project(":shared"))
    implementation(compose.desktop.currentOs)
    implementation(libs.compose.runtime)
    implementation(libs.compose.ui)
    implementation(libs.coroutines.swing)
}

// `-Pidac.aot=none` builds a plain jlink runtime. The default is the AOT cache (JEP 483) that the
// MaiDex setup measured at 0.33 s warm start against 1.04 s for the plain runtime.
val aotMode = providers.gradleProperty("idac.aot").getOrElse("aot")

compose.desktop {
    application {
        mainClass = "com.brainage04.idaccompanion.MainKt"
        // Main.kt sets the X11 window class through reflection so the taskbar matches the .desktop file.
        jvmArgs += "--add-opens=java.desktop/sun.awt.X11=ALL-UNNAMED"
        jvmArgs += "--enable-native-access=ALL-UNNAMED"
        buildTypes.release {
            proguard {
                configurationFiles.from(layout.projectDirectory.file("proguard-rules.pro"))
            }
            aot {
                mode = when (aotMode) {
                    "aot" -> AotMode.AotPrebuild
                    "none" -> AotMode.None
                    else -> error("idac.aot must be aot or none")
                }
            }
        }
        nativeDistributions {
            targetFormats(TargetFormat.AppImage)
            packageName = "IDACCompanion"
            packageVersion = "1.0.0"
            linux {
                iconFile.set(layout.projectDirectory.file("src/main/resources/idac-icon.png"))
                appCategory = "Game"
            }
        }
    }
}

// On NixOS libskiko needs a RUNPATH to find libGL, libX11, fontconfig and libstdc++ (scripts/nixos-patch-skiko.sh).
val onNixos = File("/etc/NIXOS").exists()

fun patchSkikoTask(taskName: String, buildType: String) = tasks.register<Exec>(taskName) {
    val appDirectory = layout.buildDirectory.dir("compose/binaries/$buildType/app/IDACCompanion")
    val script = rootProject.layout.projectDirectory.file("scripts/nixos-patch-skiko.sh")
    enabled = onNixos
    commandLine("bash", script.asFile.path, appDirectory.get().asFile.path)
}

val patchSkikoRelease = patchSkikoTask("patchSkikoForNixosRelease", "main-release")
val patchSkikoMain = patchSkikoTask("patchSkikoForNixos", "main")
// AOT training launches the desktop app; keep it from competing with desktop Compose tests for the X display.
tasks.matching { it.name == "createReleaseAotArchive" }.configureEach { mustRunAfter(":shared:desktopTest") }
tasks.matching { it.name == "createReleaseDistributable" }.configureEach { finalizedBy(patchSkikoRelease) }
tasks.matching { it.name == "createDistributable" }.configureEach { finalizedBy(patchSkikoMain) }

// Java's Linux launcher often crashes at the start when its list of jars is long, so one jar names them all.
// Fixed after Java 25: https://bugs.openjdk.org/browse/JDK-8380085
if (System.getProperty("os.name") == "Linux") {
    tasks.withType<AbstractJPackageTask>().matching { it.targetFormat == TargetFormat.AppImage && it.name.endsWith("DistributableImpl") }.configureEach {
        val launcherConfig = destinationDir.file(packageName.map { "$it/lib/app/$it.cfg" })
        doLast {
            val config = launcherConfig.get().asFile
            val prefix = "app.classpath=\$APPDIR/"
            val (jars, settings) = config.readLines().partition { it.startsWith(prefix) }
            check(jars.isNotEmpty()) { "$config lists no jars" }
            val manifest = Manifest()
            manifest.mainAttributes[Attributes.Name.MANIFEST_VERSION] = "1.0"
            manifest.mainAttributes[Attributes.Name.CLASS_PATH] =
                jars.joinToString(" ") { URI(null, null, it.removePrefix(prefix), null).rawPath }
            JarOutputStream(config.resolveSibling("classpath.jar").outputStream(), manifest).close()
            val section = settings.indexOf("[Application]") + 1
            check(section > 0) { "$config has no [Application] section" }
            config.writeText((settings.take(section) + "${prefix}classpath.jar" + settings.drop(section)).joinToString("\n", postfix = "\n"))
        }
    }
}
