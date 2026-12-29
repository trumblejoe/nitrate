// Google's mirror of Maven Central comes before Maven Central itself, which answers 429 (too many
// requests) to busy machines such as GitHub's runners (Build downloads on four at once); Maven
// Central stays after it for anything the mirror hasn't copied yet.
val centralMirror = "https://maven-central.storage-download.googleapis.com/maven2/"

pluginManagement {
    // A newer R8 (it shrinks the release apps) than the Android Gradle plugin brings: 9.5.29, in 9.5.1 to 9.5.3, wrote
    // code Android refuses for Ktor's UDP sockets, so release apps found no servers or receivers on the network and
    // nothing said why. Remove this once the plugin brings 9.5.39 or later (tools/verify-apps.sh says whether it's right).
    buildscript {
        repositories { google() }
        dependencies { classpath("com.android.tools:r8:9.5.39") }
    }
    repositories {
        google()
        maven("https://maven-central.storage-download.googleapis.com/maven2/") { name = "MavenCentralMirror" }
        // Before Maven Central: Gradle stops at a refusal instead of trying the next repository.
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        maven(centralMirror) { name = "MavenCentralMirror" }
        mavenCentral()
    }
}

rootProject.name = "Raven"

// The build cache pays on GitHub, where setup-gradle carries it from run to run. In a working copy
// Gradle's up-to-date checks already skip what didn't change, and the local cache only grows
// (5–6 GB in a day of work here), so it's kept on CI only.
buildCache {
    local {
        isEnabled = System.getenv("CI") != null
    }
}
include(":core")
include(":app-core")
include(":core-android")
include(":tv")
include(":mobile")
include(":mobile-ui")
include(":show-views")
include(":ios-app")
include(":desktop")
include(":ffmpeg-decoder")
include(":ass-renderer")
include(":dovi-converter")
include(":baselineprofile:tv")
include(":baselineprofile:mobile")
include(":devicecheck")
