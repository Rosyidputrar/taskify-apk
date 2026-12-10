plugins {
    alias(libs.plugins.taskify.android.library)
    alias(libs.plugins.taskify.android.compose)
}

android {
    namespace = "com.rosyidputrar.taskify.feature.vps"
}

dependencies {
    api(projects.core.domain)
    implementation(projects.core.designsystem)
    implementation(projects.core.ui)
}
