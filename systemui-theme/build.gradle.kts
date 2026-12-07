import java.util.Properties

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

    base {
        archivesName.set("${project.name}-v${defaultConfig.versionName}")
    }

    val signingDir = rootProject.file("signing")
    val signingPropsFile = signingDir.resolve("signing.properties")
    val releaseSigning = if (signingPropsFile.isFile) {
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
            if (releaseSigning != null) {
                signingConfig = releaseSigning
            }
        }
        getByName("release") {
            if (releaseSigning != null) {
                signingConfig = releaseSigning
            }
        }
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
