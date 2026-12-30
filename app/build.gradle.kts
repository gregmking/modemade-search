import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.baselineprofile)
    // SDK levels, skins, build types and checkSkinIsolation: see modemade-ui/build-logic.
    id("modemade.app")
}

android {
    namespace = "com.gregmking.modemade.search"

    defaultConfig {
        applicationId = "com.gregmking.modemade.search"
        versionName = "0.1.0"
        versionCode = 1
    }

    testOptions {
        unitTests.all {
            it.maxParallelForks = 2
            val skin = if ("Nothing" in it.name) "nothing" else "material"
            it.systemProperty("skin", skin)
            // The drawn screens come back with a cached result.
            val screens = layout.buildDirectory.dir("screens/$skin")
            it.outputs.dir(screens)
            it.systemProperty("screens", screens.get().asFile.path)
        }
    }
}

// Recorded by the :baselineprofile module and committed, one per skin. Builds use the committed files.
baselineProfile {
    // Lays out the dex files so the classes startup needs load first.
    dexLayoutOptimization = true
    // Only the recorded build has it.
    filter { exclude("com.gregmking.modemade.search.ProfileKey") }
}

// Without a key there is only the page that asks for one, so the build the profiles are recorded with gets a made-up one.
androidComponents.onVariants(androidComponents.selector().withBuildType("nonMinifiedRelease")) {
    it.sources.manifests.addStaticManifestFile("src/profile/AndroidManifest.xml")
    it.sources.kotlin?.addStaticSourceDirectory("src/profile/java")
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.profileinstaller)
    baselineProfile(project(":baselineprofile"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
