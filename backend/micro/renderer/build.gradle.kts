plugins {
    alias(libs.plugins.org.jetbrains.kotlin.jvm)
    alias(libs.plugins.ktor.framework)
    alias(libs.plugins.kotlinSerialization)
}

application {
    mainClass.set("io.writeopia.api.renderer.ApplicationKt")

    val isDevelopment: Boolean = project.ext.has("development")
    applicationDefaultJvmArgs = listOf("-Dio.ktor.development=$isDevelopment")
}

ktor {
    fatJar {
        archiveFileName.set("renderer-all.jar")
    }
}

// The fat jar runs on Cloud Run (linux/amd64): Playwright's drivers for the other platforms
// (about 150 MB each) stay out of it. Local runs and the tests use the full classpath.
tasks.named<Jar>("shadowJar") {
    exclude("driver/mac/**", "driver/mac-arm64/**", "driver/win32_x64/**", "driver/linux-arm64/**")
}

tasks.withType<Tar> {
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}

tasks.withType<Zip> {
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}

// The tests drive a real Chromium: installed once (only Chromium) before they run. The renderer
// itself never downloads browsers; the Docker image has them.
val installChromium by tasks.registering(JavaExec::class) {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.microsoft.playwright.CLI")
    // On CI (GitHub sets CI=true) also the system libraries Chromium needs, through sudo apt.
    args(listOfNotNull("install", "--with-deps".takeIf { System.getenv("CI") == "true" }, "chromium"))
}

tasks.withType<Test> {
    dependsOn(installChromium)
    maxParallelForks = 1
}

dependencies {
    // Only the shared request and response: this service holds no credentials and no database.
    implementation(project(":backend:core:models"))

    implementation(libs.playwright)

    implementation(libs.ktor.server.cio)
    implementation(libs.ktor.server.content.negotiation)
    implementation(libs.ktor.serialization.json)
    implementation(libs.logback.classic)
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(libs.ktor.server.tests)
    testImplementation(libs.kotlin.test)
}
