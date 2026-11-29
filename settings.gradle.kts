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
