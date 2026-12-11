plugins {
    alias(libs.plugins.taskify.android.library)
}

android {
    namespace = "com.rosyidputrar.taskify.core.ssh"
    defaultConfig {
        // JSch memakai refleksi; aturannya harus ikut ke setiap aplikasi yang memakainya.
        consumerProguardFiles("consumer-rules.pro")
    }
}

dependencies {
    api(projects.core.domain)
    implementation(libs.jsch)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.core.ktx)
}
