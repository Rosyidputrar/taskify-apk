plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.roborazzi) apply false
    alias(libs.plugins.ktlint) apply false
}

subprojects {
    if (!buildFile.exists()) return@subprojects
    // Lint gaya Kotlin untuk modul nyata (bukan project kontainer `:core`/`:feature`). Baseline
    // per modul berisi utang lama; kode baru tetap harus bersih. Baseline dibuat/diperbarui dengan
    // `./gradlew ktlintGenerateBaseline`.
    apply(plugin = "org.jlleitschuh.gradle.ktlint")
    extensions.configure<org.jlleitschuh.gradle.ktlint.KtlintExtension> {
        android.set(true)
        baseline.set(layout.projectDirectory.file("ktlint-baseline.xml"))
        filter {
            exclude("**/build/**")
            // Gerbang lint fokus kode produksi. Sumber tes sering berisi eksperimen/DSL Compose
            // dan diperiksa lewat kompilasi + tes itu sendiri; mengecualikannya membuat gate CI
            // tidak rapuh oleh file tes yang sedang ditulis.
            exclude("**/src/test/**")
            exclude("**/src/androidTest/**")
            exclude("**/src/testFixtures/**")
        }
    }
    // `filter` di atas tidak selalu diterapkan ke source set tes oleh plugin Android, jadi
    // matikan task lint khusus tes secara eksplisit (production tetap diperiksa).
    tasks.matching {
        it.name.startsWith("runKtlintCheckOverTest") ||
            it.name.startsWith("runKtlintCheckOverAndroidTest") ||
            it.name.startsWith("ktlintTestSourceSetCheck") ||
            it.name.startsWith("ktlintTestDebugSourceSetCheck") ||
            it.name.startsWith("ktlintTestReleaseSourceSetCheck") ||
            it.name.startsWith("ktlintAndroidTestSourceSetCheck") ||
            it.name.startsWith("ktlintAndroidTestDebugSourceSetCheck") ||
            it.name.startsWith("ktlintAndroidTestReleaseSourceSetCheck") ||
            it.name.startsWith("ktlintTestFixturesSourceSetCheck")
    }.configureEach { enabled = false }
}
