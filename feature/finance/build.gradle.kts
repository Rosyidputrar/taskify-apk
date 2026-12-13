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
    // ReminderGate: pengingat tagihan/berulang tidak boleh "aktif" tanpa izin notifikasi.
    implementation(projects.core.reminders)
    implementation(projects.feature.attachments)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.koin.bom))
    implementation(libs.koin.androidx.compose)
}
