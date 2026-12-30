import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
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

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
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
