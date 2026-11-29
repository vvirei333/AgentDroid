import org.gradle.api.tasks.Copy
import org.gradle.api.tasks.testing.Test

// Top-level build file. Per-module configuration lives in each module.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
}

// Robolectric normally downloads its android-all jars from Maven Central at
// test runtime. GitHub Actions egress gets rate-limited (HTTP 429), which made
// every Robolectric test fail before it ran. Resolve the two SDK jars through
// Gradle (cached by setup-gradle) and run Robolectric in offline mode instead.
val robolectricApi28 = configurations.create("robolectricApi28") {
    isCanBeConsumed = false
    isCanBeResolved = true
}
val robolectricApi35 = configurations.create("robolectricApi35") {
    isCanBeConsumed = false
    isCanBeResolved = true
}
dependencies {
    robolectricApi28("org.robolectric:android-all-instrumented:9-robolectric-4913185-2-i7")
    robolectricApi35("org.robolectric:android-all-instrumented:15-robolectric-12650502-i7")
}
val robolectricDepsDir = layout.buildDirectory.dir("robolectric-deps")
val copyRobolectricDeps = tasks.register<Copy>("copyRobolectricDeps") {
    from(robolectricApi28)
    from(robolectricApi35)
    into(robolectricDepsDir)
}

subprojects {
    tasks.withType<Test>().configureEach {
        dependsOn(copyRobolectricDeps)
        systemProperty("robolectric.offline", "true")
        systemProperty("robolectric.dependency.dir", robolectricDepsDir.get().asFile.absolutePath)
    }
}