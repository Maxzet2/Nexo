rootProject.name = "maxzet2KotlinPorject"

pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}

include("server", "inference-service", "notifications-service", "client")
project(":inference-service").projectDir = file("server/inference-service")
project(":notifications-service").projectDir = file("server/notifications-service")

include(
    ":server:core",
    ":server:business",
    ":server:persistence-postgres",
    ":server:inference-api",
    ":server:inference-triton",
    ":server:inference-rpc",
    ":server:notifications-rpc",
    ":server:tokenizer",
)
