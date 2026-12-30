// Convention plugins for the spec-kitty-events build. Included by the root settings.
// Repositories as the root settings declare them for plugins (#296). pluginManagement is declared too: without it, the
// `kotlin-dsl` plugin's classpath resolves through the portal alone, which redirects it to Maven Central.
pluginManagement {
    repositories {
        maven("https://maven-central.storage-download.googleapis.com/maven2/") { name = "MavenCentralMirror" }
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        maven("https://maven-central.storage-download.googleapis.com/maven2/") { name = "MavenCentralMirror" }
        gradlePluginPortal()
    }
    versionCatalogs {
        create("libs") { from(files("../gradle/libs.versions.toml")) }
    }
}

rootProject.name = "build-logic"
