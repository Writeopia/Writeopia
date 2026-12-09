import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// The documents' tables (the repository package) and the tutorial documents a new workspace
// starts with: what auth needs from documents, without the AI, storage and search libraries
// of :backend:documents:documents, which re-exports this module.
plugins {
    id("java-library")
    alias(libs.plugins.org.jetbrains.kotlin.jvm)
    alias(libs.plugins.kotlinSerialization)
}
java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}
kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_21
    }
}

dependencies {
    implementation(project(":writeopia"))
    implementation(project(":writeopia_models"))
    implementation(project(":plugins:writeopia_serialization"))
    implementation(project(":tutorials"))
    implementation(project(":backend:core:database"))

    implementation(libs.kotlinx.serialization.json)
}
