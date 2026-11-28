// M3: `:tools:fs` is an OPTIONAL module — genuinely excluded from the build
// when the `agentdroid.fs` Gradle property is "false". The app discovers
// fs tools reflectively, so an APK built without the module has no file
// tools at all (verified: see docs/M3_REPORT.md).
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
include(":core:model")

val fsEnabled: String? = gradle.startParameter.projectProperties["agentdroid.fs"]
    ?: gradle.startParameter.systemPropertiesArgs["agentdroid.fs"]
val fsDefault = settingsDir.resolve("gradle.properties").let { f ->
    if (f.exists()) f.readLines().firstOrNull { it.startsWith("agentdroid.fs=") }?.substringAfter("=") else null
}
if ((fsEnabled ?: fsDefault ?: "true").toBoolean()) {
    include(":tools:fs")
}
