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
// one question at a time, until it can summarize it. The AI routes mount it.
dependencies {
    implementation(project(":common:endpoints"))
    implementation(project(":backend:core:connection"))
    implementation(project(":backend:core:genai_service"))

    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)

    // SLF4J for logging (required by connection module's logger)
    implementation(libs.slf4j.api)

    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.mockk)
}
