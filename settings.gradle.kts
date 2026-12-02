pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "Nitrate"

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
