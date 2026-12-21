plugins {
    alias(libs.plugins.taskify.android.library)
    alias(libs.plugins.taskify.android.compose)
}

android {
    namespace = "com.rosyidputrar.taskify.feature.finance"
}

dependencies {
    implementation(projects.feature.links)
    api(projects.core.data)
    implementation(projects.core.designsystem)
    implementation(projects.core.ui)
    // Ikon aplikasi asal untuk transaksi yang dicatat dari notifikasi.
    implementation(projects.core.device)
    implementation(projects.feature.attachments)
    // Scan struk → transaksi.
    implementation(libs.play.services.document.scanner)
    implementation(libs.play.services.text.recognition)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.koin.bom))
    implementation(libs.koin.androidx.compose)
}
