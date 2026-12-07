// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    base
    alias(libs.plugins.android.application) apply false
}

val sharedApksDir = layout.buildDirectory.dir("apks")

subprojects {
    plugins.withId("com.android.application") {
        val moduleName = name
        val stalePattern = Regex("^${Regex.escape(moduleName)}-.*\\.apk$")
        val collectReleaseTask = tasks.register<Copy>("collectReleaseApk") {
            val targetDir = sharedApksDir
            doFirst {
                targetDir.get().asFile.listFiles()
                    ?.filter { it.isFile && stalePattern.matches(it.name) }
                    ?.forEach { it.delete() }
            }
            from(layout.buildDirectory.dir("outputs/apk/release")) {
                include("*.apk")
            }
            into(sharedApksDir)
            rename { fileName ->
                fileName
                    .replace("-release.apk", ".apk")
                    .replace("-release-unsigned.apk", "-unsigned.apk")
            }
        }
        tasks.matching { it.name == "assembleRelease" }.configureEach {
            finalizedBy(collectReleaseTask)
        }

        tasks.matching { it.name == "clean" }.configureEach {
            if (this is Delete) {
                delete(fileTree(sharedApksDir) {
                    include("$moduleName-*.apk")
                })
            }
        }
    }
}
