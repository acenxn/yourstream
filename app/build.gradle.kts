import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

/**
 * Telegram API credentials. NEVER committed. Looked up in this order, first hit wins:
 *  1. Gradle property      -Ptelegram.apiId=... / ~/.gradle/gradle.properties
 *  2. Environment variable TELEGRAM_API_ID / TELEGRAM_API_HASH (CI)
 *  3. secrets.properties   in the project root (git-ignored)
 *  4. local.properties     in the project root (git-ignored)
 * Missing values build fine; the app then reports "Telegram is not configured" at runtime.
 * See docs/TELEGRAM_SETUP.md.
 */
fun secret(propertyKey: String, envKey: String): String {
    providers.gradleProperty(propertyKey).orNull?.let { return it.trim() }
    providers.environmentVariable(envKey).orNull?.let { return it.trim() }
    for (fileName in listOf("secrets.properties", "local.properties")) {
        val file = rootProject.file(fileName)
        if (file.isFile) {
            val props = Properties().apply { file.inputStream().use { load(it) } }
            props.getProperty(propertyKey)?.let { return it.trim() }
        }
    }
    return ""
}

val telegramApiId = secret("telegram.apiId", "TELEGRAM_API_ID").ifEmpty { "0" }
val telegramApiHash = secret("telegram.apiHash", "TELEGRAM_API_HASH")
val telegramUseTestDc = secret("telegram.useTestDc", "TELEGRAM_USE_TEST_DC").ifEmpty { "false" }

// Metadata providers (docs/METADATA.md). TMDB is optional: without a key, Cinemeta alone is used.
val tmdbApiKey = secret("tmdb.apiKey", "TMDB_API_KEY")
val tmdbReadToken = secret("tmdb.readToken", "TMDB_READ_TOKEN")
val metadataProviders = secret("metadata.providers", "METADATA_PROVIDERS").ifEmpty { "tmdb,cinemeta" }
val metadataLanguage = secret("metadata.language", "METADATA_LANGUAGE").ifEmpty { "en" }
// Catalog providers (docs/CATALOGS.md): optional title lists, never a media source. Default
// "none": the app ships with Cinemeta only, every other add-on is added by the user (their
// choice, 15 Nov 2026). A build can still name known ones. Custom add-ons: manifest URLs.
val catalogProviders = secret("catalog.providers", "CATALOG_PROVIDERS").ifEmpty { "none" }
val catalogCustomManifests = secret("catalog.customManifests", "CATALOG_CUSTOM_MANIFESTS")
// Playback (docs/ADAPTIVE_STREAMING.md): adaptive streaming on/off, download concurrency, prefetch on mobile data.
val playbackAdaptive = secret("playback.adaptive", "PLAYBACK_ADAPTIVE").ifEmpty { "true" }
val playbackMaxDownloads = secret("playback.maxConcurrentDownloads", "PLAYBACK_MAX_CONCURRENT_DOWNLOADS").ifEmpty { "2" }
val playbackPrefetchOnMobile = secret("playback.prefetchOnMobileData", "PLAYBACK_PREFETCH_ON_MOBILE_DATA").ifEmpty { "false" }

fun quoted(value: String) = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

require(telegramApiId.toIntOrNull() != null) { "telegram.apiId must be an integer, got '$telegramApiId'" }
require(telegramApiHash.matches(Regex("[0-9a-fA-F]*"))) { "telegram.apiHash must be hexadecimal" }

android {
    namespace = "dev.yourstream"
    compileSdk = 37

    // Optional release key (CI secrets): with it every release installs as an update of the last.
    val releaseStore = System.getenv("RELEASE_STORE_FILE")?.let(::file)?.takeIf { it.exists() }
    signingConfigs {
        if (releaseStore != null) create("release") {
            storeFile = releaseStore
            storePassword = System.getenv("RELEASE_STORE_PASSWORD")
            keyAlias = System.getenv("RELEASE_KEY_ALIAS")
            keyPassword = System.getenv("RELEASE_KEY_PASSWORD")
        }
    }

    defaultConfig {
        applicationId = "dev.yourstream"
        minSdk = 26
        targetSdk = 36
        // CI passes the tag ("v0.2.0" -> 0.2.0) and the run number; local builds use these defaults.
        versionCode = (System.getenv("VERSION_CODE") ?: "2").toInt()
        versionName = System.getenv("VERSION_NAME") ?: "0.2.0"

        // In-app updates come from this repository's GitHub Releases (CI passes its own name).
        buildConfigField("String", "UPDATE_REPO", quoted(System.getenv("GITHUB_REPOSITORY") ?: "acenxn/yourstream"))
        buildConfigField("int", "TELEGRAM_API_ID", telegramApiId)
        buildConfigField("String", "TELEGRAM_API_HASH", "\"$telegramApiHash\"")
        buildConfigField("boolean", "TELEGRAM_USE_TEST_DC", telegramUseTestDc.toBoolean().toString())
        buildConfigField("String", "TMDB_API_KEY", quoted(tmdbApiKey))
        buildConfigField("String", "TMDB_READ_TOKEN", quoted(tmdbReadToken))
        buildConfigField("String", "METADATA_PROVIDERS", quoted(metadataProviders))
        buildConfigField("String", "METADATA_LANGUAGE", quoted(metadataLanguage))
        buildConfigField("String", "CATALOG_PROVIDERS", quoted(catalogProviders))
        buildConfigField("String", "CATALOG_CUSTOM_MANIFESTS", quoted(catalogCustomManifests))
        buildConfigField("boolean", "PLAYBACK_ADAPTIVE", playbackAdaptive.toBoolean().toString())
        buildConfigField("int", "PLAYBACK_MAX_CONCURRENT_DOWNLOADS", (playbackMaxDownloads.toIntOrNull() ?: 2).coerceIn(1, 4).toString())
        buildConfigField("boolean", "PLAYBACK_PREFETCH_ON_MOBILE_DATA", playbackPrefetchOnMobile.toBoolean().toString())
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    buildTypes {
        release {
            // R8 (shrink, optimise, obfuscate) only when asked: -Pyourstream.minify=true. Off by
            // default until a minified build has passed the device checks in docs/RELEASE_R8.md,
            // since TDLib, libtorrent and FFmpeg reach Java classes from native code, which no
            // JVM test can exercise.
            val minify = providers.gradleProperty("yourstream.minify").map(String::toBoolean).getOrElse(false)
            isMinifyEnabled = minify
            isShrinkResources = minify
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Not debuggable: Compose runs far faster than in debug, and the libraries' baseline
            // profiles are installed. Signed with the release key when one is configured (CI),
            // else with the debug key so it can still be sideloaded.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        // Native libraries (TDLib, libtorrent, FFmpeg) are compressed in the APK: a much smaller
        // download for in-app updates; Android unpacks them once at install.
        jniLibs { useLegacyPackaging = true }
    }

    // Releases (CI sets SPLIT_APKS=true): one APK per CPU type plus a universal one. The in-app
    // updater downloads the one for the device, a fraction of the universal APK's size.
    splits {
        abi {
            isEnable = System.getenv("SPLIT_APKS") == "true"
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
            isUniversalApk = true
        }
    }
}

dependencies {
    implementation(projects.telegram.tdlib)
    implementation(projects.media.indexer)
    implementation(projects.media.filename)
    implementation(projects.library)
    implementation(projects.metadata.sync)
    implementation(projects.metadata.tmdb)
    implementation(projects.catalog.sync)
    implementation(projects.catalog.indian)
    implementation(projects.playback.media3)
    implementation(projects.playback.torrent)
    implementation(projects.search.engine)
    implementation(projects.assistant.engine)
    implementation(projects.watch.engine)
    implementation(projects.ui.screens)
    implementation(projects.sync)
    implementation(projects.core.diagnostics)
    implementation(projects.core.database)
    implementation(libs.androidx.media3.ui)
    // Media session: notification and lock-screen controls, background playback (PlaybackService).
    implementation(libs.androidx.media3.session)
    implementation(projects.core.network)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.hilt.work)
    implementation(libs.androidx.paging.compose)

    implementation(libs.androidx.core.ktx)
    // Android 12+ launch screen (also back-ported): the logo on ink instead of a blank window.
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    testImplementation(libs.junit)
}
