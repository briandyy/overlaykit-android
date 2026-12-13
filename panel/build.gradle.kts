plugins {
    id("com.android.library")
}

// A library, not an application: games depend on it and CI turns the compiled
// classes into a standalone dex with d8.
android {
    namespace = "dev.overlaykit.panel"
    compileSdk = 37

    defaultConfig {
        minSdk = 21
    }

    buildTypes {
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
