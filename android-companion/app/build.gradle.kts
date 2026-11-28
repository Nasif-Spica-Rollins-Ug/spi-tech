plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val signingStoreFile = providers.environmentVariable("ABBIE_SIGNING_STORE_FILE").orNull
val signingStorePassword = providers.environmentVariable("ABBIE_SIGNING_STORE_PASSWORD").orNull
val signingKeyAlias = providers.environmentVariable("ABBIE_SIGNING_KEY_ALIAS").orNull
val signingKeyPassword = providers.environmentVariable("ABBIE_SIGNING_KEY_PASSWORD").orNull

android {
    namespace = "com.spitech.abbie"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.spitech.abbie"
        minSdk = 29
        targetSdk = 29
        versionCode = 2
        versionName = "0.2.0"
    }
    signingConfigs {
        if (signingStoreFile != null && signingStorePassword != null &&
            signingKeyAlias != null && signingKeyPassword != null) {
            create("release") {
                storeFile = file(signingStoreFile)
                storePassword = signingStorePassword
                keyAlias = signingKeyAlias
                keyPassword = signingKeyPassword
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            if (signingStoreFile != null && signingStorePassword != null &&
                signingKeyAlias != null && signingKeyPassword != null) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
