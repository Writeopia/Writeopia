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

// The presentation interview: the person explains the presentation they want, the cloud AI asks
// what it still needs to know, one question at a time, and sums it up as a brief, which the
// documents service turns into a web presentation. The AI routes mount it.
dependencies {
    implementation(project(":common:endpoints"))
    implementation(project(":backend:core:connection"))
    implementation(project(":backend:core:genai_service"))
    implementation(project(":backend:core:ai_interview"))

    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.slf4j.api)

    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
}
