// Top-level build file. AGP 8.5.2 is the version whose own release notes specify
// Gradle 8.7 as the minimum required version — matches the wrapper we ship.
plugins {
    id("com.android.application") version "8.5.2" apply false
    id("org.jetbrains.kotlin.android") version "2.0.0" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.0" apply false
}
