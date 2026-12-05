plugins {
    `java-library`
    alias(libs.plugins.protobuf)
}

dependencies {
    api(platform(libs.spring.boot.dependencies))
    api(libs.protobuf.java)
    api(libs.grpc.api)
    api(libs.grpc.protobuf)
    api(libs.grpc.stub)

    testImplementation(libs.junit.jupiter)
}

val protocArtifact = libs.protoc.asProvider().get().toString()
val grpcPluginArtifact = libs.protoc.gen.grpc.java.get().toString()

protobuf {
    protoc {
        artifact = protocArtifact
    }
    plugins {
        create("grpc") {
            artifact = grpcPluginArtifact
        }
    }
    generateProtoTasks {
        all().configureEach {
            plugins {
                create("grpc")
            }
        }
    }
}
