plugins {
    base
    alias(libs.plugins.spring.boot) apply false
    alias(libs.plugins.dgs.codegen) apply false
    alias(libs.plugins.protobuf) apply false
}

val catalog = libs

subprojects {
    group = "io.github.seechinsu.servicemesh"
    version = "0.1.0-SNAPSHOT"

    plugins.withType<JavaPlugin> {
        extensions.configure<JavaPluginExtension> {
            toolchain {
                languageVersion.set(JavaLanguageVersion.of(catalog.versions.java.get().toInt()))
            }
        }

        dependencies {
            add("implementation", platform(catalog.spring.boot.dependencies))
            add("testRuntimeOnly", catalog.junit.platform.launcher)
        }

        tasks.withType<JavaCompile>().configureEach {
            options.encoding = "UTF-8"
            options.compilerArgs.add("-parameters")
        }

        tasks.withType<Test>().configureEach {
            useJUnitPlatform()
        }
    }
}
