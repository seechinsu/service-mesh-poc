plugins {
    java
    alias(libs.plugins.spring.boot)
    alias(libs.plugins.dgs.codegen)
}

dependencies {
    implementation(platform(libs.dgs.platform))
    implementation(project(":services:proto"))
    implementation(libs.dgs.starter)
    implementation(libs.spring.boot.starter.grpc.client)
    implementation(libs.spring.boot.starter.webmvc)
    implementation(libs.spring.boot.starter.actuator)

    testImplementation(libs.dgs.starter.test)
    testImplementation(libs.spring.boot.starter.test)
    testImplementation(libs.spring.boot.starter.webmvc.test)
    testImplementation(libs.grpc.inprocess)
    testImplementation(libs.grpc.testing)
}

tasks.generateJava {
    schemaPaths = mutableListOf("${projectDir}/src/main/resources/schema")
    packageName = "io.github.seechinsu.servicemesh.order.generated"
    generateClient = false
}
