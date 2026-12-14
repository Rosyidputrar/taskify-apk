plugins {
    alias(libs.plugins.taskify.android.library)
    alias(libs.plugins.kotlin.serialization)
}

/**
 * Kunci klien web YouTube (BotGuard) — PUBLIK, bukan rahasia pengguna. Default sama dengan
 * nilai yang sebelumnya hardcoded di `BotGuardTokenGenerator` (warisan ArchiveTune). Build tetap
 * jalan tanpa environment variable; override `YOUTUBE_BOTGUARD_API_KEY` hanya bila kunci perlu
 * diganti. Rotasi tetap membutuhkan rilis APK baru.
 */
val defaultBotGuardApiKey = "AIzaSyDyT5W0Jh49F30Pqqtyfdf7pDLFKLJoAnw"
val botGuardApiKey: String =
    providers
        .environmentVariable("YOUTUBE_BOTGUARD_API_KEY")
        .orNull
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?: defaultBotGuardApiKey
// Escape sebelum masuk Java string literal (kunci bisa berisi " atau \ saat override).
val botGuardApiKeyLiteral: String = "\"" + botGuardApiKey.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

android {
    namespace = "com.rosyidputrar.taskify.core.media"

    buildFeatures {
        // Kunci web publik YouTube (BotGuard) diekspos lewat BuildConfig, bukan literal di kode.
        buildConfig = true
    }

    defaultConfig {
        buildConfigField("String", "YOUTUBE_BOTGUARD_API_KEY", botGuardApiKeyLiteral)
    }
}

/** Dependensi `:core:innertube` untuk resolve stream direct (Tahap 3). */
dependencies {
    api(projects.core.data)
    api(projects.core.innertube)
    api(projects.core.youtubei)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.core.ktx)
    // C M-2: cookie/PoToken/dataSyncId di EncryptedSharedPreferences.
    implementation(libs.androidx.security.crypto)
    api(libs.androidx.media3.exoplayer)
    api(libs.androidx.media3.session)
    implementation(libs.androidx.media3.datasource.okhttp)
    implementation(libs.androidx.media3.database)
    implementation(platform(libs.koin.bom))
    implementation(libs.koin.android)

    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.ktor.client.mock)
}
