plugins {
    alias(libs.plugins.taskify.android.library)
    alias(libs.plugins.taskify.android.compose)
}

android {
    namespace = "com.rosyidputrar.taskify.feature.sandi"
}

dependencies {
    api(projects.core.data)
    implementation(projects.core.designsystem)
    implementation(projects.core.ui)
    api(projects.core.sandi)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.koin.bom))
    implementation(libs.koin.androidx.compose)
    // Impor 2FA: QR dibaca dari kamera (TakePicture) atau foto/galeri. Keduanya lewat
    // zxing-core yang sudah ter-bundle — tanpa Play Services / modul barcode_ui.
    implementation(libs.zxing.core)
    implementation(libs.androidx.core.ktx)
    testImplementation(libs.kotlinx.coroutines.test)
}
