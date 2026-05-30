plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.fivegguard"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.fivegdropmonitor"
        minSdk = 29
        targetSdk = 34
        // Bumped for the store update compliance
        versionCode = 1
        versionName = "1.0.0"
    }

    // Configure the professional Release Signing Keystore
    signingConfigs {
        create("release") {
            // Points to the keystore file you generated in the project root directory
            storeFile = file("../5gguard-release.jks")
            storePassword = "changeit"
            keyAlias = "5gguard-key"
            keyPassword = "changeit"

            enableV1Signing = true
            enableV2Signing = true
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            // PROFESSIONAL SIGNING: Use the release keystore to sign the optimized release APK
            signingConfig = signingConfigs.getByName("release")
            
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isDebuggable = true
            applicationIdSuffix = ".debug"
        }
    }

    buildFeatures {
        viewBinding = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("com.google.android.material:material:1.11.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("androidx.lifecycle:lifecycle-service:2.7.0")
    implementation("androidx.preference:preference-ktx:1.2.1")
}