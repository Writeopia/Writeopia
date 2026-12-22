plugins {
    id("java-library")
    alias(libs.plugins.org.jetbrains.kotlin.jvm)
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

// The workspace interview: when a person creates a workspace, the cloud AI asks what it is for,
// one question at a time, then proposes its folders and template documents, which are created
// here. The AI routes mount it.
dependencies {
    implementation(project(":common:endpoints"))
    implementation(project(":writeopia_models"))
    implementation(project(":backend:core:connection"))
    implementation(project(":backend:core:genai_service"))
    // The parts it shares with the presentation interview.
    implementation(project(":backend:core:ai_interview"))
    // Creating the workspace it proposed: the workspace, its folders, documents and tutorials.
    implementation(project(":backend:core:database"))
    implementation(project(":backend:core:workspaces"))
    implementation(project(":backend:core:documents_data"))

    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)

    // SLF4J for logging (required by connection module's logger)
    implementation(libs.slf4j.api)

    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.mockk)
    testImplementation(libs.database.embedded.postgres)
    testImplementation(libs.database.hikaricp)
    testImplementation(libs.database.postgresql)
}
