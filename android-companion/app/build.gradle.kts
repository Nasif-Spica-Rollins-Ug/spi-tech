import java.util.Base64
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val releaseStoreBase64 = System.getenv("KEYSTORE_BASE64").orEmpty()
val releaseStorePassword = System.getenv("KEYSTORE_PASSWORD").orEmpty()
val releaseKeyAlias = System.getenv("KEY_ALIAS").orEmpty()
val releaseKeyPassword = System.getenv("KEY_PASSWORD").orEmpty().ifBlank { releaseStorePassword }
val releaseSigningReady = releaseStoreBase64.isNotBlank() && releaseStorePassword.isNotBlank() &&
    releaseKeyAlias.isNotBlank() && releaseKeyPassword.isNotBlank()
val releaseStoreFile = layout.buildDirectory.file("secure/abbie-release.jks").get().asFile
if (releaseSigningReady && !releaseStoreFile.exists()) {
    releaseStoreFile.parentFile.mkdirs()
    releaseStoreFile.writeBytes(Base64.getDecoder().decode(releaseStoreBase64))
}

android {
    namespace = "com.spitech.abbie"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.spitech.abbie"
        minSdk = 26
        targetSdk = 33
        versionCode = 14
        versionName = "0.8.6"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    signingConfigs {
        if (releaseSigningReady) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }
    buildTypes {
        release {
            if (releaseSigningReady) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }
    testOptions { unitTests.isReturnDefaultValues = true }
}

dependencies {
    implementation("androidx.core:core-ktx:1.18.0")
    testImplementation("junit:junit:4.13.2")
}
