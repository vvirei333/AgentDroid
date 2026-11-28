// M1: only the app module is included. Optional modules (tools/termux,
// tools/accessibility) are added here when they exist — see ARCHITECTURE.md §2.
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

rootProject.name = "AgentDroid"
include(":app")
