plugins {
    id("org.jetbrains.kotlin.jvm")
}

// Platform-neutral Nemesis Server client. No android.* imports: Android, Windows (JVM)
// and any future Kotlin target share this code. See docs/NEMESIS_CLIENT_DESIGN.md.
kotlin { jvmToolchain(17) }

dependencies {
    api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
    testImplementation("junit:junit:4.13.2")
}
