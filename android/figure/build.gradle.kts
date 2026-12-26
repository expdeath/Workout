plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.compose")
}

// The pictures that stand in for words, shared by :app and :wear so the
// phone and the wrist show the same ones: the body with the worked muscles
// lit, faces, and which muscles an exercise is for.
android {
    namespace = "com.expdeath.coach.figure"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        minSdk = 28
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
}
