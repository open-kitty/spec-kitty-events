// spec-kitty-events: one Gradle build for the events domain (ADR 0003, ADR-0011): the services and the contracts.
// Conventions live under build-logic/.
// Repositories (#296, as spec-kitty-charter's ADR-0079). Maven Central rate-limits by address (HTTP 429), and the CI runners
// share addresses, so Google's mirror of Central comes first everywhere. The strict SHA-256 dependency verification
// (gradle/verification-metadata.xml) checks every artifact, whichever repository served it. Gradle moves to the next repository
// only on a 404, never on an error. Plugins: the mirror, then the plugin portal, which redirects what it does not host to Central.
// Libraries: the mirror, then Central, for an artifact the mirror does not hold yet. build-logic/settings.gradle.kts declares
// the same mirror; gradle.properties sets the retries.
pluginManagement {
    includeBuild("build-logic")
    repositories {
        maven("https://maven-central.storage-download.googleapis.com/maven2/") { name = "MavenCentralMirror" }
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        maven("https://maven-central.storage-download.googleapis.com/maven2/") { name = "MavenCentralMirror" }
        mavenCentral()
    }
}

rootProject.name = "spec-kitty-events"

// The events services (ADR 0002), imported from core at cutover with their history (#147). The Mission Status API
// is the query-service deployable; domain-model and event-log are its framework-free libraries (core #6117 decision
// 12, #6192). The project paths are the ones core's standalone build used, so `:event-log:test` and the service's
// project(":domain-model") references keep their meaning.
include(":mission-status-api")
project(":mission-status-api").projectDir = file("service")
include(":domain-model")
project(":domain-model").projectDir = file("service/domain-model")
include(":event-log")
project(":event-log").projectDir = file("service/event-log")
// The write-service deployable (core #6117 decision 12; ADR 0002; spec-kitty-events#156): command-cli, the resident
// service per git common dir that core's launcher starts. It builds as a jar and a GraalVM native image like the
// Mission Status API.
include(":command-cli")
project(":command-cli").projectDir = file("service/command-cli")

// The service contracts and their tooling (contracts/build.gradle stays Groovy). Its tasks validate the split
// contracts and, driven by contracts/tools/bundle.py and client_smoke.py, the bundle; `check` validates the split roots.
include(":contracts")
project(":contracts").projectDir = file("contracts")
// The launcher contract both services run under (spec-kitty-events#434): the command line, the state directory, its binding and lock,
// the endpoint file, the token, the lifecycle and the end of the process, extracted from command-cli into one library both use.
include(":service-launcher")
project(":service-launcher").projectDir = file("service/launcher")
