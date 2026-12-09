import java.net.URI
import com.android.build.gradle.internal.tasks.L8DexDesugarLibTask

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("androidx.baselineprofile")
}

// Staged name obfuscation. Existing release jobs remain unchanged until acceptance.
val securityR8Enabled = providers.gradleProperty("BLOFY_SECURITY_R8")
    .map { it.toBooleanStrict() }.orElse(false).get()
val unifiedStreamRelease = providers.gradleProperty("BLOFY_UNIFIED_STREAM_RELEASE").orElse("false").get().toBooleanStrict()
val infinityCandidate = providers.gradleProperty("BLOFY_INFINITY_CANDIDATE").orElse("false").get().toBooleanStrict()
val activationBaseUrl = providers.gradleProperty("BLOFY_ACTIVATION_BASE_URL").orElse("https://api.blofyplayer.com").get().trim()
val updateBaseUrl = providers.gradleProperty("BLOFY_UPDATE_BASE_URL").orElse("https://updates.blofyplayer.com").get().trim()
val distribution = providers.gradleProperty("BLOFY_DISTRIBUTION").orElse("website").get()
check(distribution in setOf("website", "play")) { "BLOFY_DISTRIBUTION must be website or play" }
val googlePlayBuild = distribution == "play"
val xiaomiEdition = providers.gradleProperty("BLOFY_XIAOMI_EDITION").orElse("false").get().equals("true", ignoreCase = true)
check(!xiaomiEdition || !googlePlayBuild) { "Xiaomi standalone APK requires website distribution" }
// Isolated QA package: installs beside the Play-signed production application.
val testSideBySide = providers.gradleProperty("BLOFY_TEST_SIDELOAD").orElse("false").get() == "true"
check(!testSideBySide || googlePlayBuild) { "Standalone TV test package requires Play distribution" }
val activationBaseUrlEscaped = activationBaseUrl.replace("\\", "\\\\").replace("\"", "\\\"")
val updateBaseUrlEscaped = updateBaseUrl.replace("\\", "\\\\").replace("\"", "\\\"")
val buildSha = providers.gradleProperty("BLOFY_BUILD_SHA")
    .orElse(providers.environmentVariable("GITHUB_SHA"))
    .orElse("local").get().trim().ifBlank { "local" }
val buildShaEscaped = buildSha.replace("\\", "\\\\").replace("\"", "\\\"")
val ffmpegAarPath = providers.gradleProperty("BLOFY_FFMPEG_AAR").orElse("").get().trim()
val ffmpegAar = ffmpegAarPath.takeIf { it.isNotBlank() }?.let { file(it) }
if (ffmpegAar != null) check(ffmpegAar.exists() && ffmpegAar.isFile) { "BLOFY_FFMPEG_AAR points to a missing file: ${ffmpegAar.absolutePath}" }

fun releaseSetting(name: String) = providers.environmentVariable(name).orElse(providers.gradleProperty(name))
val releaseKeystorePath = releaseSetting("BLOFY_RELEASE_KEYSTORE_PATH")
val releaseStorePassword = releaseSetting("BLOFY_RELEASE_STORE_PASSWORD")
val releaseKeyAlias = releaseSetting("BLOFY_RELEASE_KEY_ALIAS")
val releaseKeyPassword = releaseSetting("BLOFY_RELEASE_KEY_PASSWORD")

android {
    namespace = "tv.blofy.player"
    compileSdk = 36
    if (googlePlayBuild) sourceSets.getByName("main").manifest.srcFile("src/play/AndroidManifest.xml")
    // Exercise the actual non-debuggable obfuscated target in the isolated R8 CI job.
    testBuildType = if (securityR8Enabled) "release" else "debug"
    defaultConfig {
        applicationId = if (xiaomiEdition) "tv.blofy.player.xiaomi" else "tv.blofy.player.v2"
        minSdk = 23
        targetSdk = 36
        // Isolated STREAM 56.0.4 final: nonblocking catalog refresh, poster recovery, and Android 9 compatibility fixes. This branch does
        // not change the main app, customer updater or Google Play releases.
        versionCode = if (infinityCandidate) 2000142 else 2000141
        // VersionCode is higher than the published signed STREAM 55.8.24 (2000101).
        versionName = if (infinityCandidate) "58.0.0" else "2.0.0-rc07.57.0.3" // STREAM build type appends -STREAM
        manifestPlaceholders["blofyApplicationLabel"] = "@string/app_name"
        manifestPlaceholders["blofyApplicationIcon"] = "@drawable/blofy_logo"
        manifestPlaceholders["blofyApplicationBanner"] = "@drawable/blofy_tv_banner"
        buildConfigField("boolean", "CODE_ONLY_LOGIN", "false")
        buildConfigField("boolean", "INFINITY_REBUILD", "false")
        buildConfigField("boolean", "UNIFIED_STREAM_RELEASE", "false")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "ACTIVATION_BASE_URL", "\"$activationBaseUrlEscaped\"")
        buildConfigField("String", "UPDATE_BASE_URL", "\"$updateBaseUrlEscaped\"")
        buildConfigField("String", "BUILD_SHA", "\"$buildShaEscaped\"")
        buildConfigField("boolean", "IS_GOOGLE_PLAY", googlePlayBuild.toString())
        buildConfigField("boolean", "FFMPEG_EXTENSION_BUNDLED", (ffmpegAar != null).toString())
    }
    signingConfigs {
        create("release") {
            storeFile = releaseKeystorePath.orNull?.takeIf { it.isNotBlank() }?.let { rootProject.file(it) }
            storePassword = releaseStorePassword.orNull
            keyAlias = releaseKeyAlias.orNull
            keyPassword = releaseKeyPassword.orNull
            storeType = "PKCS12"
            enableV1Signing = true
            enableV2Signing = true
        }
    }
    buildTypes {
        getByName("debug") {
            if (testSideBySide) {
                applicationIdSuffix = ".testing"
                versionNameSuffix = "-TV-TEST"
            }
        }
        getByName("release") {
            isDebuggable = false
            isJniDebuggable = false
            isMinifyEnabled = securityR8Enabled
            if (securityR8Enabled) {
                proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-security.pro")
            }
            isShrinkResources = false
            signingConfig = signingConfigs.getByName("release")
        }
        // Full BLOFY PLAYER 55.8.7 visual/player baseline, different installable app.
        create("streamCodeOnly") {
            initWith(getByName("release"))
            applicationIdSuffix = ".stream"
            buildConfigField("boolean", "UNIFIED_STREAM_RELEASE", unifiedStreamRelease.toString())
            buildConfigField("boolean", "INFINITY_REBUILD", infinityCandidate.toString())
            versionNameSuffix = "-STREAM"
            manifestPlaceholders["blofyApplicationLabel"] = "BLOFY STREAM"
            manifestPlaceholders["blofyApplicationIcon"] = "@drawable/stream_app_icon"
            manifestPlaceholders["blofyApplicationBanner"] = "@drawable/stream_tv_banner"
            buildConfigField("boolean", "CODE_ONLY_LOGIN", "true")
            matchingFallbacks += listOf("release")
        }
        create("streamCodeDemo") {
            initWith(getByName("debug"))
            // Separate QA installation; never replace the owner's stable 55.8.7 STREAM app.
            applicationIdSuffix = ".stream.qa"
            versionNameSuffix = "-STREAM-58-INFINITY-QA"
            buildConfigField("boolean", "INFINITY_REBUILD", "true")
            manifestPlaceholders["blofyApplicationLabel"] = "BLOFY STREAM (QA)"
            manifestPlaceholders["blofyApplicationIcon"] = "@drawable/stream_app_icon"
            manifestPlaceholders["blofyApplicationBanner"] = "@drawable/stream_tv_banner"
            buildConfigField("boolean", "CODE_ONLY_LOGIN", "true")
            matchingFallbacks += listOf("debug")
        }
    }
    buildFeatures { viewBinding = true; buildConfig = true; compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    kotlinOptions { jvmTarget = "17" }
    packaging {
        // Ship a universal 32/64-bit, x86/x86_64 STREAM APK small enough for
        // the already-installed 55.8.11 updater's 256 MiB ceiling.
        // Extracting native libs works on legacy Android TV while keeping all
        // FFmpeg decoders/ABIs; original ELF files remain 16KiB-page compatible.
        jniLibs.useLegacyPackaging = true
        resources.excludes += setOf("META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*")
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.testLogging.exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
            // Use the canonical Maven Central endpoint for Robolectric's dynamic SDK
            // dependency resolver; repo1 returned HTTP 429 in Cinema QA run 47906759785.
            it.systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
        }
    }
}

baselineProfile {
    automaticGenerationDuringBuild = false
}

if (securityR8Enabled) {
    // L8 can rename its own classes outside j$. Identify the disposable test
    // runtime by its producer's exact bytes, never by guessed package prefixes.
    // This copies evidence only; neither L8 output nor the target is modified.
    tasks.register<Sync>("stageR8TestL8Evidence") {
        from(tasks.named<L8DexDesugarLibTask>("l8DexDesugarLibReleaseAndroidTest")
            .flatMap { it.desugarLibDex })
        into(rootProject.layout.buildDirectory.dir("r8-review/private/test-l8"))
    }
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.10.1")
    implementation(platform("androidx.compose:compose-bom:2025.03.00"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.tv:tv-material:1.0.1")
    implementation("com.airbnb.android:lottie-compose:6.6.2")
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.media3:media3-exoplayer:1.6.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.6.1")
    implementation("androidx.media3:media3-ui:1.6.1")
    implementation("androidx.media3:media3-session:1.6.1")
    implementation("androidx.media3:media3-datasource-cronet:1.6.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.6.1")
    implementation("androidx.media3:media3-database:1.6.1")
    // 4K/HEVC compatibility fallback only. Media3 remains the primary player.
    // 3.7.x carries VideoLAN's 16 KB page-alignment support required by modern Android/Play.
    implementation("org.videolan.android:libvlc-all:3.7.6")
    implementation("com.google.android.gms:play-services-cronet:18.1.0")
    if (ffmpegAar != null) implementation(files(ffmpegAar))
    implementation("androidx.room:room-runtime:2.7.0")
    implementation("androidx.room:room-ktx:2.7.0")
    ksp("androidx.room:room-compiler:2.7.0")
    implementation("androidx.work:work-runtime-ktx:2.11.2")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("androidx.tvprovider:tvprovider:1.1.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.retrofit2:converter-gson:2.11.0")
    implementation("com.google.zxing:core:3.5.3")
    // Local movie/series text translation (one-time language models over Wi-Fi).
    implementation("com.google.mlkit:translate:17.0.3")
    baselineProfile(project(":benchmark"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    androidTestImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:core-ktx:1.6.1")
    androidTestImplementation("androidx.test.ext:junit-ktx:1.2.1")
    androidTestImplementation("androidx.work:work-testing:2.11.2")
}

val validateReleaseConfiguration = tasks.register("validateReleaseConfiguration") {
    group = "verification"
    description = "Fails closed when production endpoints or release signing inputs are missing."
    doLast {
        check(!googlePlayBuild || securityR8Enabled) { "Google Play releases require BLOFY_SECURITY_R8=true" }
        val signingInputs = linkedMapOf(
            "BLOFY_RELEASE_KEYSTORE_PATH" to releaseKeystorePath.orNull,
            "BLOFY_RELEASE_STORE_PASSWORD" to releaseStorePassword.orNull,
            "BLOFY_RELEASE_KEY_ALIAS" to releaseKeyAlias.orNull,
            "BLOFY_RELEASE_KEY_PASSWORD" to releaseKeyPassword.orNull,
        )
        val missingInputs = signingInputs.filterValues { it.isNullOrBlank() }.keys
        check(missingInputs.isEmpty()) { "Release signing is not configured. Missing: ${missingInputs.joinToString()}" }
        val keystoreFile = rootProject.file(checkNotNull(releaseKeystorePath.orNull))
        check(keystoreFile.isFile && keystoreFile.canRead()) { "BLOFY_RELEASE_KEYSTORE_PATH is not a readable file: ${keystoreFile.absolutePath}" }
        val endpointUri = runCatching { URI(activationBaseUrl.trim()) }.getOrNull()
        check(endpointUri != null && endpointUri.scheme.equals("https", true) && !endpointUri.host.isNullOrBlank() && endpointUri.userInfo == null && endpointUri.query == null && endpointUri.fragment == null) {
            "Release builds require BLOFY_ACTIVATION_BASE_URL to be a valid HTTPS base URL."
        }
        val updateEndpointUri = runCatching { URI(updateBaseUrl.trim()) }.getOrNull()
        check(updateEndpointUri != null && updateEndpointUri.scheme.equals("https", true) && !updateEndpointUri.host.isNullOrBlank() && updateEndpointUri.userInfo == null && updateEndpointUri.query == null && updateEndpointUri.fragment == null) {
            "Release builds require BLOFY_UPDATE_BASE_URL to be a valid HTTPS base URL."
        }
    }
}

tasks.configureEach {
    val releaseTaskName = name.lowercase()
    val packagesRelease = listOf("assemble", "bundle", "package", "install", "publish").any { releaseTaskName.startsWith(it) }
    if (name == "validateSigningRelease" || ("release" in releaseTaskName && packagesRelease)) dependsOn(validateReleaseConfiguration)
}
