// Generates :tv's baseline profile (the code Android compiles ahead of time, so the app starts
// and scrolls faster) by driving the release build on an emulator: .github/workflows/baseline-profiles.yml.
plugins {
    alias(libs.plugins.android.test)
    alias(libs.plugins.baselineprofile)
}

android {
    namespace = "dev.nitrate.baselineprofile.tv"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        minSdk = 28
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // The device checks' remote and ways through the app, so both find their way alike.
    sourceSets.getByName("main").kotlin.directories.add("../../devicecheck/src/shared/java")

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    targetProjectPath = ":tv"
}

// On the emulator CI starts (a connected device), not a Gradle-managed one.
baselineProfile {
    useConnectedDevices = true
}

dependencies {
    implementation(libs.androidx.test.junit)
    implementation(libs.androidx.uiautomator)
    implementation(libs.androidx.benchmark.macro)
}
