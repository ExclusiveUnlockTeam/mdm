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
rootProject.name = "MDM-EU"
include(
    ":proto",
    ":devicepolicy",
    ":policy",
    ":kiosk",
    ":remote",
    ":oem",
    ":core",
    ":app",
)
