// THROWAWAY link speed test. Debug builds only.
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.firestarterpro.metroplexpals.spike"
    compileSdk = 36
    // The Data Layer only connects apps with the same id and the same signing key as the watch's.
    defaultConfig { applicationId = "com.firestarterpro.metroplexpals"; minSdk = 30; targetSdk = 36; versionCode = 1; versionName = "spike" }
    buildTypes { debug { applicationIdSuffix = ".demo" } }
    sourceSets["main"].java.srcDir("shared")
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies { implementation("com.google.android.gms:play-services-wearable:20.0.1") }
