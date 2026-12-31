@file:OptIn(ExperimentalWasmDsl::class)

import org.jetbrains.compose.compose
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// The presentation assistant (the "+" menu's Presentation): the person explains the presentation
// they want, the cloud AI asks what it still needs, then the presentation is made from its brief.
plugins {
    kotlin("multiplatform")
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.multiplatform.compiler)
    alias(libs.plugins.ktlint)
}

kotlin {
    jvmToolchain(21)

    androidLibrary {
        namespace = "io.writeopia.presentationassistant"
        compileSdk {
            version = release(libs.versions.compileSdk.get().toInt()) {
                minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
            }
        }
        minSdk = libs.versions.minSdk.get().toInt()

        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_21)
        }
    }

    jvm()

    js {
        browser()
        binaries.library()
    }

    wasmJs {
        browser()
        binaries.library()
    }

    listOf(
        iosArm64(),
        iosSimulatorArm64()
    ).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "WriteopiaFeaturesPresentationAssistant"
            isStatic = true
        }
    }

    sourceSets {
        val commonMain by getting {
            dependencies {
                implementation(project(":writeopia"))
                implementation(project(":writeopia_models"))
                implementation(project(":common:endpoints"))
                implementation(project(":plugins:writeopia_network"))
                implementation(project(":plugins:writeopia_serialization"))

                implementation(project(":application:core:utils"))
                implementation(project(":application:core:auth_core"))
                implementation(project(":application:core:theme"))
                implementation(project(":application:core:design_system"))
                implementation(project(":application:core:resources"))
                // The question logic and assistant screens it shares with the workspace assistant.
                implementation(project(":application:core:ai_interview"))
                // Makes the presentation from the brief (WebPresentationsApi).
                implementation(project(":application:core:documents"))
                // Runs the generation as an AI task, so it outlives the assistant.
                implementation(project(":application:core:local_ai"))
                implementation(project(":application:core:ai"))
                implementation(project(":application:core:configuration"))
                implementation(project(":application:core:local_presentations"))

                implementation(compose.runtime)
                implementation(compose.foundation)
                implementation(compose.material3)
                implementation(libs.kotlinx.coroutines.core)
                implementation(libs.kotlinx.serialization.json)
                implementation(libs.ktor.client.core)
                implementation(libs.lifecycle.viewmodel.compose)
            }
        }

        val jvmTest by getting {
            dependencies {
                implementation(libs.kotlin.test)
                implementation(libs.kotlinx.coroutines.test)
                implementation(libs.ktor.client.mock)
                implementation(libs.ktor.client.content.negotiation)
                implementation(libs.ktor.serialization.json)
                implementation(compose("org.jetbrains.compose.ui:ui-test-junit4"))
                implementation(compose.desktop.currentOs)
            }
        }
    }
}

// `-Pwr.screenshots=<dir>` saves the screens of PresentationAssistantScreenTest there.
tasks.withType<Test>().configureEach {
    providers.gradleProperty("wr.screenshots").orNull?.let { systemProperty("wr.screenshots", it) }
}
