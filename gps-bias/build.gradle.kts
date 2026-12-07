plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.qjt.gpsbias"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.qjt.gpsbias"
        minSdk = 21
        targetSdk = 33
        versionCode = 11
        versionName = "1.10"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    lint {
        // Sideloaded LSPosed module for the car head unit.
        disable += "ExpiredTargetSdkVersion"
    }
}

dependencies {
    implementation(libs.mmkv.static)
    compileOnly("de.robv.android.xposed:api:82")
    testImplementation(libs.junit)
}
