plugins {
    id("com.android.application") version "8.7.3"
    id("org.jetbrains.kotlin.android") version "2.0.21"
}
android {
    namespace = "local.xiaomitv.launcher"
    compileSdk = 34

    defaultConfig {
        applicationId = "local.xiaomitv.launcher"
        minSdk = 26
        targetSdk = 34
        versionCode = 9
        versionName = "0.6.2"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}
