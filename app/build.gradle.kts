import java.net.URI
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("org.jetbrains.kotlin.plugin.parcelize")
    id("io.github.takahirom.roborazzi")
}

val ksPath: String? = System.getenv("BW_KEYSTORE")

/**
 * PDFium from the chromium/<version> tag of pdfium-binaries. The archives are pinned by SHA-256, so a
 * changed or replaced download fails the build instead of reaching the APK.
 */
abstract class FetchPdfium : DefaultTask() {
    @get:Input abstract val version: Property<String>
    @get:Input abstract val checksums: MapProperty<String, String>
    @get:OutputDirectory abstract val outputDir: DirectoryProperty
    @get:Inject abstract val archives: ArchiveOperations
    @get:Inject abstract val files: FileSystemOperations

    @TaskAction
    fun fetch() {
        val root = outputDir.get().asFile
        for ((abi, sum) in checksums.get()) {
            val dir = File(root, abi)
            val stamp = File(dir, ".sha256")
            if (stamp.isFile && stamp.readText() == sum) continue
            dir.deleteRecursively()
            dir.mkdirs()
            val url = "https://github.com/bblanchon/pdfium-binaries/releases/download/chromium/${version.get()}/pdfium-android-$abi.tgz"
            val bytes = URI(url).toURL().openStream().use { it.readBytes() }
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            check(digest == sum) { "PDFium $abi: checksum $digest does not match $sum" }
            val tgz = File(root, "pdfium-$abi.tgz").apply { writeBytes(bytes) }
            files.copy { from(archives.tarTree(archives.gzip(tgz))); into(dir) }
            tgz.delete()
            stamp.writeText(sum)
        }
    }
}

val pdfiumDir = layout.buildDirectory.dir("pdfium")
val fetchPdfium = tasks.register<FetchPdfium>("fetchPdfium") {
    version = "8206"
    checksums = mapOf(
        "arm64" to "d8112248d71d55a8a6d95377ae3fb9a683fdc795f29577d41c11fc6d9646ff9f",
        "arm" to "eaa5d74d15dd9f23c9b3cff1e143bfb4b408b89dde93e7287d962dd02a83dbe8",
        "x64" to "19d6d72a623590912d43ffddbdc07fc34904d91932c143f2b7829b182a2b9ce0",
    )
    outputDir = pdfiumDir
}
tasks.matching { it.name.startsWith("configureCMake") || it.name.startsWith("buildCMake") }.configureEach {
    dependsOn(fetchPdfium)
}

/** One text file with every licence Biblowl ships, shown under Settings › About › Licences. */
abstract class Notices : DefaultTask() {
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val texts: ConfigurableFileCollection
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun write() {
        val out = StringBuilder()
        // The list first, Biblowl's own licence last, everything else by name in between.
        val order = texts.files.sortedBy { if (it.name == "NOTICES.txt") "0" else if (it.name == "LICENSE" && it.parentFile.name != "pdfium") "2" else "1" + it.path }
        for (f in order) {
            val title = when {
                f.name == "NOTICES.txt" -> null
                f.name == "LICENSE" && f.parentFile.name != "pdfium" -> "Biblowl: GNU General Public License 3"
                f.parentFile.name == "licenses" -> f.nameWithoutExtension
                else -> f.parentFile.name + "/" + f.nameWithoutExtension
            }
            if (title != null) out.append("\n\n==== ").append(title).append(" ====\n\n")
            out.append(f.readText().trim())
        }
        File(outputDir.get().asFile, "third_party_notices.txt").writeText(out.append('\n').toString())
    }
}

val notices = tasks.register<Notices>("notices") {
    texts.from(fileTree(rootProject.file("docs/licenses")), rootProject.file("app/src/main/cpp/djvulibre/COPYING"), rootProject.file("LICENSE"))
}

androidComponents {
    onVariants { variant -> variant.sources.assets?.addGeneratedSourceDirectory(notices, Notices::outputDir) }
}

android {
    lint {
        // A SARIF copy of the report feeds GitHub code scanning.
        sarifReport = true
    }
    namespace = "dev.mainstein.biblowl"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "dev.mainstein.biblowl"
        minSdk = 26
        targetSdk = 36
        // versionCode = major * 10000 + minor * 100 + patch; CI checks that the two agree.
        versionCode = 10100
        versionName = "1.1.0"
        System.getenv("BW_VERSION_SUFFIX")?.let { versionNameSuffix = it }
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
        externalNativeBuild {
            cmake { arguments += listOf("-DANDROID_STL=c++_static", "-DPDFIUM_DIR=${pdfiumDir.get().asFile.absolutePath}") }
        }
    }

    externalNativeBuild {
        cmake { path = file("src/main/cpp/CMakeLists.txt") }
    }

    signingConfigs {
        if (ksPath != null) {
            create("release") {
                storeFile = file(ksPath)
                storePassword = System.getenv("BW_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("BW_KEY_ALIAS")
                keyPassword = System.getenv("BW_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Google sign-in only works with the release key, but forks still get an installable APK.
            signingConfig = signingConfigs.getByName(if (ksPath != null) "release" else "debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    buildFeatures { compose = true; buildConfig = true; aidl = true }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.maxHeapSize = "2g"
            // -PfuzzIterations=N runs the converter fuzz tests longer; -PfuzzSeconds=N runs Jazzer for N seconds.
            it.systemProperty("fuzz.iterations", providers.gradleProperty("fuzzIterations").getOrElse("0"))
            it.systemProperty("fuzz.seconds", providers.gradleProperty("fuzzSeconds").getOrElse("0"))
            it.systemProperty("fuzz.dir", layout.buildDirectory.dir("fuzz").get().asFile.path)
            // -Pmonkey=SEED lets MonkeyTest tap around at random; without it it is skipped.
            it.systemProperty("monkey.seed", providers.gradleProperty("monkey").getOrElse("0"))
            // -PreaderDump=DIR writes converted book pages for the browser check in .github/scripts/reader-check.js.
            it.systemProperty("reader.dump", providers.gradleProperty("readerDump").getOrElse(""))
        }
    }
    dependenciesInfo { includeInApk = false; includeInBundle = false }
    packaging {
        resources.excludes += listOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/DEPENDENCIES", "/META-INF/LICENSE*", "/META-INF/NOTICE*")
    }
}

dependencies {
    val readium = "3.4.0"
    implementation("org.readium.kotlin-toolkit:readium-shared:$readium")
    implementation("org.readium.kotlin-toolkit:readium-streamer:$readium")
    implementation("org.readium.kotlin-toolkit:readium-navigator:$readium")
    implementation("org.readium.kotlin-toolkit:readium-navigator-media-tts:$readium")
    implementation("org.readium.kotlin-toolkit:readium-opds:$readium")

    val bom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(bom)
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.appcompat:appcompat:1.8.0")
    implementation("androidx.fragment:fragment-ktx:1.9.2")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    implementation("androidx.window:window:1.5.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("io.coil-kt.coil3:coil-compose:3.3.0")
    implementation("com.google.android.gms:play-services-auth:22.0.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("org.jsoup:jsoup:1.24.1")
    implementation("com.github.junrar:junrar:7.5.5")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")

    testImplementation("junit:junit:4.13.2")
    testImplementation("com.code-intelligence:jazzer-api:0.30.0")
    testImplementation("com.code-intelligence:jazzer:0.30.0")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.test.ext:junit:1.3.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.81.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.81.0")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
