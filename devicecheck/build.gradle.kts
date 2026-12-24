// The checks that work Nitrate on an emulator or a real TV (docs/features/device-tests.md): a small app
// that is its own instrumentation, so it drives the installed Nitrate from outside with the remote's
// keys, whatever key or shrinking that build has. Built and published by
// .github/workflows/device-tests.yml; installed and started by tools/device-tests/.
plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "dev.nitrate.devicecheck"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "dev.nitrate.devicecheck"
        minSdk = 28
        targetSdk = 36
        versionCode = System.getenv("NITRATE_VERSION_CODE")?.toInt() ?: 1
        versionName = System.getenv("NITRATE_VERSION_NAME") ?: "0.1.0"
    }

    // Always the public dev key (signing/README.md), so each build installs over the last.
    signingConfigs {
        getByName("debug") {
            storeFile = rootProject.file("signing/dev.jks")
            storePassword = "nitrate-dev"
            keyAlias = "nitrate-dev"
            keyPassword = "nitrate-dev"
        }
    }

    // What the baseline profiles use too (baselineprofile/): the remote and touch, the ways through each app, its words.
    sourceSets.getByName("main").kotlin.directories.add("src/shared/java")

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Only ever built as debug: a release build would strip the tests nothing in the app calls.
    androidComponents.beforeVariants(androidComponents.selector().withBuildType("release")) { it.enable = false }
}

dependencies {
    implementation(libs.androidx.test.junit)
    implementation(libs.androidx.test.runner)
    implementation(libs.androidx.uiautomator)
    testImplementation(libs.junit)
    testImplementation("org.json:json:20240303")
}
