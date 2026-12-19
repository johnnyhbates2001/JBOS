// Gradle "settings" = the list of modules in the build (think: a .sln file).
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "JBOS"

include(":app")          // Android app: UI, navigation, player, composition root (manual DI)
include(":core:xtream")  // Pure Kotlin/JVM: Xtream Codes HTTP client + defensive parsing + XMLTV parser
include(":core:domain")  // Pure Kotlin/JVM: domain models + category/stream filtering rules
include(":core:data")    // Android library: Room cache, DataStore settings, encrypted credentials, sync
