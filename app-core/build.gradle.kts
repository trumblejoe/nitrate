// The app's own logic over :core that both platforms share: on-device stores, view models and,
// step by step, the app container. Android wires it up in :core-android, iOS in :ios-app.
// (Packages keep their dev.nitrate.android.* names from before the move.)
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

kotlin {
    android {
        namespace = "dev.nitrate.app"
        compileSdk { version = release(37) { minorApiLevel = 2 } }
        minSdk = 24
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
        // The shared code's words (Compose resources) are packaged as Android assets: without this the apps can't read them.
        androidResources { enable = true }
    }
    iosArm64()
    iosSimulatorArm64()
    // The Windows (and Linux/macOS) desktop app, Compose for Desktop on the JVM (:desktop).
    jvm("desktop") {
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    }

    compilerOptions {
        optIn.add("kotlin.uuid.ExperimentalUuidApi")
        optIn.add("kotlinx.cinterop.ExperimentalForeignApi")
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":core"))
            api(libs.androidx.datastore.preferences.core)
            implementation(libs.kotlinx.serialization.json)
            api(libs.androidx.lifecycle.viewmodel)
            implementation(libs.atomicfu)
            // Row art drawing (paths and DrawScope only), shared by both apps' decorative rows.
            implementation(compose.ui)
            // The shared code's words (core `Words`): composeResources/values/strings_shared.xml, read with Words.text().
            implementation(compose.runtime)
            implementation(compose.components.resources)
        }
        // Dispatchers.Main on the desktop is Swing's event thread.
        getByName("desktopMain").dependencies {
            api(libs.kotlinx.coroutines.swing)
        }
    }
}

// The shared code's words: Res.string.* in dev.nitrate.app.words.res, looked up by code (core `Words`).
compose.resources {
    packageOfResClass = "dev.nitrate.app.words.res"
    publicResClass = false
    generateResClass = always
}
