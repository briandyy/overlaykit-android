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
        // The engine ships ShadowHook, which has no x86 build.
        ndk {
            abiFilters.addAll(listOf("arm64-v8a", "armeabi-v7a"))
        }
    }

    // The prefab dependency and the engine's own jniLibs both carry this file.
    packaging {
        jniLibs {
            pickFirsts.add("**/libshadowhook.so")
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
    implementation(project(":panel"))
}
