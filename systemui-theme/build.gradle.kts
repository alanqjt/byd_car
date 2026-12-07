plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.alan.gps.systemuitheme"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.alan.gps.systemuitheme"
        minSdk = 32
        targetSdk = 32
        versionCode = 3
        versionName = "1.2"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    lint {
        // This LSPosed module is sideloaded on the verified Android 12L head unit.
        disable += "ExpiredTargetSdkVersion"
    }
}

dependencies {
    compileOnly("de.robv.android.xposed:api:82")
    testImplementation(libs.junit)
}
