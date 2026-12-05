plugins {
    java
    alias(libs.plugins.spring.boot)
    alias(libs.plugins.dgs.codegen)
}

dependencies {
    implementation(platform(libs.dgs.platform))
    implementation(libs.dgs.starter)
    implementation(libs.spring.boot.starter.webmvc)
    implementation(libs.spring.boot.starter.actuator)

    testImplementation(libs.dgs.starter.test)
    testImplementation(libs.spring.boot.starter.test)
    testImplementation(libs.spring.boot.starter.webmvc.test)
}

tasks.generateJava {
    schemaPaths = mutableListOf("${projectDir}/src/main/resources/schema")
    packageName = "io.github.seechinsu.servicemesh.user.generated"
    generateClient = false
}
