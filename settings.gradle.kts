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

rootProject.name = "zoom"

include(
    ":app",
    ":core:common",
    ":core:model",
    ":core:sign",
    ":core:designsystem",
    ":core:network",
    ":core:auth",
    ":core:control",
    ":core:blekey",
    ":core:bt",
    ":wear",
    ":core:wearsync",
)
