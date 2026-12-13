plugins {
    alias(libs.plugins.taskify.android.library)
    alias(libs.plugins.taskify.android.compose)
}

android {
    namespace = "com.rosyidputrar.taskify.core.ui"
}

/** Komponen UI bersama yang butuh model domain/store: editor Markdown, pemilih tag & tanggal. */
dependencies {
    api(projects.core.designsystem)
    api(projects.core.store)
    // Gambar inline di pratinjau Markdown (blok ![alt](url)) dimuat dengan Coil.
    implementation(libs.coil.compose)
    // EditorMedia: unggah gambar/audio sebagai lampiran (AttachmentManager).
    implementation(projects.core.files)
    // Menu "Sematkan ke Hari ini" mengambil repositori pintasan dari Koin bila ada (tes tanpa Koin → disembunyikan).
    implementation(platform(libs.koin.bom))
    implementation(libs.koin.androidx.compose)
    testImplementation(libs.kotlinx.coroutines.test)
}
