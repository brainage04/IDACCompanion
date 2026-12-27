plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
}

kotlin {
    androidLibrary {
        namespace = "com.brainage04.idaccompanion.shared"
        compileSdk {
            val api = providers.gradleProperty("idac.compileSdk").map(String::toInt).getOrElse(37)
            version = release(api) { if (api == 37) minorApiLevel = 1 }
        }
        minSdk = 26
        androidResources { enable = true }
    }
    iosArm64()
    iosSimulatorArm64()
    jvm("desktop") {
        testRuns["test"].executionTask.configure { useJUnitPlatform() }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.material3)
            implementation(libs.compose.ui)
            implementation(libs.compose.backhandler)
            implementation(libs.compose.animation.core)
            implementation(libs.compose.resources)
            implementation(libs.coroutines.core)
            implementation(libs.serialization.json)
            implementation(libs.compose.icons.core)
        }
        getByName("androidMain").dependencies {
            implementation("com.google.mlkit:text-recognition-japanese:16.0.1")
            implementation("com.google.mlkit:text-recognition:16.0.1")
            implementation("androidx.exifinterface:exifinterface:1.4.1")
            implementation(libs.coroutines.play.services)
        }
    getByName("desktopMain").dependencies {
        implementation("org.bytedeco:tesseract-platform:5.5.3-1.5.14")
        implementation("com.drewnoakes:metadata-extractor:2.19.0")
    }
        // One JVM implementation of the platform actuals, compiled into both targets.
        getByName("androidMain").kotlin.srcDir("src/jvmShared/kotlin")
        getByName("desktopMain").kotlin.srcDir("src/jvmShared/kotlin")
        // Linux hosts skip the iOS targets (kotlin.native.ignoreDisabledTargets), so the source set only exists on a Mac.
        matching { it.name == "iosTest" }.configureEach {
            kotlin.srcDir("../parity/common")
            dependencies {
                implementation(libs.kotlin.test)
                implementation(libs.compose.ui.test)
            }
        }
        getByName("desktopTest").kotlin.srcDir("../parity/common")
        getByName("desktopTest").dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.coroutines.test)
            implementation(libs.compose.ui.test)
            implementation(compose.desktop.currentOs)
        }
    }
}

compose.resources {
    packageOfResClass = "com.brainage04.idaccompanion.resources"
    generateResClass = always
    publicResClass = true // the parity check reads the catalog from the Android app's tests
}

tasks.withType<Test>().configureEach {
    systemProperty("idac.repoRoot", rootProject.projectDir.absolutePath)
}

tasks.named<Test>("desktopTest") {
    filter.excludeTestsMatching("*ParityTest")
}

// Renders every parity scene on this machine's JVM and writes PNGs plus semantics JSON into `-Pparity.out=DIR` (see parity/README.md).
val parityDesktop by tasks.registering(Test::class) {
    val tests = kotlin.targets.getByName("desktop").compilations.getByName("test")
    classpath = tests.runtimeDependencyFiles!! + tests.output.allOutputs
    testClassesDirs = tests.output.classesDirs
    useJUnitPlatform()
    filter.includeTestsMatching("*ParityTest")
    systemProperty("idac.repoRoot", rootProject.projectDir.absolutePath)
    systemProperty("idac.parity.out", providers.gradleProperty("parity.out").orElse(layout.buildDirectory.dir("parity").map { it.asFile.path }).get())
    systemProperty("idac.parity.platform", providers.gradleProperty("parity.platform").orElse("desktop").get())
    providers.gradleProperty("parity.scenes").orNull?.let { systemProperty("idac.parity.scenes", it) }
    outputs.upToDateWhen { false }
    testLogging { events("passed", "failed"); showStandardStreams = true }
}

// Parity scenes on the iOS simulator (macOS host only). simctl hands SIMCTL_CHILD_ variables to the simulator process without the prefix.
tasks.withType<org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeSimulatorTest>().configureEach {
    environment("SIMCTL_CHILD_IDAC_PARITY_ROOT", rootProject.projectDir.absolutePath)
    environment("SIMCTL_CHILD_IDAC_PARITY_OUT", providers.gradleProperty("parity.out").orElse(layout.buildDirectory.dir("parity").map { it.asFile.path }).get())
    outputs.upToDateWhen { false }
}
