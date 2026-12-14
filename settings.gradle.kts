enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

pluginManagement {
    includeBuild("build-logic")
    repositories {
        google()
        // Cermin Maven Central (host berbeda). Runner CI bersama sering kena HTTP 429 dari
        // repo.maven.apache.org; repo1.maven.org menyajikan isi yang sama.
        // Cermin Maven Central: GCS Google lebih tahan rate-limit runner bersama,
        // repo1 sebagai cadangan; mavenCentral() tetap untuk metadata terbaru.
        maven("https://maven-central.storage-download.googleapis.com/maven2")
        maven("https://repo1.maven.org/maven2")
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // Cermin Maven Central: GCS Google lebih tahan rate-limit runner bersama,
        // repo1 sebagai cadangan; mavenCentral() tetap untuk metadata terbaru.
        maven("https://maven-central.storage-download.googleapis.com/maven2")
        maven("https://repo1.maven.org/maven2")
        mavenCentral()
    }
}

rootProject.name = "taskify-apk"

include(":app")
include(":core:common")
include(":core:designsystem")
include(":core:domain")
include(":core:store")
include(":core:data")
include(":core:auth")
include(":core:reminders")
include(":feature:auth")
include(":feature:tasks")
include(":feature:calendar")
include(":core:ui")
include(":feature:journal")
include(":feature:notes")
include(":feature:finance")
include(":core:files")
include(":feature:attachments")
include(":feature:vault")
include(":core:sandi")
include(":feature:sandi")
include(":feature:files")
include(":feature:review")
include(":feature:links")
include(":feature:organize")
include(":core:media")
include(":core:innertube")
include(":core:youtubei")
include(":feature:media")
include(":core:device")
include(":feature:notifications")
include(":feature:wellbeing")
include(":core:ai")
include(":feature:ai")
