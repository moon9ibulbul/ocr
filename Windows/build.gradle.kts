import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import org.gradle.api.file.RelativePath

plugins {
    kotlin("jvm") version "1.9.24"
    id("org.jetbrains.compose") version "1.6.11"
    kotlin("plugin.serialization") version "1.9.24"
}

group = "com.astral.ocr"
version = "1.1.7"

val kiwiVersion = "0.25.0"
val kiwiOsName = System.getProperty("os.name").lowercase()
val kiwiOsArch = System.getProperty("os.arch").lowercase()
val kiwiClassifier = when {
    kiwiOsName.contains("win") -> "win-x64"
    kiwiOsName.contains("mac") -> if (kiwiOsArch.contains("aarch64") || kiwiOsArch.contains("arm")) "mac-arm64" else "mac-x86_64"
    else -> if (kiwiOsArch.contains("aarch64") || kiwiOsArch.contains("arm")) "lnx-aarch64" else "lnx-x86-64"
}
val kiwiJarFile = layout.projectDirectory.file("libs/kiwi-java-v$kiwiVersion-$kiwiClassifier.jar").asFile
val kiwiModelArchive = layout.buildDirectory.file("kiwi-cache/kiwi_model_v${kiwiVersion}_base.tgz")
val kiwiResourcesDir = layout.buildDirectory.dir("generated/kiwiResources")

fun downloadKiwiArtifactIfMissing(url: String, destination: File) {
    if (destination.exists() && destination.length() > 0L) return
    destination.parentFile?.mkdirs()
    val tempFile = File(destination.parentFile, "${destination.name}.tmp")
    var currentUrl = url
    var redirects = 0
    while (redirects < 10) {
        val connection = URI(currentUrl).toURL().openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = true
        connection.connectTimeout = 30_000
        connection.readTimeout = 120_000
        connection.setRequestProperty("User-Agent", "AstralOCR-Gradle")
        val status = connection.responseCode
        if (status in listOf(301, 302, 303, 307, 308)) {
            val location = connection.getHeaderField("Location")
                ?: error("Redirect without Location header for $currentUrl")
            connection.disconnect()
            currentUrl = URI(currentUrl).resolve(location).toString()
            redirects++
            continue
        }
        if (status !in 200..299) {
            connection.disconnect()
            error("Failed to download $currentUrl (HTTP $status)")
        }
        connection.inputStream.use { input ->
            tempFile.outputStream().use { output ->
                input.copyTo(output)
            }
        }
        connection.disconnect()
        break
    }
    if (tempFile.exists()) {
        if (!tempFile.renameTo(destination)) {
            tempFile.copyTo(destination, overwrite = true)
            tempFile.delete()
        }
    }
}

downloadKiwiArtifactIfMissing(
    "https://github.com/bab2min/Kiwi/releases/download/v$kiwiVersion/kiwi-java-v$kiwiVersion-$kiwiClassifier.jar",
    kiwiJarFile
)

val downloadKiwiModel by tasks.registering {
    val archiveFileProvider = kiwiModelArchive
    val outputDirProvider = kiwiResourcesDir
    outputs.dir(outputDirProvider)
    doLast {
        val archiveFile = archiveFileProvider.get().asFile
        val modelDir = outputDirProvider.get().asFile.resolve("kiwi_model")
        if (modelDir.exists() && modelDir.listFiles()?.isNotEmpty() == true) {
            return@doLast
        }
        downloadKiwiArtifactIfMissing(
            "https://github.com/bab2min/Kiwi/releases/download/v$kiwiVersion/kiwi_model_v${kiwiVersion}_base.tgz",
            archiveFile
        )
        modelDir.mkdirs()
        copy {
            from(tarTree(resources.gzip(archiveFile))) {
                include("**/*")
                eachFile {
                    relativePath = RelativePath(true, name)
                }
                includeEmptyDirs = false
            }
            into(modelDir)
        }
    }
}

sourceSets {
    main {
        resources.srcDir(kiwiResourcesDir)
    }
}

tasks.named("processResources") {
    dependsOn(downloadKiwiModel)
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.runtime)
    implementation(compose.foundation)
    implementation(compose.material)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation(compose.ui)

    // OkHttp for networking
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:logging-interceptor:4.12.0")

    // Kotlinx Serialization for JSON
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.3")

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.8.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.8.0")

    // Offline Korean spacing post-processing (bab2min/Kiwi)
    implementation(files(kiwiJarFile))

    testImplementation(kotlin("test"))
}

compose.desktop {
    application {
        mainClass = "com.astral.ocr.MainKt"
        nativeDistributions {
            targetFormats(org.jetbrains.compose.desktop.application.dsl.TargetFormat.Exe)
            packageName = "AstralOCR"
            packageVersion = "1.1.7"
            windows {
                menuGroup = "AstralOCR"
                dirChooser = true
                iconFile.set(project.file("src/main/resources/icon.ico"))
            }
        }
    }
}
