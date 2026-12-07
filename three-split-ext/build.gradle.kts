import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.tsx.extender"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.tsx.extender"
        minSdk = 29
        targetSdk = 34
        versionCode = 2
        versionName = "1.1"
    }

    base {
        archivesName.set("${project.name}-v${defaultConfig.versionName}")
    }

    val signingDir = rootProject.file("signing")
    val signingPropsFile = signingDir.resolve("signing.properties")
    val unifiedSigning = if (signingPropsFile.isFile) {
        val props = Properties().apply {
            signingPropsFile.inputStream().use(::load)
        }
        val ksFile = signingDir.resolve(props.getProperty("storeFile", "byd_car.p12").trim())
        val passFile = signingDir.resolve(props.getProperty("passwordFile", "password.txt").trim())
        if (ksFile.isFile && passFile.isFile) {
            val password = passFile.readText(Charsets.UTF_8).trim()
            signingConfigs.create("release") {
                storeFile = ksFile
                storeType = props.getProperty("storeType", "PKCS12").trim()
                storePassword = password
                keyAlias = props.getProperty("keyAlias", "byd-car-release").trim()
                keyPassword = password
            }
        } else {
            null
        }
    } else {
        null
    }

    buildTypes {
        getByName("debug") {
            if (unifiedSigning != null) {
                signingConfig = unifiedSigning
            }
        }
        getByName("release") {
            if (unifiedSigning != null) {
                signingConfig = unifiedSigning
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    lint {
        // Sideloaded LSPosed module for BYD DiLink 5.0 head unit.
        disable += "ExpiredTargetSdkVersion"
        disable += "QueryAllPackagesPermission"
    }
}

dependencies {
    compileOnly("de.robv.android.xposed:api:82")
    testImplementation(libs.junit)
}
