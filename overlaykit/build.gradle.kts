plugins {
    id("com.android.library")
}

android {
    namespace = "dev.overlaykit"
    compileSdk = 37 // Android 17

    defaultConfig {
        minSdk = 21 // Android 5.0 (lowest level the UI layer can support without a separate legacy UI)
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    // No AndroidX or third-party runtime dependencies: framework Views + WindowManager only.
    testImplementation("junit:junit:4.13.2")
    // Renders real Views to PNG on the JVM (visual review + screenshot regression).
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation("androidx.test:core:1.7.0")
}
