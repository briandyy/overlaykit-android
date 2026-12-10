// AGP 9.x compiles Kotlin itself ("built-in Kotlin"), so no separate Kotlin plugin is applied.
// AGP 9.4 supports compileSdk up to API 37 (Android 17) and needs Gradle 9.6+ and JDK 17+.
plugins {
    id("com.android.application") version "9.4.1" apply false
    id("com.android.library") version "9.4.1" apply false
}
