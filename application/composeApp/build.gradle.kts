import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("multiplatform")
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.multiplatform.compiler)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.ktlint)
}

kotlin {
    jvmToolchain(21)

    jvm {}

    androidLibrary {
        namespace = "io.writeopia.composeapp"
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

    listOf(
        iosArm64(),
        iosSimulatorArm64()
    ).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "ComposeApp"
            isStatic = true
        }
    }

    sourceSets {
        val commonMain by getting {
            dependencies {
                implementation(compose.runtime)
                implementation(compose.foundation)
                implementation(compose.material3)
                implementation(compose.ui)

                implementation(project(":writeopia_ui"))
                implementation(project(":writeopia"))
                implementation(project(":writeopia_models"))

                implementation(project(":application:core:persistence_sqldelight"))
                implementation(project(":application:core:utils"))
                implementation(project(":application:core:navigation"))
                implementation(project(":application:core:documents"))
                implementation(project(":application:core:connection"))
                implementation(project(":application:core:common_ui"))

                implementation(project(":plugins:writeopia_persistence_core"))
                implementation(project(":plugins:writeopia_serialization"))
                implementation(project(":plugins:writeopia_network"))

                implementation(project(":application:common_flows:wide_screen_common"))
                implementation(project(":application:core:persistence_bridge"))
                implementation(project(":application:core:auth_core"))
                implementation(project(":application:core:theme"))
                implementation(project(":application:core:models"))
                implementation(project(":application:core:resources"))
                implementation(project(":application:core:local_ai"))
                implementation(project(":application:features:documents_graph"))
                implementation(project(":application:features:note_menu"))
                implementation(project(":application:features:editor"))
                implementation(project(":application:features:account"))
                implementation(project(":application:features:search"))
                implementation(project(":application:features:global_shell"))
                implementation(project(":application:features:auth"))
                implementation(project(":application:features:drawing"))

                implementation(libs.room.runtime)

                implementation(libs.compose.navigation)
                implementation(libs.coil.compose)
            }
        }

        val jvmMain by getting {
            dependencies {
                implementation(project(":plugins:writeopia_persistence_core"))
                implementation(project(":application:core:models"))
                implementation(project(":application:core:genai"))
                implementation(project(":application:features:writing_agent"))
                implementation(project(":application:features:claude_code"))
                implementation(project(":application:core:local_presentations"))
                implementation(project(":application:features:update"))
                implementation(compose.desktop.currentOs)
            }
        }

        val androidMain by getting {
            dependencies {
                implementation(libs.ktor.client.logging)
                implementation(libs.activity.compose)
                implementation(libs.androidx.material3)
                implementation(libs.material)

                implementation(project(":application:core:resources"))
                implementation(project(":application:features:auth"))
            }
        }

        iosMain.dependencies {
            implementation(libs.ktor.client.darwin)
            implementation(project(":application:features:auth"))
        }
    }
}

compose.desktop {
    application {
        mainClass = "io.writeopia.desktop.MainDesktopKt"
        // Lets the app set its window class on Linux (setLinuxWindowClass), so the dock
        // shows the launcher's icon and name.
        jvmArgs("--add-opens=java.desktop/sun.awt.X11=ALL-UNNAMED")

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "Writeopia"
            packageVersion = "1.0.0"
            modules("java.sql", "jdk.httpserver")

            val iconsRoot = project.file("./src/jvmMain/resources/images")

            macOS {
                bundleID = "io.writeopia.notesApp"

                iconFile.set(iconsRoot.resolve("icon-mac.icns"))
                jvmArgs("-Dapple.awt.application.appearance=system")

                signing {
                    val providers = project.providers
                    sign.set(true)
                    identity.set(providers.environmentVariable("SIGN_IDENTITY"))
                }

                notarization {
                    val providers = project.providers
                    appleID.set(providers.environmentVariable("APPLE_ID_NOTARIZATION"))
                    password.set(providers.environmentVariable("NOTARIZATION_PASSWORD"))
                    teamID.set(providers.environmentVariable("APPSTORE_TEAM_ID"))
                }
            }

            linux {
                packageVersion = "0.47.0"
                iconFile.set(iconsRoot.resolve("icon-linux.png"))
                appCategory = "Office"
            }

            windows {
                packageVersion = "0.47.0"
                iconFile.set(iconsRoot.resolve("icon-windows.ico"))
            }
        }

        buildTypes.release {
            proguard {
                version.set("7.5.0")
                isEnabled = true
                configurationFiles.from("proguard-rules-desktop.pro")
            }
        }
    }
}
