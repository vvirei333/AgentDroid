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
        // Maven Central rate-limits GitHub Actions and this host (HTTP 429),
        // including Robolectric's large android-all jars. Fetch only that
        // group from a Maven Central mirror; everything else stays on Central.
        maven {
            url = uri("https://maven.aliyun.com/repository/central")
            content { includeGroup("org.robolectric") }
        }
        mavenCentral()
    }
}

rootProject.name = "AgentDroid"

include(":app")
include(":core:model")
include(":plugin:api")
include(":samples:plugin-echo")

val fsEnabled: String? = gradle.startParameter.projectProperties["agentdroid.fs"]
    ?: gradle.startParameter.systemPropertiesArgs["agentdroid.fs"]
val fsDefault = settingsDir.resolve("gradle.properties").let { f ->
    if (f.exists()) f.readLines().firstOrNull { it.startsWith("agentdroid.fs=") }?.substringAfter("=") else null
}
if ((fsEnabled ?: fsDefault ?: "true").toBoolean()) {
    include(":tools:fs")
}

// M6: :tools:termux is another OPTIONAL module (agentdroid.termux property).
// It depends on :tools:fs for SAF I/O — excluded together with it.
val termuxEnabled: String? = gradle.startParameter.projectProperties["agentdroid.termux"]
val termuxDefault = settingsDir.resolve("gradle.properties").let { f ->
    if (f.exists()) f.readLines().firstOrNull { it.startsWith("agentdroid.termux=") }?.substringAfter("=") else null
}
if ((termuxEnabled ?: termuxDefault ?: "true").toBoolean() &&
    (fsEnabled ?: fsDefault ?: "true").toBoolean()
) {
    include(":tools:termux")
}

// M7: :tools:accessibility is another OPTIONAL module (agentdroid.accessibility).
// Without it the APK has no accessibility service at all — the OS never lists
// AgentDroid under Accessibility, and no screen-reading code ships.
val a11yEnabled: String? = gradle.startParameter.projectProperties["agentdroid.accessibility"]
val a11yDefault = settingsDir.resolve("gradle.properties").let { f ->
    if (f.exists()) f.readLines().firstOrNull { it.startsWith("agentdroid.accessibility=") }?.substringAfter("=") else null
}
if ((a11yEnabled ?: a11yDefault ?: "true").toBoolean()) {
    include(":tools:accessibility")
}

