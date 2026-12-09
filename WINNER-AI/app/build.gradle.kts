plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.winner.ai"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.winner.ai"
        minSdk = 26
        targetSdk = 35
        versionCode = 10
        versionName = "0.8.1-beta.2"
    }

    buildTypes {
        getByName("release") {
            // CI compiles the production variant without embedding signing credentials.
            // A store-ready APK/AAB must be signed with a private release keystore.
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.bouncycastle:bcprov-jdk18on:1.80")
}
