plugins {
    id("com.android.library")
    `maven-publish`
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

    publishing {
        singleVariant("release") {
            withSourcesJar()
        }
    }
}

// Published by JitPack from Git tags (see jitpack.yml and docs/getting-started.md).
// JitPack sets VERSION to the tag being built; local builds use a placeholder.
publishing {
    publications {
        register<MavenPublication>("release") {
            groupId = "com.github.briandyy"
            artifactId = "overlaykit"
            version = System.getenv("VERSION") ?: "local"
            afterEvaluate { from(components["release"]) }
            pom {
                name.set("OverlayKit")
                description.set("Floating control panels for Android, built on WindowManager and plain Views.")
                url.set("https://github.com/briandyy/overlaykit-android")
                licenses {
                    license {
                        name.set("MIT")
                        url.set("https://github.com/briandyy/overlaykit-android/blob/main/LICENSE")
                    }
                }
            }
        }
    }
}

dependencies {
    // No AndroidX or third-party runtime dependencies: framework Views + WindowManager only.
    testImplementation("junit:junit:4.13.2")
    // Renders real Views to PNG on the JVM (visual review + screenshot regression).
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation("androidx.test:core:1.7.0")
}
