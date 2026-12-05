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

// Opt-in used by docker/app.Dockerfile. Only Spring Boot application modules honour
// -PbootJarOutputDir; without it Gradle keeps its default build/libs layout and file name.
subprojects {
    plugins.withId("org.springframework.boot") {
        val bootJarOutputDir = providers.gradleProperty("bootJarOutputDir")
        tasks.withType<org.springframework.boot.gradle.tasks.bundling.BootJar>().configureEach {
            if (bootJarOutputDir.isPresent) {
                destinationDirectory.set(file(bootJarOutputDir.get()))
                archiveFileName.set("app.jar")
            }
        }
    }
}
