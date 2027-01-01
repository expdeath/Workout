plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Firebase reads app/google-services.json when it's there (an Android app
// registered in the heath-9a322 Firebase project); without it, Cloud.kt
// configures Firebase from the same public project settings the web app
// uses. See android/README.md → "Firebase + Google sign-in".
if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
    // crash reports; uploads the R8 mapping file with each release build
    apply(plugin = "com.google.firebase.crashlytics")
}

android {
    namespace = "com.expdeath.coach"
    compileSdk = 37
    compileSdkMinor = 2 // Haze 2.3 needs 37.1+

    defaultConfig {
        applicationId = "com.expdeath.coach"
        minSdk = 28
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
        // COACH on Wear OS ships in 1.1 (never run on a real watch yet):
        // until then the phone hides the watch-app UI and doesn't ask
        // Health Connect for the write permissions only it needs
        buildConfigField("boolean", "WATCH_APP", "false")
    }

    // Play upload key: ~/.android-keys/coach-upload.jks, outside the repo.
    // Its password comes from COACH_UPLOAD_PASSWORD or, on the release Mac,
    // the macOS Keychain item "coach-android-upload-key". Without the
    // keystore, release builds come out unsigned. See README → "Releasing".
    val uploadKeystore = file(providers.gradleProperty("coach.uploadKeystore").orNull
        ?: "${System.getProperty("user.home")}/.android-keys/coach-upload.jks")
    if (uploadKeystore.exists()) {
        val password = providers.environmentVariable("COACH_UPLOAD_PASSWORD").orNull
            ?: providers.exec {
                commandLine("security", "find-generic-password", "-s", "coach-android-upload-key", "-w")
            }.standardOutput.asText.get().trim()
        signingConfigs {
            create("upload") {
                storeFile = uploadKeystore
                storePassword = password
                keyAlias = "upload"
                keyPassword = password
            }
        }
    }

    buildTypes {
        // GitHub backup + the Shortcut's health inbox are for debug builds
        // only; store builds keep everything in Firestore
        debug {
            buildConfigField("boolean", "GITHUB_BACKUP", "true")
        }
        release {
            buildConfigField("boolean", "GITHUB_BACKUP", "false")
            signingConfigs.findByName("upload")?.let { signingConfig = it }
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

    // COACH Pro's planned prices, shared with the website and the iPhone app
    sourceSets["main"].assets.srcDir("../../src/pricing")

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    // Liquid Glass chrome: real background blur behind the tab bar and top
    // bars (Android 12+; a tinted fallback below)
    implementation("dev.chrisbanes.haze:haze:2.3.0")
    implementation("dev.chrisbanes.haze:haze-blur:2.3.0")
    implementation("dev.chrisbanes.haze:haze-glass:2.3.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("androidx.lifecycle:lifecycle-process:2.11.0")
    // play-services-auth etc. declare fragment 1.1–1.2; release lint
    // (InvalidFragmentVersionForActivityResult) wants ≥ 1.3 declared
    implementation("androidx.fragment:fragment-ktx:1.8.9")

    implementation(platform("com.google.firebase:firebase-bom:35.0.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-firestore")
    // crash reports (Settings → Privacy switches them off) + App Check:
    // Play Integrity in store builds, a debug token in debug builds
    implementation("com.google.firebase:firebase-crashlytics")
    implementation("com.google.firebase:firebase-appcheck-playintegrity")
    debugImplementation("com.google.firebase:firebase-appcheck-debug")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // Google sign-in (Credential Manager)
    implementation("androidx.credentials:credentials:1.6.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.6.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.2.1")

    // Health Connect — the Android twin of HealthKit
    implementation("androidx.health.connect:connect-client:1.1.0")

    // The COACH watch app (../wear): Wear OS Data Layer + opening it from the phone
    implementation(project(":watchlink"))
    implementation(project(":figure"))
    implementation("com.google.android.gms:play-services-wearable:20.0.1")
    implementation("androidx.wear:wear-remote-interactions:1.2.0")

    // COACH Pro: Google Play subscriptions through RevenueCat (docs/subscriptions.md)
    implementation("com.revenuecat.purchases:purchases:10.26.0")

    testImplementation("junit:junit:4.13.2")
}
