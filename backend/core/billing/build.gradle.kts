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
    implementation(project(":common:endpoints"))

    implementation(project(":backend:core:auth"))
    implementation(project(":backend:core:database"))
    implementation(project(":backend:core:pubsub"))
    implementation(project(":backend:core:locale"))
    implementation(project(":backend:core:connection"))

    implementation(libs.stripe.java)
    implementation(libs.ktor.server.auth.jwt)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.ktor.server.content.negotiation)
    implementation(libs.ktor.serialization.json)
    implementation(libs.ktor.server.cio)
    implementation(libs.ktor.client.core)

    testImplementation(libs.ktor.server.tests)
    testImplementation(libs.ktor.client.mock)
    testImplementation(libs.ktor.client.logging)
    testImplementation(libs.ktor.server.auth.jwt)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.database.embedded.postgres)
    testImplementation(libs.database.hikaricp)
    testImplementation(libs.database.postgresql)
}
