plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.overlaymanager.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.overlaymanager.app"
        // minSdk 19 = Android 4.4 (KitKat). This is also the current floor
        // supported by the AndroidX libraries used below, so no library
        // downgrades were needed. Animated-GIF playback uses the platform's
        // AnimatedImageDrawable on API 28+, and falls back to the legacy
        // android.graphics.Movie API (present since API 1) on everything
        // older, including API 19 - see OverlayMediaView.kt.
        minSdk = 19
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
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
    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        viewBinding = false
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    // No image-loading library (Glide/Coil) on purpose - we use the platform's
    // BitmapFactory + AnimatedImageDrawable (API 28+) exactly like the original
    // exe relies only on GDI+.
}
