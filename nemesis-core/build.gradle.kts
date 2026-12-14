plugins {
    id("org.jetbrains.kotlin.jvm")
}

// Platform-neutral AtlasMedia Server client. No android.* imports: Android, Windows (JVM)
// and any future Kotlin target share this code. See docs/NEMESIS_CLIENT_DESIGN.md.
// Target Java 17 bytecode with whatever JDK runs Gradle (same as :app), so no toolchain download is needed.
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
    testImplementation("junit:junit:4.13.2")
}
