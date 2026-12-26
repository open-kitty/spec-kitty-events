import org.springframework.boot.gradle.plugin.SpringBootPlugin

// domain-model: the shared Mission status types (Mission, work package, lane, status event and snapshot). A library of #6117
// decision 12, extracted from the query service by #6192. Its model package is framework-free and uses no java.io or java.nio.file;
// its wire package (the strict I-JSON reader and the JCS writer both services share, FR-023/FR-024, spec-kitty-events#436) depends on
// the Jackson 3 tree and the JCS number formatter, and on nothing else. DomainModelBoundaryTest holds each package to its set.
// The Spring Boot BOM is imported for the versions of Jackson and the test libraries (no version literal in this script, as in the
// service). The toolchain, compiler settings, JaCoCo version and test failure format come from the events.service convention.

plugins {
    id("events.service")
    `java-library`
    // The JCS conformance data and checks, shared with command-cli's native test image (JcsConformance).
    `java-test-fixtures`
    id("io.spring.dependency-management")
}

dependencyManagement {
    imports {
        mavenBom(SpringBootPlugin.BOM_COORDINATES)
    }
}

dependencies {
    // The wire package's public API reads and returns Jackson trees.
    api(libs.jackson.databind.bootmanaged)
    implementation(libs.json.canonicalization)

    testImplementation(libs.junit.jupiter)
    testImplementation(libs.assertj.core)
    testImplementation(libs.archunit.junit5)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.named<Test>("test") {
    useJUnitPlatform()
    // A root-level `./gradlew test --tests <pattern>` selects this task too; a pattern that names a root test must not fail it.
    filter.isFailOnNoMatchingTests = false
    // The boundary test imports exactly this module's production classes.
    systemProperty("module.mainClasses", sourceSets.main.get().output.classesDirs.asPath)
    // MissionPositionTest reads the package's producer-contract registry and persisted-row forms in place (spec-kitty-events#402): the
    // Mission-level types are cross-checked against the one authoritative list, not a count.
    val producerContract = rootProject.layout.projectDirectory.dir("src/spec_kitty_events/producer_contract")
    inputs.file(producerContract.file("registry.json")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir(producerContract.dir("composed/legacy")).withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("producerContract.dir", producerContract.asFile.absolutePath)
}
