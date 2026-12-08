import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("java-library")
    alias(libs.plugins.org.jetbrains.kotlin.jvm)
    alias(libs.plugins.ktor.framework)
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

// This module is a library, not an application.
// Disable shadowJar since there's no main class.
tasks.named("shadowJar") {
    enabled = false
}

dependencies {
    // The tables and the tutorials, split out so auth can use them without this module.
    api(project(":backend:documents:documents_data"))
    implementation(project(":writeopia"))
    implementation(project(":writeopia_models"))
    implementation(project(":plugins:writeopia_serialization"))
    implementation(project(":plugins:writeopia_import_document"))
    implementation(project(":plugins:writeopia_export"))
    implementation(project(":tutorials"))

    implementation(project(":common:endpoints"))
    implementation(project(":backend:core:database"))
    implementation(project(":backend:core:embeddings"))
    implementation(project(":backend:core:connection"))
    implementation(project(":backend:core:auth"))
    implementation(project(":backend:core:workspaces"))
    implementation(project(":backend:core:models"))
    implementation(project(":backend:core:buckets"))
    implementation(project(":backend:core:genai_service"))
    implementation(project(":backend:core:pubsub"))

    //

    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.cio)

    implementation(libs.ktor.server.auth)
    implementation(libs.ktor.server.auth.jwt)

    testImplementation(libs.kotlin.test)
    testImplementation(libs.mockk)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.database.embedded.postgres)
    testImplementation(libs.database.hikaricp)
    testImplementation(libs.database.postgresql)
}
