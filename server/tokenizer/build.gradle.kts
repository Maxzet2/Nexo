plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-library`
}

dependencies {
    api(project(":server:core"))
    implementation(libs.hugging.face.tokenizer)
    testImplementation(libs.kotlin.test.junit5)
}

kotlin {
    jvmToolchain(
        libs.versions.jdk
            .get()
            .toInt(),
    )
}

tasks.test {
    useJUnitPlatform()
}
