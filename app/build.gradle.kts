plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "tv.santatracker.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.sshirley.santatracker"
        // Android TV OS 11 is API 30; 26 keeps older TV boxes working too.
        minSdk = 26
        targetSdk = 35
        versionCode = 7
        versionName = "0.7.0"
        // ARM for TV boxes, x86_64 for the emulator. Keeps the APK smaller.
        ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a", "x86_64") }
    }

    // CI signs with a stable key from GitHub secrets, so each new APK installs over the last one.
    // Without the secrets (local builds), Android's default debug key is used.
    val stableStore = System.getenv("SIGNING_STORE_FILE")
    signingConfigs {
        if (stableStore != null) {
            create("stable") {
                storeFile = file(stableStore)
                storePassword = System.getenv("SIGNING_STORE_PASSWORD")
                keyAlias = System.getenv("SIGNING_KEY_ALIAS") ?: "santa"
                keyPassword = System.getenv("SIGNING_STORE_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            if (stableStore != null) signingConfig = signingConfigs.getByName("stable")
        }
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
    }
}

dependencies {
    implementation(project(":core"))

    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    // MapLibre Native, globe pre-release, OpenGL ES renderer (the default artifact needs Vulkan).
    implementation("org.maplibre.gl:android-sdk-opengl:2026.11.2-globe")
}
