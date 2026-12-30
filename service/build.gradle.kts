import org.graalvm.buildtools.gradle.tasks.BuildNativeImageTask
import org.graalvm.buildtools.gradle.tasks.NativeRunTask
import java.security.MessageDigest
import java.util.Properties
import javax.xml.parsers.DocumentBuilderFactory

// The build script of the Mission Status API service (`:mission-status-api`, projectDir service/ of the repository's root build;
// in core it was the root project of a standalone build). Every later work package adds source files only; a need for a task, a
// source set or a dependency that is missing here is a reviewed amendment to THIS file, never a parallel edit. The two library
// modules (#6192) have their own short scripts. The toolchain, the JaCoCo version and the test failure format come from the
// events.service convention (build-logic/), the versions from the root catalog gradle/libs.versions.toml.
//
// Decisions recorded in research.md (WP02 spike record) that this script applies:
//   - no generated server code (#436, WP04): every route writes its body by hand from the domain, and the WebMvc tests validate each
//     body against the bundled contract (ResponseContractValidationTest), as they validated the hand-written history bodies before;
//   - bundling mechanism B: the contract document is built once by contracts/tools/bundle.py OUTSIDE the repository and handed to
//     `bundleContract` (-PcontractBundle=<file> -PcontractBundleSha256=<digest>, or the CONTRACT_BUNDLE and CONTRACT_BUNDLE_SHA256
//     environment variables); the task accepts the file only when its SHA-256 equals the digest;
//   - native tests: `test` stays UNFILTERED, `nativeTagJvmTest` is the @Tag("native") twin that writes the JUnit unique-id list the
//     native test binary reads (Review cycle 2 F1);
//   - gradleTestKit() lives in its own `kit` source set (it breaks processTestAot on the test classpath);
//   - no bean validation and no springdoc anywhere.
//
// This is the query-service deployable of #6117 decision 12. The two libraries it depends on, domain-model and
// event-log (extracted by #6192), have their own short build scripts; this script aggregates their coverage into its JaCoCo gate.

plugins {
    id("events.service")
    alias(libs.plugins.spring.boot)
    alias(libs.plugins.spring.dependency.management)
    alias(libs.plugins.graalvm.native)
    // The @jvm-only scenarios of tests/scenarios/status-read/ (#436, landing review): this project's entry in tests/scenarios/jvm-runners.json.
    id("events.scenarios")
}

// Guard: the native image needs Spring AOT. If a build change hides the GraalVM plugin from Spring Boot (see the
// root build.gradle.kts), processAot is never registered and this lookup fails configuration instead of shipping
// a binary that cannot start.
tasks.named("processAot")
tasks.named("processTestAot")

// processTestAot fails with "'groupId' must not be empty" without a group (spike record, T004 item 1).
group = "org.open-kitty"
version = "0.0.0-dev"

// ---------------------------------------------------------------------------------------------------------------------------
// Dependencies (every dependency any later work package needs is declared here)
// ---------------------------------------------------------------------------------------------------------------------------

dependencies {
    // The two libraries of #6117 decision 12, extracted from this service by #6192.
    implementation(project(":domain-model"))
    implementation(project(":event-log"))
    // The launcher contract both services run under (spec-kitty-events#434).
    implementation(project(":service-launcher"))
    implementation(libs.spring.boot.starter.web)
    // The YAML reader of adapter.out.filesystem (.kittify/config.yaml, metadata.yaml); version managed by the Boot BOM.
    implementation(libs.snakeyaml)

    testImplementation(libs.spring.boot.starter.test)
    testImplementation(libs.archunit.junit5)
    testImplementation(libs.json.schema.validator)
    testImplementation(libs.cucumber.java)
    constraints { testImplementation(libs.cucumber.query) }
    testRuntimeOnly(libs.junit.platform.launcher)
}


// ---------------------------------------------------------------------------------------------------------------------------
// bundleContract (mechanism B): the served contract document, verified against a digest, placed in the main resources
// ---------------------------------------------------------------------------------------------------------------------------

// The contract root. The default is the repository's contracts/ directory (a sibling of service/); the nested-build tests override
// it with -PcontractRoot.
val contractRoot: String = providers.gradleProperty("contractRoot").orElse(file("../contracts").path).get()

val contractBundleOutput = layout.buildDirectory.dir("generated/contract-resources")
val contractBundleFile: Provider<String> =
    providers.gradleProperty("contractBundle").orElse(providers.environmentVariable("CONTRACT_BUNDLE"))
val contractBundleSha256: Provider<String> =
    providers.gradleProperty("contractBundleSha256").orElse(providers.environmentVariable("CONTRACT_BUNDLE_SHA256"))

val bundleContract = tasks.register("bundleContract") {
    group = "build"
    description = "Places the pre-built contract document in the main resources as contract/openapi.yaml after a SHA-256 check."
    inputs.property("contractBundleSha256", contractBundleSha256.orElse(""))
    inputs.files(providers.provider { contractBundleFile.orNull?.let { listOf(file(it)) } ?: emptyList() })
    outputs.dir(contractBundleOutput)
    // The action reads these locals, never the script: the root build runs with the configuration cache, which cannot
    // serialize a reference to the build script (core's standalone build had no configuration cache).
    val bundleFile = contractBundleFile
    val bundleSha256 = contractBundleSha256
    val bundleOutput = contractBundleOutput
    val projectDirectory = projectDir
    doLast {
        val path = bundleFile.orNull
            ?: throw GradleException(
                "bundleContract: no contract document given. Build it once with contracts/tools/bundle.py into a directory " +
                    "outside the repository and pass -PcontractBundle=<file> -PcontractBundleSha256=<digest> " +
                    "(or set CONTRACT_BUNDLE and CONTRACT_BUNDLE_SHA256).",
            )
        val expected = bundleSha256.orNull?.trim()?.lowercase()
            ?: throw GradleException("bundleContract: no digest given (-PcontractBundleSha256 or CONTRACT_BUNDLE_SHA256).")
        // Project.file semantics: a relative path resolves against the project directory, an absolute one stays as it is.
        val source = projectDirectory.resolve(path).normalize()
        if (!source.isFile) {
            throw GradleException("bundleContract: the contract document is not a file: $path")
        }
        val bytes = source.readBytes()
        val actual = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        if (actual != expected) {
            throw GradleException("bundleContract: SHA-256 mismatch, expected $expected but the file hashes to $actual")
        }
        val target = bundleOutput.get().file("contract/openapi.yaml").asFile
        target.parentFile.mkdirs()
        target.writeBytes(bytes)
    }
}

tasks.processResources {
    dependsOn("bundleContract")
    from(contractBundleOutput)
}

// The version the service reports in its handshake (serviceVersion, spec-kitty-events#434), written to META-INF/build-info.properties as
// command-cli writes its own. The release build passes -PreleaseVersion=<ver>; a development build reports 0.0.0-dev. It must match the
// Handshake pattern ^[0-9A-Za-z][0-9A-Za-z.+_-]{0,63}$.
val serviceVersion: String = providers.gradleProperty("releaseVersion").orElse("0.0.0-dev").get()

springBoot {
    // META-INF/build-info.properties carries the version the handshake reports; the native image has no jar manifest to read it from.
    // The build time is left out so the jar stays reproducible.
    buildInfo {
        excludes.set(setOf("time"))
        properties {
            name.set("mission-status-api")
            version.set(serviceVersion)
        }
    }
}

tasks.bootJar {
    archiveFileName.set("mission-status-api.jar")
    // The licence travels with every distributed copy (EUPL-1.2 Art. 5; Operator ruling "Before rc.1").
    into("META-INF") {
        from(rootProject.file("LICENSE"))
        from(rootProject.file("NOTICE"))
    }
}

// ---------------------------------------------------------------------------------------------------------------------------
// Test partition (decided here; no later work package edits this script).
//   Tags:   native        runs on the JVM in `test` AND natively through nativeTest (list written by nativeTagJvmTest)
//           native-binary needs a built binary (NativeSmokeTest, NativePerfTest): only nativeSmoke / nativePerf run them
//           perf          perf-ratio classes: only perfTest runs them
//   Tasks:  test (unfiltered except for the two exclusions), nativeTagJvmTest, nativeSmoke, nativePerf, perfTest, kitTest.
//   `check` depends on perfTest, nativeTagJvmTest, kitTest, the JaCoCo rule and jacocoScopeCheck; it never runs the binary tests.
//   Empty tag-filtered tasks: Gradle 9.7.1 (core) and 9.8.1 (this root build) pass a Test task whose tag filter matches nothing (research.md T004 item 3), so no
//   failOnNoDiscoveredTests switch is set. Zero-test cases are caught by the floor guards instead.
// ---------------------------------------------------------------------------------------------------------------------------

val testSourceSet = sourceSets.test

// The golden ledgers (#436 T040) are the event-log module's test resources, shared with the read service's route goldens: the
// read service's tests serve them over HTTP and compare each answer with its committed golden.
tasks.named<ProcessResources>("processTestResources") {
    from("event-log/src/test/resources") { include("ledger-goldens/**") }
}

// The launch routes and the endpoint file are the service-launch contract's, which this service shares with the write service and
// does not serve as its own document (spec-kitty-events#436): the JVM tests read that split module in place (LaunchContract).
val launchContract = file(contractRoot).resolve("service-launch")
tasks.withType<Test>().configureEach {
    systemProperty("missionStatus.contractRoot", file(contractRoot).absolutePath)
    inputs.dir(launchContract).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("launchContract")
}

// The read service's scenarios (tests/scenarios/status-read/, #436) start the service in process, as the JVM tests do.
tasks.named<JavaExec>("scenarios") {
    systemProperty("missionStatus.contractRoot", file(contractRoot).absolutePath)
    inputs.dir(launchContract).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("launchContract")
}

tasks.named<Test>("test") {
    useJUnitPlatform {
        excludeTags("native-binary", "perf")
    }
    // The nested-build (TestKit) classes live in the kit source set; see below.
    finalizedBy("jacocoTestReport")
}

val nativeTestListDirectory = layout.buildDirectory.dir("test-results/nativeTagJvmTest/testlist")

// The JVM twin of the native test run: the same classes and classpath as `test`, restricted to @Tag("native"). It writes the JUnit
// unique-id list through JUnit's own tracking listener (the Native Build Tools plugin injects those properties into `test` only),
// and the native test image is compiled from, and run against, that list (Review cycle 2 F1).
val nativeTagJvmTest = tasks.register<Test>("nativeTagJvmTest") {
    group = "verification"
    description = "Runs the @Tag(\"native\") tests on the JVM and writes the unique-id list the native test binary executes."
    testClassesDirs = testSourceSet.get().output.classesDirs
    classpath = testSourceSet.get().runtimeClasspath
    useJUnitPlatform {
        includeTags("native")
    }
    systemProperty("junit.platform.listeners.uid.tracking.enabled", "true")
    systemProperty("junit.platform.listeners.uid.tracking.output.dir", nativeTestListDirectory.get().asFile.path)
    outputs.dir(nativeTestListDirectory)
}

fun Test.requireNativeBinary() {
    val binary = providers.gradleProperty("nativeBinary")
    // One invocation may build and replay (`nativeCompile nativeSmoke -PnativeBinary=...`): replay only after the build.
    mustRunAfter("nativeCompile")
    doFirst {
        if (!binary.isPresent) {
            throw GradleException("$name needs the built binary: pass -PnativeBinary=<path to the native executable>")
        }
    }
    binary.orNull?.let { systemProperty("nativeBinary", it) }
}

val nativeSmoke = tasks.register<Test>("nativeSmoke") {
    group = "verification"
    description = "Starts the built native binary and replays the smoke requests (needs -PnativeBinary=<path>)."
    testClassesDirs = testSourceSet.get().output.classesDirs
    classpath = testSourceSet.get().runtimeClasspath
    useJUnitPlatform {
        includeTags("native-binary")
    }
    filter {
        includeTestsMatching("*NativeSmokeTest")
    }
    requireNativeBinary()
}

val nativePerf = tasks.register<Test>("nativePerf") {
    group = "verification"
    description = "Runs the performance probe against the built native binary (needs -PnativeBinary=<path>)."
    testClassesDirs = testSourceSet.get().output.classesDirs
    classpath = testSourceSet.get().runtimeClasspath
    useJUnitPlatform {
        includeTags("native-binary")
    }
    filter {
        includeTestsMatching("*NativePerfTest")
    }
    requireNativeBinary()
}

val perfTest = tasks.register<Test>("perfTest") {
    group = "verification"
    description = "Runs the @Tag(\"perf\") ratio tests (part of check: the NFR-004 hold is fixed by the spec)."
    testClassesDirs = testSourceSet.get().output.classesDirs
    classpath = testSourceSet.get().runtimeClasspath
    useJUnitPlatform {
        includeTags("perf")
    }
}

// ---------------------------------------------------------------------------------------------------------------------------
// Nested-build tests (TestKit): the verification tamper test and, later, the contract drift test. gradleTestKit() breaks
// processTestAot when it shares the test classpath (slf4j binding collides with Logback), so these classes compile and run in
// their own source set. Selection: everything under a `build` package and every class named *NestedBuildTest.
// ---------------------------------------------------------------------------------------------------------------------------

val kitClasses = listOf("**/org/speckitty/missionstatus/build/**", "**/*NestedBuildTest.java")

val kit: SourceSet = sourceSets.create("kit") {
    java.srcDir("src/test/java")
    java.include(kitClasses)
    resources.setSrcDirs(emptyList<String>())
}
testSourceSet.get().java.exclude(kitClasses)

dependencies {
    "kitImplementation"(gradleTestKit())
    "kitImplementation"(libs.junit.jupiter)
    "kitImplementation"(libs.assertj.core)
    "kitRuntimeOnly"(libs.junit.platform.launcher)
}

val kitTest = tasks.register<Test>("kitTest") {
    group = "verification"
    description = "Runs the TestKit nested-build tests (verification tamper, contract drift) offline against the real Gradle user home."
    testClassesDirs = kit.output.classesDirs
    classpath = kit.runtimeClasspath
    useJUnitPlatform()
    // The nested builds resolve offline from the cache the outer build populated, so the outer compile classpath is resolved first.
    dependsOn(tasks.compileJava)
    systemProperty("kit.projectDir", projectDir.absolutePath)
    // The service builds inside the repository's root build, so a nested build copies the root build's inputs too (#147).
    systemProperty("kit.rootDir", rootProject.projectDir.absolutePath)
    systemProperty("kit.contractRoot", contractRoot)
    systemProperty("kit.gradleUserHome", gradle.gradleUserHomeDir.absolutePath)
}

// ---------------------------------------------------------------------------------------------------------------------------
// Native image (GraalVM Native Build Tools through the Spring Boot plugin)
// ---------------------------------------------------------------------------------------------------------------------------

graalvmNative {
    // The image comes from JAVA_HOME (graalvm/setup-graalvm in CI), never from toolchain detection.
    toolchainDetection.set(false)
}

tasks.named<BuildNativeImageTask>("nativeTestCompile") {
    dependsOn(nativeTagJvmTest)
    testListDirectory.set(nativeTestListDirectory)
}

tasks.named<NativeRunTask>("nativeTest") {
    dependsOn(nativeTagJvmTest)
    environment.put("JUNIT_PLATFORM_LISTENERS_UID_TRACKING_OUTPUT_DIR", nativeTestListDirectory.get().asFile.path)
    // The -D argument must come FIRST: set after the plugin's default argument it displaced the XML output directory.
    runtimeArgs.set(
        listOf(
            "-Djunit.platform.listeners.uid.tracking.output.dir=${nativeTestListDirectory.get().asFile.path}",
            "--xml-output-dir",
            layout.buildDirectory.dir("test-results/test-native").get().asFile.path,
        ),
    )
}

// ---------------------------------------------------------------------------------------------------------------------------
// JaCoCo: three rules (NFR-006) and the scope guard that keeps them from passing vacuously
// ---------------------------------------------------------------------------------------------------------------------------

// Generated sources, config and the adapters are outside the coverage scope; domain.* and application.* are the scope.
val coverageExcludes = arrayOf(
    "org/speckitty/missionstatus/adapter/**",
    "org/speckitty/missionstatus/config/**",
)

// The libraries extracted by #6192 keep the coverage scope their classes had in this service: their classes, sources and own test
// runs join this report and these rules, so jacoco-class-floor.properties and the per-class limits still cover the moved domain.
val libraryProjects = listOf(project(":domain-model"), project(":event-log"))
val libraryTestTasks = libraryProjects.map { "${it.path}:test" }

val coverageClassDirectories = files(
    sourceSets.main.get().output.classesDirs.asFileTree.matching { exclude(*coverageExcludes) },
    libraryProjects.map { library -> fileTree(library.layout.buildDirectory.dir("classes/java/main")) { exclude(*coverageExcludes) } },
)
val coverageSourceDirectories = files(libraryProjects.map { it.layout.projectDirectory.dir("src/main/java") })
val libraryExecutionData = files(libraryProjects.map { it.layout.buildDirectory.file("jacoco/test.exec") })

tasks.named<JacocoReport>("jacocoTestReport") {
    dependsOn(tasks.test, libraryTestTasks)
    classDirectories.setFrom(coverageClassDirectories)
    additionalSourceDirs.from(coverageSourceDirectories)
    executionData.from(libraryExecutionData)
    reports {
        xml.required.set(true)
        html.required.set(true)
    }
}

tasks.named<JacocoCoverageVerification>("jacocoTestCoverageVerification") {
    dependsOn(tasks.test, libraryTestTasks)
    classDirectories.setFrom(coverageClassDirectories)
    executionData.from(libraryExecutionData)
    violationRules {
        rule {
            element = "CLASS"
            includes = listOf("org.speckitty.missionstatus.domain.*")
            limit {
                counter = "LINE"
                minimum = "0.90".toBigDecimal()
            }
        }
        rule {
            element = "CLASS"
            includes = listOf("org.speckitty.missionstatus.application.*")
            limit {
                counter = "LINE"
                minimum = "0.90".toBigDecimal()
            }
        }
        rule {
            element = "CLASS"
            includes = listOf("org.speckitty.missionstatus.domain.*")
            limit {
                counter = "BRANCH"
                minimum = "0.80".toBigDecimal()
            }
        }
    }
}

/** One scope pattern per verification rule; the key names the line of jacoco-class-floor.properties. */
val jacocoScopePatterns = mapOf(
    "domain" to "org.speckitty.missionstatus.domain.*",
    "application" to "org.speckitty.missionstatus.application.*",
)

/**
 * The scope check's logic, in an object rather than as script functions so the task action holds no reference to the build script
 * (the root build runs with the configuration cache; core's standalone build had none).
 */
object JacocoScope {
    /** JaCoCo pattern semantics: `*` matches any run of characters (it crosses package separators), `?` one character. */
    fun jacocoPatternRegex(pattern: String): Regex =
        Regex(pattern.split("*").joinToString(".*") { part -> part.split("?").joinToString(".") { Regex.escape(it) } })

    /**
     * The pure core of jacocoScopeCheck: the failures (empty list = pass) for the class names the report holds, the floors file (null
     * when absent) and the patterns. The tolerance is PER PATTERN: a pattern's floor line (and the whole file) may be absent only while
     * the report holds no class matching THAT pattern; as soon as one class matches, an absent file, an absent line, a zero floor or a
     * count below the floor fails.
     */
    fun jacocoScopeFailures(classNames: List<String>, floors: Properties?, patterns: Map<String, String>): List<String> {
        val failures = mutableListOf<String>()
        for ((key, pattern) in patterns) {
            val matched = classNames.count { jacocoPatternRegex(pattern).matches(it) }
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

    fun jacocoReportClassNames(report: File): List<String> {
        val factory = DocumentBuilderFactory.newInstance()
        // The report carries a DOCTYPE that names report.dtd; never load it.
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
        val failures = JacocoScope.jacocoScopeFailures(JacocoScope.jacocoReportClassNames(reportFile), floors, patterns)
        if (failures.isNotEmpty()) {
            throw GradleException("jacocoScopeCheck failed:\n" + failures.joinToString("\n") { "  - $it" })
        }
    }
}

tasks.named("check") {
    dependsOn("perfTest", "nativeTagJvmTest", "kitTest", "jacocoTestCoverageVerification", "jacocoScopeCheck")
}
