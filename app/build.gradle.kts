import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import org.gradle.api.file.RelativePath

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val kiwiVersion = "0.25.0"
val kiwiAarFile = layout.projectDirectory.file("libs/kiwi-android-v$kiwiVersion.aar").asFile
val kiwiModelArchive = layout.buildDirectory.file("kiwi-cache/kiwi_model_v${kiwiVersion}_base.tgz")
val kiwiAssetsDir = layout.buildDirectory.dir("generated/kiwiAssets")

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
    "https://github.com/bab2min/Kiwi/releases/download/v$kiwiVersion/kiwi-android-v$kiwiVersion.aar",
    kiwiAarFile
)

val downloadKiwiModel by tasks.registering {
    val archiveFileProvider = kiwiModelArchive
    val outputDirProvider = kiwiAssetsDir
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

android {
    namespace = "com.astral.ocr"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.astral.ocr"
        minSdk = 24
        targetSdk = 34
        versionCode = 5
        versionName = "1.1.7"

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    flavorDimensions += "mode"
    productFlavors {
        create("cloud") {
            dimension = "mode"
        }
        create("local") {
            dimension = "mode"
            applicationId = "com.astral.ocr.local"
            versionCode = 1
            versionName = "1.0.0"
            val abiFilter = providers.gradleProperty("localAbiFilter").orNull
            if (!abiFilter.isNullOrBlank()) {
                ndk {
                    abiFilters += abiFilter.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                }
            }
        }
    }

    sourceSets {
        getByName("main") {
            assets.srcDir(kiwiAssetsDir)
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }

    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

tasks.matching { it.name == "preBuild" }.configureEach {
    dependsOn(downloadKiwiModel)
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.06.00")

    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.2")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3:1.2.1")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.navigation:navigation-compose:2.7.7")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("io.coil-kt:coil-compose:2.6.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.3")
    implementation(files(kiwiAarFile))

    "cloudImplementation"("com.squareup.okhttp3:okhttp:4.12.0")
    "cloudImplementation"("com.squareup.okhttp3:logging-interceptor:4.12.0")
    "localImplementation"("com.microsoft.onnxruntime:onnxruntime-android:1.32.0")
    "localImplementation"("com.google.mlkit:text-recognition:16.0.1")
    "localImplementation"("com.google.mlkit:text-recognition-chinese:16.0.1")
    "localImplementation"("com.google.mlkit:text-recognition-japanese:16.0.1")
    "localImplementation"("com.google.mlkit:text-recognition-korean:16.0.1")

    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    androidTestImplementation("androidx.test.ext:junit:1.1.5")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.5.1")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("junit:junit:4.13.2")
}
