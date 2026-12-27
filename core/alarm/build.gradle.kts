plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.jover.alarm.core.alarm"
    compileSdk = libs.versions.compileSdk.get().toInt()
    defaultConfig { minSdk = libs.versions.minSdk.get().toInt() }
}

dependencies {
    api(libs.kotlinx.coroutines.core)
}
