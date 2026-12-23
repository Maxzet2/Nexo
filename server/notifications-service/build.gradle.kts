plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

dependencies {
    implementation(project(":server:notifications-rpc"))
    implementation(libs.grpc.netty.shaded)
    implementation(libs.coroutines.core)
    implementation(libs.h2)
    testImplementation(libs.kotlin.test.junit5)
}

kotlin {
    jvmToolchain(
        libs.versions.jdk
            .get()
            .toInt(),
    )
}

application {
    mainClass.set("ru.maxzet2.notifications.NotificationsApplicationKt")
}

tasks.test {
    useJUnitPlatform()
}
