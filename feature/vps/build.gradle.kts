plugins {
    alias(libs.plugins.taskify.android.library)
    alias(libs.plugins.taskify.android.compose)
}

android {
    namespace = "com.rosyidputrar.taskify.feature.vps"
}

dependencies {
    api(projects.core.domain)
    api(projects.core.data)
    implementation(projects.core.ssh)
    implementation(libs.androidx.webkit)
    implementation(projects.core.designsystem)
    implementation(projects.core.ui)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.koin.bom))
    implementation(libs.koin.androidx.compose)
    testImplementation(libs.kotlinx.coroutines.test)
}
