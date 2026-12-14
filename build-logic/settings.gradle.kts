dependencyResolutionManagement {
    repositories {
        google()
        // Cermin Maven Central: GCS Google lebih tahan rate-limit runner bersama,
        // repo1 sebagai cadangan; mavenCentral() tetap untuk metadata terbaru.
        maven("https://maven-central.storage-download.googleapis.com/maven2")
        maven("https://repo1.maven.org/maven2")
        mavenCentral()
        gradlePluginPortal()
    }
    versionCatalogs {
        create("libs") {
            from(files("../gradle/libs.versions.toml"))
        }
    }
}

rootProject.name = "build-logic"
include(":convention")
