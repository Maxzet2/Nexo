plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-library`
    alias(libs.plugins.protobuf)
    alias(libs.plugins.kotlin.serialization)
}

dependencies {
    api(project(":server:inference-api"))
    implementation(libs.ktor.client.cio)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.protobuf.java)
    implementation(libs.protobuf.kotlin)
    implementation(libs.grpc.protobuf)
    implementation(libs.grpc.stub)
    implementation(libs.grpc.kotlin.stub)
    implementation(libs.grpc.netty.shaded)
    implementation(libs.javax.annotation)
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

protobuf {
    protoc {
        artifact =
            libs.protoc.compiler
                .get()
                .toString()
    }
    plugins {
        create("grpc") {
            artifact =
                libs.protoc.grpc.java
                    .get()
                    .toString()
        }
        create("grpckt") {
            artifact = "${libs.protoc.grpc.kotlin.get()}:jdk8@jar"
        }
    }
    generateProtoTasks {
        all().forEach {
            it.plugins {
                create("grpc")
                create("grpckt")
            }
            it.builtins {
                create("kotlin")
            }
        }
    }
}
