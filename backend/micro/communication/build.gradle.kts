plugins {
    alias(libs.plugins.org.jetbrains.kotlin.jvm)
    alias(libs.plugins.ktor.framework)
}

application {
    mainClass.set("io.writeopia.api.communication.ApplicationKt")

    val isDevelopment: Boolean = project.ext.has("development")
    applicationDefaultJvmArgs = listOf("-Dio.ktor.development=$isDevelopment")
}

ktor {
    fatJar {
        archiveFileName.set("communication-all.jar")
    }
}

tasks.withType<Tar> {
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}

tasks.withType<Zip> {
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}

// Kept small on purpose: it runs as a GraalVM native image that Cloud Run scales to zero, so
// every dependency is start-up time and reachability metadata. No database, no JSON plugin.
dependencies {
    implementation(project(":backend:core:communication"))
    implementation(project(":backend:core:server"))
    implementation(project(":backend:core:connection"))

    implementation(libs.ktor.server.cio)
    implementation(libs.logback.classic)
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(libs.ktor.server.tests)
    testImplementation(libs.kotlin.test)
}
