pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "Complete-Privacy"
include(":app")
// Tests only: a tiny app that records from the mic, so the emulator tests have
// "another app" to catch. Never released.
include(":fakerecorder")
