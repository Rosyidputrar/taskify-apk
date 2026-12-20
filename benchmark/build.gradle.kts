import com.android.build.api.dsl.TestExtension

/**
 * Macrobenchmark (FrameTimingMetric) + generator baseline profile untuk :app build `benchmark`.
 * Dijalankan di emulator CI (.github/workflows/benchmark.yml) — butuh perangkat/emulator sungguhan.
 */
plugins {
    alias(libs.plugins.android.test)
}

configure<TestExtension> {
    // Paket APK uji HARUS berbeda dari paket aplikasi build benchmark (…taskify.benchmark).
    namespace = "com.rosyidputrar.taskify.macrobenchmark"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        // Macrobenchmark butuh API 28+; generator baseline profile tanpa root butuh API 33+.
        minSdk = 28
        targetSdk = libs.versions.targetSdk.get().toInt()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildTypes {
        create("benchmark") {
            isDebuggable = true
            signingConfig = getByName("debug").signingConfig
            matchingFallbacks += listOf("release")
        }
    }

    targetProjectPath = ":app"
    experimentalProperties["android.experimental.self-instrumenting"] = true
}

dependencies {
    implementation(libs.androidx.benchmark.macro)
    implementation(libs.androidx.uiautomator)
    implementation(libs.androidx.test.ext.junit)
    implementation(libs.androidx.test.runner)
}

androidComponents {
    // Hanya varian benchmark (menarget APK :app build benchmark).
    beforeVariants(selector().all()) { it.enable = it.buildType == "benchmark" }
}
