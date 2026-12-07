plugins {
    alias(libs.plugins.org.jetbrains.kotlin.jvm)
    alias(libs.plugins.ktor.framework)
    alias(libs.plugins.kotlinSerialization)
}
application {
    mainClass.set("io.writeopia.api.geteway.ApplicationKt")

    val isDevelopment: Boolean = project.ext.has("development")
    applicationDefaultJvmArgs = listOf("-Dio.ktor.development=$isDevelopment")
}

dependencies {
    implementation(project(":writeopia"))
    implementation(project(":writeopia_models"))

    implementation(project(":backend:core:auth"))
    implementation(project(":backend:core:workspaces"))
    implementation(project(":backend:core:ai"))
    implementation(project(":backend:core:genai_service"))
    implementation(project(":backend:core:database"))
    implementation(project(":backend:core:embeddings"))
    implementation(project(":backend:core:connection"))
    implementation(project(":backend:core:server"))
    implementation(project(":backend:documents:documents"))
    implementation(project(":backend:editor:api_editor_socket"))

    implementation(project(":plugins:writeopia_serialization"))

    implementation(project(":common:endpoints"))

    implementation(libs.ktor.server.cors)

    implementation(libs.ktor.server.websocket)
    implementation(libs.ktor.server.cio)
    implementation(libs.logback.classic)
    implementation(libs.ktor.client.logging)

    implementation(libs.ktor.server.content.negotiation)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.json)
    implementation(libs.ktor.server.swagger)

    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlin.coroutines.reactor)
    //

    implementation(libs.ktor.serialization.json)
    implementation(libs.kotlinx.coroutines.core)

    implementation(libs.sqldelight.jvm)
    runtimeOnly(libs.database.embedded.postgres)

    testImplementation(libs.ktor.server.tests)
    testImplementation(libs.kotlin.test)
    testImplementation(project(":tutorials"))
}

