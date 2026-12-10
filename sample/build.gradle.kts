plugins {
    id("com.android.application")
}

android {
    namespace = "dev.overlaykit.sample"
    compileSdk = 37
    // Use the same NDK as :engine so APK packaging can find llvm-strip.
    ndkVersion = "27.3.13750724"

    defaultConfig {
        applicationId = "dev.overlaykit.sample"
        minSdk = 21    // Android 5.0
        targetSdk = 37 // Android 17
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            ndk.debugSymbolLevel = "NONE"
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Debug-signed so the release build can be installed for profiling. Replace for distribution.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    implementation(project(":overlaykit"))
    implementation(project(":engine"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16")
}
