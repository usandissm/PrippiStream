// ────────────────────────────────────────────────────────────────────────────
// App PrippiStream (Android nativo). Chaquopy fa girare il MOTORE Python
// (src/main/python: bridge.py + engine/ + xbmc_shim/), la UI è Compose, il
// player è Media3/ExoPlayer.
// NB: adegua le versioni (AGP/Kotlin/Compose/Chaquopy/Media3) a quelle installate
//     nel tuo Android Studio — qui ci sono valori recenti ragionevoli.
// ────────────────────────────────────────────────────────────────────────────
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.chaquo.python")
}

val releaseKeystoreFile = rootProject.file("keystore.properties")
val releaseKeystore = Properties().apply {
    if (releaseKeystoreFile.isFile) {
        releaseKeystoreFile.inputStream().use(::load)
    }
}
// Local deployment configuration only. Never load account credentials into the APK.
val scAccess = Properties().apply {
    val file = rootProject.file("../Riservato/Android/premium-client.properties")
    if (file.isFile) file.inputStream().use(::load)
}
fun scAccessValue(property: String, environment: String): String =
    (System.getenv(environment) ?: scAccess.getProperty(property, ""))
        .replace("\\", "\\\\").replace("\"", "\\\"")
val prippiAbis = providers.gradleProperty("prippiAbis")
    .orNull
    ?.split(',')
    ?.map(String::trim)
    ?.filter(String::isNotEmpty)
    ?.takeIf(List<String>::isNotEmpty)
    ?: listOf("armeabi-v7a", "arm64-v8a")
val qualityChecks = providers.gradleProperty("prippiQualityChecks").map{it.toBoolean()}.getOrElse(false)
val youtubeRuntime = layout.buildDirectory.dir("generated/youtubeRuntime")
val diagnosticsRelayUrl = providers.gradleProperty("prippiDiagnosticsRelayUrl")
    .orElse(providers.environmentVariable("PRIPPI_DIAGNOSTICS_RELAY_URL"))
    .getOrElse("")
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")
val requireDiagnosticsRelay = providers.gradleProperty("prippiRequireDiagnosticsRelay")
    .orElse(providers.environmentVariable("PRIPPI_REQUIRE_DIAGNOSTICS_RELAY"))
    .map { it.equals("true", ignoreCase = true) }
    .getOrElse(false)

// Explicit opt-in; these credentials never enter the standard release variant.
val embedPrivateLive = providers.gradleProperty("prippiEmbedLiveTokens")
    .map { it.equals("true", ignoreCase = true) }.getOrElse(false)
fun privateLiveToken(environment: String): String {
    if (!embedPrivateLive) return ""
    val token = providers.environmentVariable(environment).getOrElse("").trim()
    if (!Regex("[A-Za-z0-9_-]{43}").matches(token)) {
        throw GradleException("Token Live mancante o non valido: $environment")
    }
    return token
}
val privateLiveCatalog = privateLiveToken("PRIPPI_PRIVATE_LIVE_CATALOG")
val privateLivePlayback = privateLiveToken("PRIPPI_PRIVATE_LIVE_PLAY")

if (requireDiagnosticsRelay && diagnosticsRelayUrl.isBlank()) {
    throw GradleException(
        "La build richiede il relay diagnostico, ma PRIPPI_DIAGNOSTICS_RELAY_URL non è configurato.",
    )
}

android {
    namespace = "com.prippi.stream"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.prippi.stream"
        minSdk = 24
        targetSdk = 34
        versionCode = 122
        versionName = "0.9.67"
        buildConfigField("String", "PRIVATE_LIVE_CATALOG", "\"\"")
        buildConfigField("String", "PRIVATE_LIVE_PLAY", "\"\"")
        buildConfigField("boolean", "TORRENT_LAB", "false")
        buildConfigField("String", "DIAGNOSTICS_RELAY_URL", "\"$diagnosticsRelayUrl\"")
        buildConfigField("String", "SC_ACCESS_ENDPOINT", "\"${scAccessValue("endpoint", "PRIPPI_SC_ACCESS_ENDPOINT")}\"")
        buildConfigField("String", "SC_ACCESS_CLIENT_KEY", "\"${scAccessValue("clientKey", "PRIPPI_SC_ACCESS_CLIENT_KEY")}\"")

        // Release universale per box Android 32-bit e dispositivi ARM64.
        // `-PprippiAbis=x86_64` produce una build separata per l'emulatore.
        ndk { abiFilters += prippiAbis }
    }

    signingConfigs {
        if (releaseKeystoreFile.isFile) {
            create("release") {
                storeFile = rootProject.file(releaseKeystore.getProperty("storeFile"))
                storePassword = releaseKeystore.getProperty("storePassword")
                keyAlias = releaseKeystore.getProperty("keyAlias")
                keyPassword = releaseKeystore.getProperty("keyPassword")
                // Keep v2 signing and add the legacy JAR signature for older
                // package installers that otherwise report the APK unsigned.
                enableV1Signing = true
                enableV2Signing = true
            }
        }
    }

    buildTypes {
        getByName("release") {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = false
            // Explicit local diagnostic build; normal/public builds stay false.
            isDebuggable = qualityChecks || providers.gradleProperty("prippiLocalDiagnostics").map{it.toBoolean()}.getOrElse(false)
            if(qualityChecks)applicationIdSuffix=".qualitytest"
        }
        create("privateLive") {
            initWith(getByName("release"))
            matchingFallbacks += listOf("release")
            buildConfigField("String", "PRIVATE_LIVE_CATALOG", "\"$privateLiveCatalog\"")
            buildConfigField("String", "PRIVATE_LIVE_PLAY", "\"$privateLivePlayback\"")
        }
        // Diagnostic entry point stays local; runtime is shared with production.
        create("torrentLab") {
            initWith(getByName("release"))
            matchingFallbacks += listOf("release")
            isDebuggable = true
            versionNameSuffix = "-torrent-lab"
            buildConfigField("boolean", "TORRENT_LAB", "true")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    // Shared production VOD reader/runtime. Forum browser/diagnostic Activity
    // remain exclusively under src/torrentLab and never enter release APKs.
    sourceSets.getByName("main").java.srcDir("src/vod/java")
    if (!qualityChecks) sourceSets.getByName("main").jniLibs.srcDir(youtubeRuntime)
    if(qualityChecks) {
        sourceSets.getByName("release").java.srcDir("src/localQualityChecks/java")
        sourceSets.getByName("release").manifest.srcFile("src/localQualityChecks/AndroidManifest.xml")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    // Compose compiler abbinato a Kotlin 1.9.24 (con Kotlin 1.9 si usa questo,
    // non il plugin compose che serve solo a Kotlin 2.0).
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }

    // Chaquopy prende automaticamente src/main/python come sorgente Python.
    // The former private IPTV pool may remain in a developer checkout, but it
    // is never distributed in APKs and the runtime has no active code path to it.
    androidResources {
        // AAPT matches asset names here (colon-separated), unlike source-set
        // globs which can still be copied by the Chaquopy asset merger.
        ignoreAssetsPattern = "iptv_accounts.json:iptv_catalog.json:event_team_badges"
    }
    packaging {
        jniLibs.useLegacyPackaging = true // The QuickJS executable needs a real native-library path.
        resources.excludes += setOf("META-INF/*", "**/*.md", "**/*.txt")
        // The isolated selector fixture never plays video or starts Python.
        // Exclude native code so its UI tests do not trigger 16 KB warnings.
        if(qualityChecks)jniLibs.excludes += "**/*.so"
    }
}

if (!qualityChecks) {
    val buildYoutubeRuntime = tasks.register<Exec>("buildYoutubeRuntime") {
        val script = rootProject.file("tools/build_youtube_runtime.py")
        val work = layout.buildDirectory.dir("youtubeRuntimeWork")
        inputs.file(script)
        inputs.property("abis", prippiAbis.joinToString(","))
        outputs.dir(youtubeRuntime)
        commandLine("python", script, android.sdkDirectory, work.get().asFile,
            youtubeRuntime.get().asFile, prippiAbis.joinToString(","))
    }
    tasks.named("preBuild").configure { dependsOn(buildYoutubeRuntime) }
}

// Config Chaquopy (Kotlin DSL): blocco separato, NON dentro android.defaultConfig.
chaquopy {
    defaultConfig {
        version = "3.11"     // versione Python (supportata da Chaquopy)
        pip {
            install("requests")
            install("pycryptodome")   // AES veloce -> download rapidi (download_crypto lo preferisce)
            install("Pillow")         // decodifica il captcha WebP corrente di Maxstream/uprot
            install("yt-dlp==2026.12.6")
            install("yt-dlp-ejs==0.9.0")
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.06.00")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.6")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("io.coil-kt:coil-compose:2.7.0")   // poster async

    // Player nativo
    val media3 = "1.4.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-exoplayer-dash:$media3")
    implementation("androidx.media3:media3-ui:$media3")
    implementation("androidx.media3:media3-session:$media3")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    implementation("org.libtorrent4j:libtorrent4j:2.1.0-39")
    prippiAbis.forEach { abi ->
        val native = when (abi) {
            "arm64-v8a" -> "arm64"
            "armeabi-v7a" -> "arm"
            "x86_64" -> "x86_64"
            else -> throw GradleException("ABI Torrent Lab non supportata: $abi")
        }
        implementation("org.libtorrent4j:libtorrent4j-android-$native:2.1.0-39")
    }
}
