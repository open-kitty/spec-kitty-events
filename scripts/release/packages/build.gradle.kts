// Publishes a release's service jars and contract bundles to a Maven repository (#472): GitHub Packages on a release,
// a file:// repository to check it by hand. It builds nothing: every artifact is a file the release run assembled,
// named in its SHA256SUMS, so the Maven artifacts are the release assets byte for byte and the assets' build-provenance
// attestations (keyed by digest) cover them too. It resolves no dependency (maven-publish is a core plugin), so it needs
// no dependency verification of its own.
//
//   ./gradlew -p scripts/release/packages publish -Pdist=<dir> -Pver=<X.Y.Z[-pre]> -PmavenUrl=<url> [-Pskip=<ids>]
//
// GitHub Packages takes the GITHUB_ACTOR and GITHUB_TOKEN of the environment as credentials.

plugins {
    `maven-publish`
}

fun required(name: String): String =
    providers.gradleProperty(name).orNull?.takeIf { it.isNotBlank() }
        ?: throw GradleException("-P$name is required")

val dist = layout.projectDirectory.dir(required("dist")).asFile.absoluteFile
val ver = required("ver")
val mavenUrl = required("mavenUrl")

group = "org.open-kitty.events"
version = ver

// Each artifact must be a file SHA256SUMS lists, so a name drift between this build and the release fails here.
val listed: Set<String> =
    dist.resolve("SHA256SUMS").takeIf { it.isFile }?.readLines()?.map { it.substringAfter("  ") }?.toSet()
        ?: throw GradleException("$dist holds no SHA256SUMS: point -Pdist at the assembled release assets")

fun asset(name: String): File {
    if (name !in listed) throw GradleException("$name is not in $dist/SHA256SUMS")
    return dist.resolve(name)
}

data class Item(val artifactId: String, val file: String, val extension: String, val description: String)

// -Pskip=<artifactId>,…: the artifacts the registry already holds with the release's bytes (maven-published.sh), so a
// re-run publishes only what is missing.
val skip: Set<String> = providers.gradleProperty("skip").orNull?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet() ?: emptySet()

val items = listOf(
    Item("mission-status-api", "mission-status-api-$ver.jar", "jar",
        "The Events read service (Mission Status API): a Spring Boot executable jar, run with java -jar on Java 25."),
    Item("command-cli", "command-cli-$ver.jar", "jar",
        "The Events write service (command-cli): a Spring Boot executable jar, run with java -jar on Java 25."),
    Item("contract-bundles", "contract-bundles-$ver.tar.gz", "tar.gz",
        "The OpenAPI bundles of the mission-write, mission-status and service-launch contracts, all at this version."),
)

publishing {
    publications {
        items.filter { it.artifactId !in skip }.forEach { item ->
            create<MavenPublication>(item.artifactId.replace("-", "")) {
                artifactId = item.artifactId
                artifact(asset(item.file)) { extension = item.extension }
                pom {
                    name.set("Events $ver: ${item.artifactId}")
                    description.set(item.description)
                    url.set("https://github.com/open-kitty/spec-kitty-events")
                    packaging = item.extension
                    licenses {
                        license {
                            name.set("EUPL-1.2-or-later")
                            url.set("https://interoperable-europe.ec.europa.eu/collection/eupl/eupl-text-eupl-12")
                        }
                    }
                    scm {
                        url.set("https://github.com/open-kitty/spec-kitty-events/tree/v$ver")
                        tag.set("v$ver")
                    }
                }
            }
        }
    }
    repositories {
        maven {
            name = "release"
            url = uri(mavenUrl)
            if (url.scheme == "https") {
                credentials {
                    username = System.getenv("GITHUB_ACTOR") ?: throw GradleException("GITHUB_ACTOR is not set")
                    password = System.getenv("GITHUB_TOKEN") ?: throw GradleException("GITHUB_TOKEN is not set")
                }
            }
        }
    }
}
