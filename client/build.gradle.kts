import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.android.kmp)
    alias(libs.plugins.android.app) apply false
}

// Ktor 3.2.1 fixes Android D8 builds with minSdk below 30 (KTOR-8583).
val clientKtorVersion = "3.2.1"

kotlin {
    androidLibrary {
        namespace = "ru.maxzet2.client.shared"
        compileSdk = 36
        minSdk = 26
        androidResources.enable = true
        // Compose 1.10 checks the KMP resource opt-in before registering Android assets.
        experimentalProperties["android.experimental.kmp.enableAndroidResources"] = true
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
    jvm("desktop") {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
    listOf(iosArm64(), iosSimulatorArm64(), iosX64()).forEach { target ->
        target.binaries.framework {
            baseName = "NexoShared"
            isStatic = true
            binaryOption("bundleId", "ru.maxzet2.nexo.shared")
        }
    }
    sourceSets {
        iosMain.dependencies {
            implementation("io.ktor:ktor-client-darwin:$clientKtorVersion")
        }
        commonMain.dependencies {
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.components.resources)
            implementation("org.jetbrains.compose.ui:ui-tooling-preview:1.10.1")
            implementation("org.jetbrains.compose.material3:material3:1.9.0")
            implementation("org.jetbrains.compose.material:material-icons-core:1.7.3")
            implementation(libs.coroutines.core)
            implementation("io.ktor:ktor-client-content-negotiation:$clientKtorVersion")
            implementation("io.ktor:ktor-serialization-kotlinx-json:$clientKtorVersion")
            implementation("io.ktor:ktor-client-core:$clientKtorVersion")
        }
        named("androidMain") {
            dependencies {
                implementation("io.ktor:ktor-client-okhttp:$clientKtorVersion")
            }
        }
        named("desktopTest") {
            dependencies {
                implementation(libs.kotlin.test.junit5)
                runtimeOnly("org.junit.platform:junit-platform-launcher:1.13.1")
            }
        }
        named("desktopMain") {
            dependencies {
                implementation(compose.desktop.currentOs)
                implementation("io.ktor:ktor-client-okhttp:$clientKtorVersion")
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:${libs.versions.coroutines.get()}")
            }
        }
    }
}

compose.resources {
    packageOfResClass = "nexo.resources"
}

dependencies {
    androidRuntimeClasspath("org.jetbrains.compose.ui:ui-tooling:1.10.1")
}

compose.desktop {
    application {
        mainClass = "ru.maxzet2.client.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi)
            packageName = "Nexo"
            packageVersion = "1.0.0"
            modules("java.net.http", "jdk.crypto.ec")
        }
    }
}

tasks.withType<Test>().configureEach { useJUnitPlatform() }
