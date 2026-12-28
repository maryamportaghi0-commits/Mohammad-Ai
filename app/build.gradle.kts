plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "ai.mohammad.assistant"
    compileSdk = 35
    defaultConfig {
        // Separate application ID so Android installs this as a new app,
        // rather than treating it as an update to the earlier package.
        applicationId = "ai.mohammad.assistant.fresh"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.1"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
