plugins {
    id("com.android.library")
}

// ShadowHook ships arm64-v8a and armeabi-v7a only. x86 stubs are added later with a
// different backend, so the engine currently builds for ARM only.
val supportedAbis = listOf("arm64-v8a", "armeabi-v7a")
val targetAbi = providers.gradleProperty("targetAbi").orNull
require(targetAbi == null || targetAbi in supportedAbis) {
    "Unsupported targetAbi '$targetAbi'. Choose one of: ${supportedAbis.joinToString()}"
}

android {
    namespace = "dev.overlaykit.engine"
    compileSdk = 37
    ndkVersion = "27.3.13750724"

    buildFeatures {
        prefab = true
    }

    defaultConfig {
        minSdk = 21
        consumerProguardFiles("consumer-rules.pro")

        ndk {
            abiFilters.addAll(targetAbi?.let { listOf(it) } ?: supportedAbis)
        }
    }

    buildTypes {
        debug {
            externalNativeBuild.cmake.arguments.add("-DENGINE_FIXTURE_ACCESSORS=ON")
        }
        release {
            externalNativeBuild.cmake.arguments.add("-DENGINE_FIXTURE_ACCESSORS=OFF")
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
    implementation("com.bytedance.android:shadowhook:2.0.1")
}
