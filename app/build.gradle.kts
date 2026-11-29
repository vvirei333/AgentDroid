import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// Release signing is read from keystore.properties (git-ignored). CI writes
// the same file from GitHub secrets; without it the build falls back to the
// debug key so contributors can still build.
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}

android {
    namespace = "app.agentdroid"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.agentdroid"
        minSdk = 26
        targetSdk = 35
        versionCode = 12
        versionName = "0.1.11"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (keystorePropertiesFile.exists()) {
            create("release") {
                storeFile = file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.findByName("release")
                ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources {
            // UniFFI/JNA metadata and Rust crates can conflict on META-INF
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }

    sourceSets {
        getByName("androidTest").assets.srcDir("$projectDir/schemas")
    }
}

// Room schema export feeds the migration tests (androidTest assets) and makes
// every schema change reviewable in git.
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    // Optional module wiring: :tools:fs is included only when the settings
    // script includes it (agentdroid.fs property). The app resolves fs tools
    // reflectively, so a build without the module has no file tools.
    implementation(project(":core:model"))
    implementation(project(":plugin:api"))
    if (findProject(":tools:fs") != null) {
        implementation(project(":tools:fs"))
    }
    if (findProject(":tools:termux") != null) {
        implementation(project(":tools:termux"))
    }
    if (findProject(":tools:accessibility") != null) {
        implementation(project(":tools:accessibility"))
    }

    // UniFFI generated bindings live in src/main/java/uniffi/agentdroid_ffi
    // (generated from rust/, committed per ARCHITECTURE.md).
    implementation(libs.jna) { artifact { type = "aar" } }

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.kotlinx.coroutines.android)

    coreLibraryDesugaring(libs.desugar.jdk.libs)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.room.testing)

    debugImplementation(libs.compose.ui.tooling)
}
// The plugin execution tests bind the sample plugin. Installing it as part of
// the connected-test task keeps device runs (and CI) self-contained without
// requiring an extra adb step.
tasks.matching { it.name == "connectedDebugAndroidTest" }.configureEach {
    dependsOn(":samples:plugin-echo:installDebug")
}
