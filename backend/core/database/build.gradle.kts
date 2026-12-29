plugins {
    id("java-library")
    alias(libs.plugins.org.jetbrains.kotlin.jvm)
    alias(libs.plugins.sqldelight)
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
    implementation(project(":writeopia"))
    implementation(project(":writeopia_models"))
    implementation(project(":plugins:writeopia_serialization"))

    implementation(libs.ktor.client.logging)

    api(libs.sqldelight.jdbc.driver)
    implementation(libs.database.hikaricp)
    implementation(libs.database.postgresql)
    implementation(libs.postgres.socket.factory)
    // Debug mode only (WRITEOPIA_DEBUG_MODE, tests): it bundles PostgreSQL binaries for four
    // platforms, ~78 MB of every service image. Modules that run debug mode add it themselves.
    compileOnly(libs.database.embedded.postgres)

    implementation(libs.kotlinx.serialization.json)
    //

    testImplementation(libs.kotlin.test)
    testImplementation(libs.database.embedded.postgres)
    // FlywaySchemaTest: the production migrations (backend/db/migrations) against the schema.
    testImplementation(libs.flyway.core)
    testImplementation(libs.flyway.database.postgresql)
}

val flywayMigrations = rootProject.layout.projectDirectory.dir("backend/db/migrations")

tasks.test {
    inputs.dir(flywayMigrations).withPropertyName("flywayMigrations")
    systemProperty("writeopia.flyway.migrations", flywayMigrations.asFile.absolutePath)
}

sqldelight {
    databases {
        create("WriteopiaDbBackend") {
            packageName.set("io.writeopia.sql")
            dialect(libs.sqldelight.dialect.postgres)
        }
    }
}

