plugins {
    alias(libs.plugins.application)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.multiplatform.compiler)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.baselineprofile)
    alias(libs.plugins.google.services) apply false
    alias(libs.plugins.firebase.crashlytics) apply false
}

// google-services.json isn't in the repository. Without it (pull requests, forks) the app builds
// with no Firebase configuration and crash reports stay off.
if (file("google-services.json").exists()) {
    apply(plugin = libs.plugins.google.services.get().pluginId)
    apply(plugin = libs.plugins.firebase.crashlytics.get().pluginId)

    // Debug builds don't send crash reports: io.writeopia.debug isn't an app of the Firebase
    // project, and this task would fail looking for it.
    tasks.matching { it.name == "processDebugGoogleServices" }.configureEach { enabled = false }
}

android {
    namespace = "io.writeopia"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }

    defaultConfig {
        val baseUrl = "https://writeopia.io"
        buildConfigField("String", "BASE_URL", "\"$baseUrl\"")

        applicationId = "io.writeopia"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 75
        versionName = "0.62.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            storeFile = file("../../upload-keystore.jks")
            storePassword = System.getenv("WR_ANDROID_SIGNING_STORE_PASSWORD")
            keyAlias = System.getenv("WR_ANDROID_SIGNING_KEY_ALIAS")
            keyPassword = System.getenv("WR_ANDROID_SIGNING_KEY_PASSWORD")
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            resValue("string", "app_name", "Writeopia Debug")
        }
        release {
            // Todo: Re enable the minification and fix R8 bugs
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules-android.pro"
            )
            // Falls back to debug signing when the release keys aren't available (local
            // builds), so the baseline profile can be generated on any machine.
            signingConfig = if (System.getenv("WR_ANDROID_SIGNING_STORE_PASSWORD") != null) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
            resValue("string", "app_name", "Writeopia")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    testOptions {
        managedDevices {
            localDevices {
                create("pixel7api33") {
                    device = "Pixel 7"
                    apiLevel = 33
                    systemImageSource = "aosp"
                }
            }
        }
    }

    buildFeatures {
        buildConfig = true
        resValues = true
    }
}

baselineProfile {
    // Profiles are generated on demand and checked in; don't regenerate on every release build.
    automaticGenerationDuringBuild = false
}

dependencies {
    baselineProfile(project(":application:baselineprofile"))
    implementation(libs.androidx.profileinstaller)

    implementation(project(":application:composeApp"))
    implementation(project(":writeopia_ui"))
    implementation(project(":writeopia"))
    implementation(project(":writeopia_models"))

    implementation(project(":application:core:persistence_room"))
    implementation(project(":application:core:persistence_bridge"))
    implementation(project(":application:core:utils"))
    implementation(project(":application:core:theme"))
    implementation(project(":application:core:models"))
    implementation(project(":application:core:documents"))
    implementation(project(":application:core:auth_core"))
    implementation(project(":application:core:genai"))
    implementation(project(":application:features:writing_agent"))
    implementation(project(":application:core:notifications"))

    implementation(project(":application:features:editor"))
    implementation(project(":application:features:note_menu"))
    implementation(project(":application:features:search"))

    implementation(project(":plugins:writeopia_persistence_room"))
    implementation(project(":plugins:writeopia_persistence_core"))
    implementation(project(":plugins:writeopia_network"))

    implementation(libs.room.runtime)

    implementation(compose.material3)
    implementation(compose.runtime)
    implementation(compose.foundation)

    implementation(libs.compose.navigation)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.ktor.client.logging)
    implementation(libs.activity.compose)
    implementation(libs.material)

    implementation(project.dependencies.platform(libs.firebase.bom))
    implementation(libs.firebase.crashlytics)

    testImplementation(kotlin("test-junit"))
}
