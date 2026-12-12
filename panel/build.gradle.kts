plugins {
    id("com.android.application")
}

// This module exists only to produce panel dex files. The APK it builds is never
// installed; CI extracts classes*.dex from it and ships those instead.
android {
    namespace = "dev.overlaykit.panel"
    compileSdk = 37

    defaultConfig {
        applicationId = "dev.overlaykit.panel"
        minSdk = 21
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = false
        }
    }

    packaging {
        jniLibs {
            pickFirsts.add("**/libshadowhook.so")
        }
    }
}

dependencies {
    implementation(project(":overlaykit"))
    implementation(project(":engine"))
}
