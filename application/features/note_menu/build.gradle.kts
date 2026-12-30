import org.jetbrains.compose.compose
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("multiplatform")
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.multiplatform.compiler)
    alias(libs.plugins.ktlint)
}

kotlin {
    jvmToolchain(21)

    androidLibrary {
        namespace = "io.writeopia.note_menu"
        compileSdk {
            version = release(libs.versions.compileSdk.get().toInt()) {
                minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
            }
        }
        minSdk = libs.versions.minSdk.get().toInt()

        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_21)
        }

        withDeviceTestBuilder {
            sourceSetTreeName = "test"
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
            baseName = "WriteopiaFeaturesNoteMenu"
            isStatic = true
        }
    }

    sourceSets {
        val commonMain by getting {
            dependencies {
                implementation(project(":tutorials"))

                implementation(project(":writeopia"))
                implementation(project(":writeopia_ui"))
                implementation(project(":writeopia_models"))
                implementation(project(":plugins:writeopia_persistence_core"))
                implementation(project(":plugins:writeopia_export"))
                implementation(project(":plugins:writeopia_import_document"))
                implementation(project(":plugins:writeopia_serialization"))
                implementation(project(":plugins:writeopia_network"))

                implementation(project(":application:core:utils"))
                implementation(project(":application:core:models"))
                implementation(project(":application:core:common_ui"))
                implementation(project(":application:core:auth_core"))
                implementation(project(":application:core:persistence_bridge"))
                implementation(project(":application:core:theme"))
                implementation(project(":application:core:documents"))
                implementation(project(":application:core:resources"))
                implementation(project(":application:core:local_ai"))
                implementation(project(":application:core:local_presentations"))
                implementation(project(":application:core:ai_interview"))
                implementation(project(":application:core:design_system"))
                implementation(project(":application:core:ai"))
                implementation(project(":application:core:configuration"))
                implementation(project(":application:core:connection"))
                implementation(project(":application:core:forcegraph"))

                implementation(project(":application:features:account"))
                // The "+" menu's Presentation opens its assistant.
                implementation(project(":application:features:presentation_assistant"))

                //

                implementation(compose.runtime)
                implementation(compose.foundation)
                implementation(compose.material3)
                implementation(compose.components.uiToolingPreview)
                implementation(compose.components.resources)
                implementation(libs.kotlinx.serialization.json)
                implementation(libs.compose.navigation)
                implementation(libs.kotlinx.coroutines.core)
                implementation(libs.ktor.client.core)
                implementation(libs.material.icons.core)
                implementation(libs.lifecycle.viewmodel.compose)
            }
        }

        val androidMain by getting {
            dependencies {

                implementation(libs.coil.compose)
                implementation(libs.room.runtime)
            }
        }

        val androidDeviceTest by getting {
            dependencies {
                implementation(project(":application:core:common_ui_tests"))
                implementation(project(":application:core:theme"))
                implementation(project(":application:core:persistence_bridge"))
                implementation(project(":plugins:writeopia_persistence_room"))

                implementation(libs.kotlin.test)
                implementation(libs.androidx.espresso.core)

                implementation(libs.androidx.compose.test)
                implementation(project(":libraries:dbtest"))
                implementation(libs.room.runtime)
            }
        }

        val jvmMain by getting {
            dependencies {
            }
        }

        val jvmTest by getting {
            dependencies {
                implementation(libs.kotlin.test)
                implementation(libs.kotlinx.coroutines.test)
                implementation(libs.mockk)
                implementation(libs.ktor.client.mock)
                implementation(compose("org.jetbrains.compose.ui:ui-test-junit4"))
                implementation(compose.desktop.currentOs)
            }
        }

        iosMain.dependencies {
            implementation(libs.room.runtime)
        }
    }
}

// `-Pwr.screenshots=<dir>` saves the screens of AddMenuUiTest there.
tasks.withType<Test>().configureEach {
    providers.gradleProperty("wr.screenshots").orNull?.let { systemProperty("wr.screenshots", it) }
}
