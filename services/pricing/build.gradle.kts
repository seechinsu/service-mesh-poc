plugins {
    java
    alias(libs.plugins.spring.boot)
}

dependencies {
    implementation(project(":services:proto"))
    implementation(libs.spring.boot.starter.grpc.server)
    implementation(libs.spring.boot.starter.webmvc)
    implementation(libs.spring.boot.starter.actuator)

    testImplementation(libs.spring.boot.starter.grpc.server.test)
    testImplementation(libs.spring.boot.starter.webmvc.test)
    testImplementation(libs.grpc.inprocess)
    testImplementation(libs.grpc.testing)
}
