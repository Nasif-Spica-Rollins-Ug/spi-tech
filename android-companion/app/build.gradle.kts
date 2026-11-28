plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

dependencies {
    val media3Version = "1.5.1"
    implementation("androidx.media3:media3-exoplayer:$media3Version")
    implementation("androidx.media3:media3-session:$media3Version")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation(files("libs/sherpa-onnx-2.0.3.aar"))
    implementation("org.apache.commons:commons-compress:1.27.1")
}
android {
    namespace = "com.spitech.abbie"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.spitech.abbie"
        minSdk = 26
        targetSdk = 29
        versionCode = 1
        versionName = "0.1.1"
        ndk { abiFilters += listOf("arm64-v8a") }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
