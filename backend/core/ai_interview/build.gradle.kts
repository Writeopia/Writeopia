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

// What the AI interviews have in common (the workspace assistant, the presentation assistant): the
// checks of a request, reading a question with its options from the model's JSON, and asking the
// model once more when its answer can't be read.
dependencies {
    implementation(project(":common:endpoints"))
    implementation(project(":backend:core:connection"))
    api(project(":backend:core:genai_service"))

    implementation(libs.kotlinx.coroutines.core)
    api(libs.kotlinx.serialization.json)

    implementation(libs.slf4j.api)

    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
}
