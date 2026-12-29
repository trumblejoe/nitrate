// Android phone/tablet app: the activity, application and manifest around the screens in
// :mobile-ui (shared with iOS through Compose Multiplatform).
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.baselineprofile)
}

android {
    namespace = "dev.raven.mobile"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "dev.raven.app"
        minSdk = 24
        targetSdk = 36
        // CI sets these for releases (see .github/workflows/release.yml).
        versionCode = System.getenv("RAVEN_VERSION_CODE")?.toInt() ?: 1
        versionName = System.getenv("RAVEN_VERSION_NAME") ?: "0.1.0"
    }

    signingConfigs {
        // The release key comes from CI secrets. Every release must use the same key, or
        // Android refuses to install it over the previous one.
        System.getenv("RAVEN_KEYSTORE_FILE")?.let { path ->
            create("release") {
                storeFile = file(path)
                storePassword = System.getenv("RAVEN_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("RAVEN_KEY_ALIAS")
                keyPassword = System.getenv("RAVEN_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            // Without the CI key (local builds), sign with the debug key so the APK still installs.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            // Dev builds signed with the public dev key get their own ID (see signing/README.md).
            System.getenv("RAVEN_APP_ID_SUFFIX")?.let { applicationIdSuffix = it }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    // The shared words' file stays uncompressed in the app: each entry is read from its place in it, on the
    // main thread, and compressed, everything before that place is unpacked first, every time.
    androidResources { noCompress += "cvr" }

    compileOptions {
        // Readium (EPUB books) uses newer Java library parts than older Android versions have.
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // Test fixtures shared with :tv (fake server, sample artwork).
    sourceSets["test"].kotlin.srcDir("../testing/src")
    // Test helpers that need Android (Robolectric), for the two Android apps only.
    sourceSets["test"].kotlin.srcDir("../testing/android")
    sourceSets["test"].resources.srcDir("../testing/resources")

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
        // Screenshot tests write PNGs to build/outputs/roborazzi (see ScreenshotTest).
        unitTests.all {
            it.systemProperty("roborazzi.test.record", "true")
            // -PtestShard=1|2: about half of the tests each, so CI runs them on two machines at once
            // (build.yml). The screenshot tests are one class, so they're split by first letter: 2
            // takes the letters named here, 1 everything else, so no test is ever in neither.
            (project.findProperty("testShard") as String?)?.let { shard ->
                val second = "dlpsw"
                it.filter {
                    isFailOnNoMatchingTests = false
                    when (shard) {
                        "1" -> second.forEach { c -> excludeTestsMatching("*.ScreenshotTest.$c*") }
                        "2" -> second.forEach { c -> includeTestsMatching("*.ScreenshotTest.$c*") }
                        else -> error("testShard is 1 or 2") // English on purpose: a build setting's error
                    }
                }
            }
        }
    }
}

// The baseline profile (generated on an emulator by :baselineprofile:mobile, .github/workflows/
// baseline-profiles.yml, and checked in under src/release/generated) ships in release builds; never
// generated during an ordinary build.
baselineProfile {
    automaticGenerationDuringBuild = false
    dexLayoutOptimization = true
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    implementation(libs.androidx.profileinstaller)
    baselineProfile(project(":baselineprofile:mobile"))
    implementation(project(":mobile-ui"))
    implementation(project(":core-android"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.media3.ui)
    implementation(libs.media3.session)
    implementation(libs.coil.compose)
    implementation(libs.glance.appwidget)
    implementation(libs.glance.material3)
    implementation(libs.coil.network.okhttp)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.androidx.work)
    testImplementation(libs.junit)
    testImplementation(project(":show-views"))
    testImplementation(libs.robolectric)
    testImplementation(libs.glance.appwidget.testing)
    testImplementation(libs.media3.test.utils.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    // The shared screens' strings (Compose resources) are read through an Android context, which the tests set.
    testImplementation("org.jetbrains.compose.components:components-resources:${libs.versions.compose.multiplatform.get()}")
    debugImplementation(libs.compose.ui.test.manifest)
}

// Robolectric normally downloads its Android jar at test time, with no retries. Let Gradle fetch
// it (cached, retried) and run Robolectric offline against that copy instead.
val robolectricAndroid: Configuration by configurations.creating
dependencies {
    robolectricAndroid("org.robolectric:android-all-instrumented:15-robolectric-13954326-i7")
}
val robolectricDeps = layout.buildDirectory.dir("robolectric-deps")
val copyRobolectricDeps by tasks.registering(Copy::class) {
    from(robolectricAndroid)
    into(robolectricDeps)
}
tasks.withType<Test>().configureEach {
    dependsOn(copyRobolectricDeps)
    systemProperty("robolectric.offline", "true")
    systemProperty("robolectric.dependency.dir", robolectricDeps.get().asFile.absolutePath)
}
