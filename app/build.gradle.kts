import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Release signing. Every published APK must be signed with the same key, or Android refuses to update an
// installed copy. The key never lives in this repository: point keystore.properties (git-ignored, next to this
// project's settings.gradle.kts) or NEMESIS_KEYSTORE_* environment variables at it. See docs/DEVELOPMENT.md.
val signingProps = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.isFile }?.inputStream()?.use { load(it) }
}
fun signingValue(prop: String, env: String): String? =
    (signingProps.getProperty(prop) ?: System.getenv(env))?.takeIf { it.isNotBlank() }
val releaseStoreFile = signingValue("storeFile", "NEMESIS_KEYSTORE_FILE")
android {
    namespace = "gr.fletouris.nemesis"
    compileSdk = 36
    defaultConfig {
        applicationId = "gr.fletouris.nemesis"
        minSdk = 29
        targetSdk = 36
        versionCode = providers.gradleProperty("nemesisVersionCode").get().toInt()
        versionName = providers.gradleProperty("nemesisVersionName").get()
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }
    signingConfigs {
        if (releaseStoreFile != null) create("release") {
            storeFile = rootProject.file(releaseStoreFile)
            storePassword = signingValue("storePassword", "NEMESIS_KEYSTORE_PASSWORD")
            keyAlias = signingValue("keyAlias", "NEMESIS_KEY_ALIAS")
            keyPassword = signingValue("keyPassword", "NEMESIS_KEY_PASSWORD")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            // Without a configured key the release build is left unsigned rather than signed with this
            // machine's debug key, which differs between computers and would break updates.
            signingConfig = signingConfigs.findByName("release")
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { buildConfig = true }
    packaging {
        jniLibs { pickFirsts += "**/libc++_shared.so" }
        // BouncyCastle (Kadb cert) and jspecify ship duplicate OSGi manifests; they are not needed on Android.
        resources { excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF" }
    }
}
dependencies {
    implementation(project(":nemesis-core"))
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("androidx.media3:media3-exoplayer:1.8.0")
    implementation("androidx.media3:media3-ui:1.8.0")
    implementation("androidx.media3:media3-datasource-okhttp:1.8.0")
    implementation("org.videolan.android:libvlc-all:3.7.5")
    implementation("dev.jdtech.mpv:libmpv:1.0.0")
    implementation("androidx.media3:media3-exoplayer-hls:1.8.0")
    implementation("androidx.media3:media3-exoplayer-dash:1.8.0")
    // FFmpeg audio decoders (DTS, TrueHD, E-AC3, etc.) for streams the TV box can't decode itself. Keep in step with Media3.
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:1.8.0+1")
    implementation("com.google.android.gms:play-services-cast-framework:22.3.1")
    implementation("org.nanohttpd:nanohttpd:2.3.1")
    implementation("eu.agno3.jcifs:jcifs-ng:2.1.10")
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.flyfishxu:kadb:1.3.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
