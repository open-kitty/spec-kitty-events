import org.graalvm.buildtools.gradle.tasks.BuildNativeImageTask
import org.graalvm.buildtools.gradle.tasks.NativeRunTask
import java.util.Properties
import javax.xml.parsers.DocumentBuilderFactory

// command-cli: the write-service deployable (core #6117 decision 12; ADR 0002; ADR 0003; spec-kitty-events#156).
//
// One resident process per git common dir, started by core's launcher as `command-cli serve --git-common-dir <abs>
// [--idle-timeout <s>]` (contracts/service-launch/LAUNCHER.md). It shares the read service's stack (core ADR 2026-10-27-1:
// Spring Boot with AOT, GraalVM native through the Spring Boot plugin, the guard copied with its tests) and its test partition:
//   Tags:   native        runs on the JVM in `test` AND natively through nativeTest (list written by nativeTagJvmTest); the
//                         launcher's tests tagged native (service-launcher, #434) run on the JVM in its own `test` and here natively
//           native-binary needs a built binary (NativeSmokeTest): only nativeSmoke runs it
//           process       starts the boot jar as a child process (processTest); never part of `test`
//   `check` depends on nativeTagJvmTest, processTest and the JaCoCo rules; it never runs the binary tests.
// Writes run through the canonical writer (#160) and the write service cut-over (#155); the service checks the record only (#380).

plugins {
    id("events.service")
    alias(libs.plugins.spring.boot)
    alias(libs.plugins.spring.dependency.management)
    alias(libs.plugins.graalvm.native)
}

// Guard: the native image needs Spring AOT (see service/build.gradle.kts and the root build).
tasks.named("processAot")
tasks.named("processTestAot")

// processTestAot fails with "'groupId' must not be empty" without a group.
group = "org.open-kitty"
version = "0.0.0-dev"

// The version the service reports in its handshake (serviceVersion), written to META-INF/build-info.properties. The release
// build passes -PreleaseVersion=<ver>; a development build reports 0.0.0-dev. It must match the Handshake pattern ^[0-9A-Za-z][0-9A-Za-z.+_-]{0,63}$.
val serviceVersion: String = providers.gradleProperty("releaseVersion").orElse("0.0.0-dev").get()

dependencies {
    implementation(project(":domain-model"))
    implementation(project(":event-log"))
    // The launcher contract both services run under (spec-kitty-events#434).
    implementation(project(":service-launcher"))
    implementation(libs.spring.boot.starter.web)
    // The request schemas are the contract's own YAML files (WriteSchemas), validated with networknt (FR-007, T019).
    implementation(libs.snakeyaml)
    implementation(libs.json.schema.validator)
    testImplementation(libs.spring.boot.starter.test)
    testImplementation(libs.archunit.junit5)
    testImplementation(testFixtures(project(":event-log")))
    // The JCS conformance data and checks (WireInImageTest runs them in the native test image too).
    testImplementation(testFixtures(project(":domain-model")))
    testRuntimeOnly(libs.junit.platform.launcher)
    // The launcher's tests tagged @Tag("native"), compiled once in :service-launcher: on the test runtime classpath they are in this
    // module's native test image; nativeTagJvmTest scans them (launcherNativeTests below). This module's `test` does not (#434).
    testRuntimeOnly(project(path = ":service-launcher", configuration = "nativeTestClasses"))
}

val launcherNativeTests: Configuration by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
    description = "The compiled test classes of :service-launcher, whose @Tag(\"native\") tests run in this module's native test image."
}

dependencies {
    launcherNativeTests(project(path = ":service-launcher", configuration = "nativeTestClasses"))
}

// ---------------------------------------------------------------------------------------------------------------------------
// Contract consumption: no code generation. The service writes its few bodies by hand (Handshake, Health, the WriteRefusal) and the
// conformance tests validate every one of them against the split contract's schemas, read in place from contracts/mission-write. The
// generator's spring models for this contract need Jackson 2 annotations (uniqueItems) and mistype its `const: true` members, which a
// Jackson 3 service cannot compile; the read service avoids the same by generating only a filtered handful of models.
// ---------------------------------------------------------------------------------------------------------------------------

// The persisted-row forms of the Mission-level row types (spec-kitty-events#402, #427, #428), read in place from the Python package's
// producer_contract (the one authoritative representation, as the Java binding reads it): the Mission-level route checks a row against
// them (MissionRowForm). processResources copies them unchanged; `from` makes them task inputs.
val missionRowForms: Directory = rootProject.layout.projectDirectory.dir("src/spec_kitty_events/producer_contract/composed/legacy")

// The request schemas of contracts/mission-write and the shared pieces they reach, copied unchanged: WriteSchemas inlines and compiles
// them (FR-007). `from` makes them task inputs; the copy keeps their relative paths, so their $refs resolve on the class path.
val contractDirectory: Directory = rootProject.layout.projectDirectory.dir("contracts")

tasks.processResources {
    from(contractDirectory) {
        include("mission-write/schemas/*.yaml", "_shared/schemas/*.yaml")
        exclude("**/_index.yaml")
        into("contracts")
    }
    from(missionRowForms) {
        include("mission.*.v2.legacy.schema.json", "run.*.v2.legacy.schema.json", "wp.created.v2.legacy.schema.json",
            "wp.reviewer.selfapproved.v2.legacy.schema.json", "decision.*.v2.legacy.schema.json")
        into("spec_kitty_events/producer_contract/composed/legacy")
    }
}

val contractRoot: String = providers.gradleProperty("contractRoot").orElse(file("../../contracts").path).get()

// The contract the endpoint file names (spec-kitty-events#434): the info.version of contracts/mission-write/openapi.yaml, read from the
// contract itself so it is never restated (the first `  version:` line under the top-level `info:`, as contracts/build.gradle reads it).
val writeContractVersion: Provider<String> =
    providers.fileContents(layout.projectDirectory.file(file("$contractRoot/mission-write/openapi.yaml").relativeTo(projectDir).path)).asText.map { text ->
        Regex("""(?m)^info:\n(?:[ ].*\n)*?  version:\s*['"]?([^'"\s]+)""").find(text)?.groupValues?.get(1)
            ?: throw GradleException("contracts/mission-write/openapi.yaml has no info.version")
    }

springBoot {
    mainClass.set("org.speckitty.commandcli.config.CommandCliMain")
    // META-INF/build-info.properties carries the version the handshake reports and the contract version the endpoint file names; the
    // native image has no jar manifest to read them from. The build time is left out so the jar stays reproducible.
    buildInfo {
        excludes.set(setOf("time"))
        properties {
            name.set("command-cli")
            version.set(serviceVersion)
            additional.put("contract.version", writeContractVersion)
        }
    }
}

tasks.bootJar {
    archiveFileName.set("command-cli.jar")
    manifest {
        attributes(
            "Implementation-Title" to "command-cli",
            "Implementation-Version" to serviceVersion,
            "Enable-Native-Access" to "ALL-UNNAMED",
        )
    }
}

// ---------------------------------------------------------------------------------------------------------------------------
// Test partition
// ---------------------------------------------------------------------------------------------------------------------------

val testSourceSet = sourceSets.test
val bootJarFile = tasks.bootJar.flatMap { it.archiveFile }

// Every JVM test task can read the split contract (the conformance tests validate responses against its schemas).
val contractRootPath: String = file(contractRoot).absolutePath
val producerContractPath: String = missionRowForms.asFile.parentFile.parentFile.absolutePath
tasks.withType<Test>().configureEach {
    systemProperty("commandCli.contractRoot", contractRootPath)
    // The launch routes and the endpoint file are the service-launch contract's (spec-kitty-events#436; ContractSchemas.launchViolations).
    inputs.dir(file(contractRoot).resolve("service-launch")).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("launchContract")
    // The package's producer contract: the Mission-level row fixtures the persisted-row form check is held to (spec-kitty-events#402).
    systemProperty("commandCli.producerContract", producerContractPath)
    jvmArgs("--enable-native-access=ALL-UNNAMED")
}

tasks.named<Test>("test") {
    useJUnitPlatform {
        excludeTags("native-binary", "process", "benchmark")
    }
    finalizedBy("jacocoTestReport")
}

val nativeTestListDirectory = layout.buildDirectory.dir("test-results/nativeTagJvmTest/testlist")

// The JVM twin of the native test run (see service/build.gradle.kts): @Tag("native") classes, writing the unique-id list. It scans this
// module's test classes and the launcher's (#434), so the native test binary runs both: the launcher's code is this binary's too.
val nativeTagJvmTest = tasks.register<Test>("nativeTagJvmTest") {
    group = "verification"
    description = "Runs the @Tag(\"native\") tests on the JVM and writes the unique-id list the native test binary executes."
    testClassesDirs = testSourceSet.get().output.classesDirs + launcherNativeTests
    classpath = testSourceSet.get().runtimeClasspath
    useJUnitPlatform {
        includeTags("native")
        excludeTags("process", "native-binary", "benchmark")
    }
    systemProperty("junit.platform.listeners.uid.tracking.enabled", "true")
    systemProperty("junit.platform.listeners.uid.tracking.output.dir", nativeTestListDirectory.get().asFile.path)
    outputs.dir(nativeTestListDirectory)
}

// The process tests start the boot jar the way core's launcher does (LAUNCHER.md) and drive its lifecycle.
val processTest = tasks.register<Test>("processTest") {
    group = "verification"
    description = "Starts the boot jar as a child process and drives the launcher contract (start, ready, shutdown, idle, signal)."
    testClassesDirs = testSourceSet.get().output.classesDirs
    classpath = testSourceSet.get().runtimeClasspath
    useJUnitPlatform {
        includeTags("process")
    }
    dependsOn(tasks.bootJar)
    inputs.file(bootJarFile).withPropertyName("bootJar")
    val jar = bootJarFile
    doFirst { systemProperty("commandCli.jar", jar.get().asFile.absolutePath) }
}

val nativeSmoke = tasks.register<Test>("nativeSmoke") {
    group = "verification"
    description = "Starts the built native binary and drives the launcher contract (needs -PnativeBinary=<path>)."
    testClassesDirs = testSourceSet.get().output.classesDirs
    classpath = testSourceSet.get().runtimeClasspath
    useJUnitPlatform {
        includeTags("native-binary")
    }
    val binary = providers.gradleProperty("nativeBinary")
    mustRunAfter("nativeCompile")
    doFirst {
        if (!binary.isPresent) {
            throw GradleException("nativeSmoke needs the built binary: pass -PnativeBinary=<path to the native executable>")
        }
    }
    binary.orNull?.let { systemProperty("nativeBinary", it) }
}

val benchmarkTest = tasks.register<Test>("benchmarkTest") {
    group = "verification"
    description = "Runs the FR-026/NFR-001 write benchmark against a 10,000-row Mission log."
    testClassesDirs = testSourceSet.get().output.classesDirs
    classpath = testSourceSet.get().runtimeClasspath
    useJUnitPlatform {
        includeTags("benchmark")
        excludeTags("process", "native-binary")
    }
    val report = layout.buildDirectory.file("benchmark/write-latency.json")
    outputs.file(report)
    doFirst { systemProperty("commandCli.benchmarkReport", report.get().asFile.absolutePath) }
}

// ---------------------------------------------------------------------------------------------------------------------------
// Native image (GraalVM Native Build Tools through the Spring Boot plugin)
// ---------------------------------------------------------------------------------------------------------------------------

graalvmNative {
    // The image comes from JAVA_HOME (graalvm/setup-graalvm in CI), never from toolchain detection.
    toolchainDetection.set(false)
    // GraalVM 25 enables ForeignAPISupport by default; no -H:+ForeignAPISupport/UnlockExperimentalVMOptions is needed.
    binaries.configureEach {
        buildArgs.add("--enable-native-access=ALL-UNNAMED")
    }
    binaries.named("main") {
        imageName.set("command-cli")
    }
}

tasks.named<BuildNativeImageTask>("nativeTestCompile") {
    dependsOn(nativeTagJvmTest)
    testListDirectory.set(nativeTestListDirectory)
}

tasks.named<NativeRunTask>("nativeTest") {
    dependsOn(nativeTagJvmTest)
    environment.put("JUNIT_PLATFORM_LISTENERS_UID_TRACKING_OUTPUT_DIR", nativeTestListDirectory.get().asFile.path)
    runtimeArgs.set(
        listOf(
            "-Djunit.platform.listeners.uid.tracking.output.dir=${nativeTestListDirectory.get().asFile.path}",
            "--xml-output-dir",
            layout.buildDirectory.dir("test-results/test-native").get().asFile.path,
        ),
    )
}

// ---------------------------------------------------------------------------------------------------------------------------
// JaCoCo: four coverage rules over this module's domain.* and application.*, plus complexity and the scope guard
// ---------------------------------------------------------------------------------------------------------------------------

val coverageClassDirectories = files(sourceSets.main.get().output.classesDirs)

tasks.named<JacocoReport>("jacocoTestReport") {
    dependsOn(tasks.test)
    classDirectories.setFrom(coverageClassDirectories)
    reports {
        xml.required.set(true)
        html.required.set(true)
    }
}

tasks.named<JacocoCoverageVerification>("jacocoTestCoverageVerification") {
    dependsOn(tasks.test)
    classDirectories.setFrom(coverageClassDirectories)
    violationRules {
        rule {
            element = "CLASS"
            includes = listOf("org.speckitty.commandcli.domain.*")
            limit {
                counter = "LINE"
                minimum = "0.90".toBigDecimal()
            }
        }
        rule {
            element = "CLASS"
            includes = listOf("org.speckitty.commandcli.application.*")
            limit {
                counter = "LINE"
                minimum = "0.90".toBigDecimal()
            }
        }
        rule {
            element = "CLASS"
            includes = listOf("org.speckitty.commandcli.domain.*")
            limit {
                counter = "BRANCH"
                minimum = "0.80".toBigDecimal()
            }
        }
        rule {
            element = "METHOD"
            includes = listOf(
                "org.speckitty.commandcli.domain.authority.*",
                "org.speckitty.commandcli.application.write.*",
                "org.speckitty.commandcli.adapter.out.mission.*",
                "org.speckitty.commandcli.adapter.out.statuslog.*",
                "org.speckitty.commandcli.adapter.in.http.operations.WriteBodies*",
                "org.speckitty.commandcli.adapter.in.http.operations.AckBody*",
            )
            limit {
                counter = "COMPLEXITY"
                value = "TOTALCOUNT"
                maximum = "15".toBigDecimal()
            }
        }
    }
}

/** One scope pattern per verification rule; the key names the line of jacoco-class-floor.properties. */
val jacocoScopePatterns = mapOf(
    "domain" to "org.speckitty.commandcli.domain.*",
    "application" to "org.speckitty.commandcli.application.*",
)

/** The scope check of service/build.gradle.kts: a rule may not pass vacuously once its pattern matches a class. */
object CommandCliJacocoScope {
    fun regex(pattern: String): Regex =
        Regex(pattern.split("*").joinToString(".*") { part -> part.split("?").joinToString(".") { Regex.escape(it) } })

    fun failures(classNames: List<String>, floors: Properties?, patterns: Map<String, String>): List<String> {
        val failures = mutableListOf<String>()
        for ((key, pattern) in patterns) {
            val matched = classNames.count { regex(pattern).matches(it) }
            val floor = floors?.getProperty(key)?.trim()?.toIntOrNull()
            if (matched == 0) {
                if (floor != null && floor > 0) {
                    failures += "scope $key ($pattern) matched 0 classes but the floor is $floor"
                }
                continue
            }
            when {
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
        val failures = CommandCliJacocoScope.failures(CommandCliJacocoScope.classNames(reportFile), floors, patterns)
        if (failures.isNotEmpty()) {
            throw GradleException("jacocoScopeCheck failed:\n" + failures.joinToString("\n") { "  - $it" })
        }
    }
}

tasks.named("check") {
    dependsOn("nativeTagJvmTest", processTest, benchmarkTest, "jacocoTestCoverageVerification", "jacocoScopeCheck")
}
