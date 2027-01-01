plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.baselineprofile)
}

// -Pstore=amazon: the copy for Amazon's Appstore, which updates it and so allows no updates from
// elsewhere (.github/workflows/appstore.yml, docs/appstore.md). Without it: the releases on GitHub.
val store = (project.findProperty("store") as String?).orEmpty()
require(store in setOf("", "amazon")) { "store is amazon or left out" } // English on purpose: a build setting's error

android {
    namespace = "dev.raven.tv"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "dev.raven.tv"
        minSdk = 24
        targetSdk = 36
        // CI sets these for releases (see .github/workflows/release.yml).
        versionCode = System.getenv("RAVEN_VERSION_CODE")?.toInt() ?: 1
        versionName = System.getenv("RAVEN_VERSION_NAME") ?: "0.1.0"
        buildConfigField("boolean", "FROM_STORE", (store.isNotEmpty()).toString())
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

    // Takes out what only the copy that updates itself needs.
    if (store == "amazon") sourceSets["release"].manifest.srcFile("src/appstore/AndroidManifest.xml")

    // Test fixtures shared with :mobile (fake server, sample artwork).
    sourceSets["test"].kotlin.srcDir("../testing/src")
    // Test helpers that need Android (Robolectric), for the two Android apps only.
    sourceSets["test"].kotlin.srcDir("../testing/android")
    sourceSets["test"].resources.srcDir("../testing/resources")

    testOptions {
        // Lets JVM tests touch android.os.Build fields without Robolectric.
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
        // Screenshot tests write PNGs to build/outputs/roborazzi (see ScreenshotTest).
        unitTests.all {
            it.systemProperty("roborazzi.test.record", "true")
            // -PtestShard=1|2|3: about a third of the tests each, so CI runs them on three machines
            // at once (build.yml). The screenshot tests are one class, so they're split by first
            // letter: 2 and 3 take the letters named here, 1 everything else (r and s, and every
            // other class), so no test is ever in none.
            (project.findProperty("testShard") as String?)?.let { shard ->
                val letters = mapOf("2" to "cflp", "3" to "abdeghijkmnoqtuvwxyz")
                it.filter {
                    isFailOnNoMatchingTests = false
                    when (shard) {
                        "1" -> letters.values.forEach { l -> l.forEach { c -> excludeTestsMatching("*.TvScreenshotTest.$c*") } }
                        in letters -> letters.getValue(shard).forEach { c -> includeTestsMatching("*.TvScreenshotTest.$c*") }
                        else -> error("testShard is 1, 2 or 3") // English on purpose: a build setting's error
                    }
                }
            }
            // SceneGalleryTest: -Pscenes=THEME,THEME draws those themes as pictures.
            (project.findProperty("scenes") as String?)?.let { s -> it.systemProperty("scenes", s) }
            (project.findProperty("sceneTimes") as String?)?.let { s -> it.systemProperty("sceneTimes", s) }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

// The baseline profile (generated on an emulator by :baselineprofile:tv, .github/workflows/
// baseline-profiles.yml, and checked in under src/release/generated) ships in release builds; never
// generated during an ordinary build.
baselineProfile {
    automaticGenerationDuringBuild = false
    dexLayoutOptimization = true
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    implementation(libs.androidx.profileinstaller)
    baselineProfile(project(":baselineprofile:tv"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.zxing.core)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.datastore.preferences)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.tv.material)
    implementation(libs.compose.material.icons)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui)
    implementation(libs.androidx.tvprovider)
    implementation(libs.androidx.work)

    implementation(project(":core-android"))
    implementation(project(":show-views"))
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    // StoreScreenshotsTest stands between the app and a real server.
    testImplementation(libs.ktor.client.okhttp)
    testImplementation(libs.media3.test.utils.robolectric)
    // The shared code's words (Compose resources) are read through an Android context, which the tests set.
    testImplementation("org.jetbrains.compose.components:components-resources:${libs.versions.compose.multiplatform.get()}")
    testImplementation(libs.roborazzi.compose)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}

// Robolectric's Android jar comes through Gradle (cached, retried); Robolectric then runs offline.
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

kotlin {
    compilerOptions {
        // tv-material keeps several stable-in-practice components (chips, tabs) marked experimental.
        optIn.add("androidx.tv.material3.ExperimentalTvMaterial3Api")
    }
}
