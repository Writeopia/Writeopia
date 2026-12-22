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
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21
    }
}

dependencies {
    implementation(project(":plugins:writeopia_serialization"))
    implementation(project(":writeopia_models"))
    implementation(project(":backend:core:models"))
    implementation(project(":common:endpoints"))

    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.datetime)

    implementation(libs.ktor.server.auth)
    implementation(libs.ktor.server.auth.jwt)
    implementation(libs.ktor.serialization.json)

    implementation(project(":backend:core:database"))
    implementation(project(":backend:core:embeddings"))
    implementation(project(":backend:core:connection"))
    implementation(project(":backend:core:genai_service"))
    // The pictures the AI draws are stored with the user's other media.
    implementation(project(":backend:core:buckets"))
    implementation(project(":backend:core:typesafe_service"))
    // Reads equations in drawings and renders their LaTeX to pictures.
    implementation(project(":backend:core:equation"))
    // The interview of a person creating a workspace.
    implementation(project(":backend:core:workspace_assistant"))
    // The interview of a person creating a presentation from the "+" menu.
    implementation(project(":backend:core:presentation_assistant"))

    testImplementation(libs.ktor.server.tests)
    testImplementation(project(":tutorials"))
    testImplementation(libs.ktor.server.content.negotiation)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.mockk)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.database.embedded.postgres)
    testImplementation(libs.database.hikaricp)
    testImplementation(libs.database.postgresql)
}
