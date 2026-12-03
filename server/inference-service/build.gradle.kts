plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

dependencies {
    implementation(project(":server:core"))
    implementation(project(":server:inference-api"))
    implementation(project(":server:inference-rpc"))
    implementation(project(":server:inference-triton"))
    implementation(project(":server:tokenizer"))
    implementation(libs.grpc.netty.shaded)
    implementation(libs.mcp.sdk)
    implementation(libs.coroutines.core)
    runtimeOnly(libs.logback.classic)
}

kotlin {
    jvmToolchain(
        libs.versions.jdk
            .get()
            .toInt(),
    )
}

application {
    mainClass.set("ru.maxzet2.inference.worker.InferenceApplicationKt")
}
