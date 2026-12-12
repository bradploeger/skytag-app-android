import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Shared TOTP secret for the X-SkyTag-Auth header (hex). Never committed: put it in local.properties
// (skytag.authSecret=...), in ~/.gradle/gradle.properties (SKYTAG_AUTH_SECRET=...), or in the
// SKYTAG_AUTH_SECRET environment variable. Debug builds work without it; release builds require it.
val skytagAuthSecret: String = run {
    val local = Properties().apply {
        rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
    }
    (local.getProperty("skytag.authSecret")
        ?: findProperty("SKYTAG_AUTH_SECRET") as String?
        ?: System.getenv("SKYTAG_AUTH_SECRET")
        ?: "").trim()
}

android {
    namespace = "com.arkturis.skytag"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.arkturis.skytag"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        buildConfigField("String", "SKYTAG_AUTH_SECRET", "\"$skytagAuthSecret\"")
    }

    buildTypes {
        release {
            // R8 also strips every android.util.Log call (see proguard-rules.pro).
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // Don't embed the dependency-metadata block Google Play reads; the app ships nothing it doesn't need.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

// Deliberately small dependency list: no analytics, crash reporting, ads, Firebase or Google Play
// services. Location comes from the platform LocationManager; JSON is parsed with the built-in org.json.
dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.08.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.2")
    // Settings and calibration saved on the phone only (excluded from backup)
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    val camerax = "1.4.2"
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-view:$camerax")

    testImplementation("junit:junit:4.13.2")
    // Real org.json for JVM unit tests (android.jar only has stubs).
    testImplementation("org.json:json:20240303")
}

// A release build without the secret would send no X-SkyTag-Auth code, so its users would never
// steer the server's queries. Fail early instead.
tasks.matching { it.name.matches(Regex("(assemble|bundle|package)Release")) }.configureEach {
    doFirst {
        require(skytagAuthSecret.matches(Regex("[0-9a-fA-F]{32,}"))) {
            "SKYTAG_AUTH_SECRET is missing: add skytag.authSecret=<hex> to local.properties (see app/build.gradle.kts)"
        }
    }
}
