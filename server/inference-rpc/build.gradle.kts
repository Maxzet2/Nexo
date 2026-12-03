plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.protobuf)
    `java-library`
}

dependencies {
    api(libs.protobuf.java)
    api(libs.grpc.protobuf)
    api(libs.grpc.stub)
    api(libs.grpc.kotlin.stub)
    compileOnly(libs.javax.annotation)
}

kotlin {
    jvmToolchain(
        libs.versions.jdk
            .get()
            .toInt(),
    )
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
        all().configureEach {
            plugins {
                create("grpc")
                create("grpckt")
            }
        }
    }
}
