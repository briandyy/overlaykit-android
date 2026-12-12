plugins {
    id("com.android.application")
}

android {
    namespace = "dev.overlaykit.target"
    compileSdk = 37
    ndkVersion = "27.3.13750724"

    defaultConfig {
        applicationId = "dev.overlaykit.target"
        minSdk = 21
        targetSdk = 37
        ndk {
            abiFilters.addAll(listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86"))
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
}

dependencies {
    implementation(project(":overlaykit"))
    implementation(project(":engine"))
}
