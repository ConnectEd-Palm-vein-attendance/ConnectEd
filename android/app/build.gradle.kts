plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.connected.palm"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.connected.palm"
        // USB host API needs 12+; Keystore/StrongBox reliability wants a modern floor.
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"

        // Package only the ABIs the vendor palm SDK ships native libs for (real phones: arm64-v8a,
        // armeabi-v7a). CAVEAT: this also strips x86/x86_64 from the other native deps (ML Kit
        // barcode, CameraX), so an x86 emulator image installs but cannot run QR scanning or the
        // palm SDK -- use an arm64 image/device. Debug builds are filtered too, deliberately, so
        // what is tested is what ships.
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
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
        // BuildConfig.DEBUG gates the debug-only simulated-scan button (MainScreen.kt).
        buildConfig = true
    }

    // ABI restriction lives in defaultConfig.ndk above (see the emulator caveat there).

    sourceSets {
        getByName("main") {
            kotlin.srcDirs("src/main/kotlin")
        }
        // Debug only: cleartext to localhost / 127.0.0.1 (a test service on the developer's PC via `adb reverse`).
        // Not "src/debug" because the repo's .gitignore ignores every directory with that name.
        getByName("debug") {
            manifest.srcFile("src/debugLoopback/AndroidManifest.xml")
            res.srcDirs("src/debugLoopback/res")
            // DemoTeacherPins: the real one in debug, an empty one in release (not "src/release": gitignored too).
            kotlin.srcDirs("src/debugLoopback/kotlin")
        }
        getByName("release") {
            kotlin.srcDirs("src/releaseOnly/kotlin")
        }
    }
}

dependencies {
    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.aar"))))

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    // FR-03 QR fallback. CameraX preview + analysis; ML Kit BUNDLED barcode model (not the
    // play-services-mlkit variant, which downloads its model via Google Play services -- this app
    // is offline-first and must scan with no network / GMS); ZXing core to draw the cards offline.
    val cameraX = "1.3.4"
    implementation("androidx.camera:camera-core:$cameraX")
    implementation("androidx.camera:camera-camera2:$cameraX")
    implementation("androidx.camera:camera-lifecycle:$cameraX")
    implementation("androidx.camera:camera-view:$cameraX")
    implementation("com.google.mlkit:barcode-scanning:17.3.0")
    implementation("com.google.zxing:core:3.5.3")

    val composeBom = platform("androidx.compose:compose-bom:2024.06.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
}
