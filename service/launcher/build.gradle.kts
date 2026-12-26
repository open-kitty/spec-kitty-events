import org.springframework.boot.gradle.plugin.SpringBootPlugin
import java.util.Properties
import javax.xml.parsers.DocumentBuilderFactory

// service-launcher: the launcher contract both services run under (LAUNCHER.md of contracts/mission-write and contracts/mission-status;
// spec-kitty-events#434, Operator ruling of 26 December 2026, "Mirror write launcher"). The command line, the state directory, its binding,
// the single-instance lock, the endpoint file, the token, the lifecycle (drain, idle exit) and the end of the process, with the exit codes;
// extracted from command-cli so the read service runs the same code. It is framework-free: the JDK, Jackson for the endpoint and binding
// files, and event-log for the storage layout's default (LedgerLayout). LauncherBoundaryTest holds it to that set. The Spring Boot BOM is
// imported for versions only. The toolchain, compiler settings, JaCoCo version and test failure format come from the events.service
// convention.

plugins {
    id("events.service")
    `java-library`
    id("io.spring.dependency-management")
}

dependencyManagement {
    imports {
        mavenBom(SpringBootPlugin.BOM_COORDINATES)
    }
}

dependencies {
    // The endpoint document's and the binding's JSON; ServiceToken, InstanceId and the lifecycle are in the services' APIs.
    api(libs.jackson.databind.bootmanaged)
    implementation(project(":event-log"))

    testImplementation(libs.junit.jupiter)
    testImplementation(libs.assertj.core)
    testImplementation(libs.archunit.junit5)
    // The JDK's open-for-write APIs, as FR-010's rules name them (LauncherBoundaryTest).
    testImplementation(testFixtures(project(":event-log")))
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.named<Test>("test") {
    useJUnitPlatform()
    // A root-level `./gradlew test --tests <pattern>` selects this task too; a pattern that names another module's test must not fail it.
    filter.isFailOnNoMatchingTests = false
    finalizedBy("jacocoTestReport")
}

// The launcher's own test classes, for command-cli's native test image (#434): the classes tagged @Tag("native") ran inside that image
// before they moved here, and still do. command-cli runs them on the JVM in nativeTagJvmTest, which writes the list its native test binary
// executes, and compiles them into that binary; this module has no native image of its own. One copy of each test: this module's `test`
// runs them all on the JVM, and command-cli's `test` does not scan them.
val nativeTestClasses by configurations.creating {
    isCanBeConsumed = true
    isCanBeResolved = false
    description = "This module's compiled test classes, which command-cli's nativeTagJvmTest and native test image run."
}

artifacts {
    add(nativeTestClasses.name, sourceSets.test.get().java.destinationDirectory) {
        builtBy(tasks.named("compileTestJava"))
    }
}

// JaCoCo: the rules command-cli held these classes to before they moved here (domain and lifecycle), with their scope floor.
tasks.named<JacocoReport>("jacocoTestReport") {
    dependsOn(tasks.test)
    reports {
        xml.required.set(true)
        html.required.set(true)
    }
}

tasks.named<JacocoCoverageVerification>("jacocoTestCoverageVerification") {
    dependsOn(tasks.test)
    violationRules {
        rule {
            element = "CLASS"
            includes = listOf("org.speckitty.launcher.domain.*")
            limit {
                counter = "LINE"
                minimum = "0.90".toBigDecimal()
            }
        }
        rule {
            element = "CLASS"
            includes = listOf("org.speckitty.launcher.lifecycle.*")
            limit {
                counter = "LINE"
                minimum = "0.90".toBigDecimal()
            }
        }
        rule {
            element = "CLASS"
            includes = listOf("org.speckitty.launcher.domain.*")
            limit {
                counter = "BRANCH"
                minimum = "0.80".toBigDecimal()
            }
        }
    }
}

/** One scope pattern per verification rule; the key names the line of jacoco-class-floor.properties. */
val jacocoScopePatterns = mapOf(
    "domain" to "org.speckitty.launcher.domain.*",
    "lifecycle" to "org.speckitty.launcher.lifecycle.*",
)

/** The scope check of service/build.gradle.kts and command-cli: a rule may not pass vacuously once its pattern matches a class. */
object LauncherJacocoScope {
    fun regex(pattern: String): Regex =
        Regex(pattern.split("*").joinToString(".*") { part -> part.split("?").joinToString(".") { Regex.escape(it) } })

    fun failures(classNames: List<String>, floors: Properties?, patterns: Map<String, String>): List<String> {
        val failures = mutableListOf<String>()
        for ((key, pattern) in patterns) {
            val matched = classNames.count { regex(pattern).matches(it) }
            val floor = floors?.getProperty(key)?.trim()?.toIntOrNull()
            when {
                matched == 0 && (floor == null || floor <= 0) -> {}
                matched == 0 -> failures += "scope $key ($pattern) matched 0 classes but the floor is $floor"
                floors == null -> failures += "scope $key ($pattern) matched $matched classes but jacoco-class-floor.properties is absent"
                floor == null -> failures += "scope $key ($pattern) matched $matched classes but the floor file has no '$key' line"
                floor <= 0 -> failures += "scope $key ($pattern) matched $matched classes but its floor is $floor (must be positive)"
                matched < floor -> failures += "scope $key ($pattern) matched $matched classes, below the floor $floor"
            }
        }
        return failures
    }

    fun classNames(report: File): List<String> {
        val factory = DocumentBuilderFactory.newInstance()
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", false)
        val document = factory.newDocumentBuilder().parse(report)
        val nodes = document.getElementsByTagName("class")
        return (0 until nodes.length).map { nodes.item(it).attributes.getNamedItem("name").nodeValue.replace('/', '.') }
    }
}

val jacocoScopeCheck = tasks.register("jacocoScopeCheck") {
    group = "verification"
    description = "Fails unless each JaCoCo rule pattern matched at least the class count in jacoco-class-floor.properties."
    dependsOn("jacocoTestReport")
    val report = layout.buildDirectory.file("reports/jacoco/test/jacocoTestReport.xml")
    val floorFile = layout.projectDirectory.file("src/test/resources/jacoco-class-floor.properties")
    inputs.file(report)
    inputs.files(providers.provider { if (floorFile.asFile.isFile) listOf(floorFile.asFile) else emptyList() })
    val patterns = jacocoScopePatterns
    doLast {
        val reportFile = report.get().asFile
        if (!reportFile.isFile) {
            throw GradleException("jacocoScopeCheck: the JaCoCo XML report is missing: $reportFile")
        }
        val floors = if (floorFile.asFile.isFile) Properties().apply { floorFile.asFile.inputStream().use { load(it) } } else null
        val failures = LauncherJacocoScope.failures(LauncherJacocoScope.classNames(reportFile), floors, patterns)
        if (failures.isNotEmpty()) {
            throw GradleException("jacocoScopeCheck failed:\n" + failures.joinToString("\n") { "  - $it" })
        }
    }
}

tasks.named("check") {
    dependsOn("jacocoTestCoverageVerification", jacocoScopeCheck)
}
