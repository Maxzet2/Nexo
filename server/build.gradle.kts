plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ktor.io)
    application
}

group = "ru.Maxzet2"
version = libs.versions.nexo.get()

dependencies {
    implementation(project(":server:core"))
    implementation(project(":server:business"))
    implementation(project(":server:persistence-postgres"))
    implementation(project(":server:inference-rpc"))
    implementation(project(":server:notifications-rpc"))
    implementation(libs.grpc.netty.shaded)
    implementation(libs.temporal.sdk)
    implementation(libs.coroutines.jdk8)
    implementation(libs.exposed.jdbc)

    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.cio)
    implementation(libs.ktor.server.content.negotiation)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.ktor.server.call.logging)
    implementation(libs.ktor.server.status.pages)
    implementation(libs.koin.core)
    implementation(libs.koin.ktor)
    implementation(libs.logback.classic)

    testImplementation(libs.kotlin.test.junit5)
    testImplementation(libs.exposed.jdbc)
    testImplementation(libs.exposed.kotlin.datetime)
    testImplementation(libs.h2)
    testImplementation(libs.ktor.server.test.host)
}

kotlin {
    jvmToolchain(
        libs.versions.jdk
            .get()
            .toInt(),
    )
}

tasks.test {
    useJUnitPlatform { excludeTags("compose") }
}

tasks.register<Test>("composeTest") {
    group = "verification"
    description = "Runs REST integration tests against a running Nexo Compose stack."
    testClassesDirs =
        sourceSets.test
            .get()
            .output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform { includeTags("compose") }
    outputs.upToDateWhen { false }
}

application {
    mainClass.set("ru.maxzet2.ApplicationKt")
}

ktor {
    fatJar { archiveFileName.set("app.jar") }
}

tasks.withType<com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar> {
    mergeServiceFiles()
}
