plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "com.jover.alarm"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.jover.alarm"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 10
        versionName = "0.10.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Keep emulator tests that require an empty database separate from personal alarms.
    if (providers.gradleProperty("isolatedTests").isPresent) {
        buildTypes.getByName("debug").applicationIdSuffix = ".uitest"
    }

    buildFeatures { compose = true }
}

dependencies {
    implementation(project(":core:alarm"))
    implementation(libs.androidx.lifecycle.compose)
    implementation(project(":core:designsystem"))
    implementation(project(":feature:alarms"))
    implementation(platform(libs.compose.bom))
    implementation(libs.androidx.activity.compose)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.material3)
    debugImplementation(libs.compose.test.manifest)

    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.androidx.test.runner)
    // Compose UI Test pulls in Espresso 3.5.0, which fails on API 37.
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.compose.ui.test)
}
