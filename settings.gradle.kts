pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenCentral()
    }
}

rootProject.name = "service-mesh-poc"

include(":services:proto")

val appProjects = listOf(
    "inventory",
    "pricing",
    "shipping",
    "payment",
    "user",
    "order",
)

appProjects
    .filter { file("services/$it/build.gradle.kts").isFile }
    .forEach { include(":services:$it") }
