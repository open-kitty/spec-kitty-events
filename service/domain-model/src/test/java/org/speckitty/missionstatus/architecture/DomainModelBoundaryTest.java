package org.speckitty.missionstatus.architecture;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.EvaluationResult;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.speckitty.missionstatus.architecture.fixture.ConcurrencyUsingType;
import org.speckitty.missionstatus.architecture.fixture.ConformingType;
import org.speckitty.missionstatus.architecture.fixture.FileReadingType;

/**
 * The domain-model boundary (#6192): the model package is framework-free and uses no file API. Its classes depend only on the module's own
 * packages and on the JDK packages the query service's rule 1b allows the domain (java.lang, java.util but not java.util.concurrent,
 * java.time, java.math, java.security, java.nio.charset). The allowlist keeps out every framework, JSON library, java.io and java.nio.file
 * (it is the root rule's set, so APIs inside those packages, such as java.util.zip, are not singled out). The wire package, the strict
 * I-JSON reader and the JCS writer (spec-kitty-events#436, FR-023/FR-024), may also use the Jackson 3 tree and the JCS number formatter
 * ({@code org.erdtman.jcs}), and the {@link java.io.IOException} that formatter declares; no file API. The fold package (the one fold,
 * FR-010) may use the wire package's values and the model, and no library.
 *
 * <p>Non-vacuity: the rule imports exactly this module's production classes (the {@code module.mainClasses} property the build sets)
 * and every type in {@link #EXTRACTED_TYPES} must be among them; planted violations prove it fires.
 */
class DomainModelBoundaryTest {

  /**
   * The top-level types this module held when it was extracted (#6192) and still holds; each must still be imported and checked.
   * {@code LifecycleEvent} (now {@code MissionEvent}) and {@code SupportedSchemaRange} left with the read service's derived views, and
   * {@code StatusEvent}, the 12.x lane row, left with Events 12, and with it {@code Lane}, the closed vocabulary, and {@code Topology}, Core's layout (#380, Operator rulings of 25 December 2026).
   * The Python-parity reading ({@code Actor}, {@code LineKind}, {@code MalformedReason}, {@code PyText}, {@code StatusSnapshot},
   * {@code WpState}) left with the one fold (#436, WP04), and {@code LedgerLine} moved into its package.
   */
  static final List<String> EXTRACTED_TYPES = List.of("CodePoints", "Diagnostic", "DiagnosticCode", "MissionId", "TailClassification");

  static final String MODEL = "org.speckitty.missionstatus.domain.model..";
  static final String WIRE = "org.speckitty.missionstatus.domain.wire..";
  static final String FOLD = "org.speckitty.missionstatus.domain.fold..";

  static final ArchRule BOUNDARY =
      classes().that().resideOutsideOfPackages(WIRE, FOLD).should().onlyDependOnClassesThat(
              resideInAnyPackage(MODEL, "java.lang..", "java.util..", "java.time..", "java.math..", "java.security..", "java.nio.charset..")
                  .and(resideOutsideOfPackage("java.util.concurrent..")))
          .as("domain-model depends only on itself and java.lang, java.util (not concurrent), java.time, java.math, java.security,"
              + " java.nio.charset (so no framework, JSON library, java.io or java.nio.file)");

  static final ArchRule WIRE_BOUNDARY =
      classes().that().resideInAPackage(WIRE).should().onlyDependOnClassesThat(
              resideInAnyPackage(WIRE, MODEL, "java.lang..", "java.util..", "java.math..", "java.nio.charset..", "java.nio", "java.time..",
                      "tools.jackson.core..", "tools.jackson.databind..", "org.erdtman.jcs..")
                  .or(com.tngtech.archunit.base.DescribedPredicate.describe("java.io.IOException",
                      (com.tngtech.archunit.core.domain.JavaClass type) -> type.getName().equals("java.io.IOException")))
                  .and(resideOutsideOfPackage("java.util.concurrent..")))
          .as("domain-model's wire package depends only on domain-model, the domain's JDK packages, the Jackson 3 tree and the JCS number"
              + " formatter");

  /** The one fold (#436, FR-010) reads the wire package's lines and values and the model's vocabulary, and nothing else: no JSON library. */
  static final ArchRule FOLD_BOUNDARY =
      classes().that().resideInAPackage(FOLD).should().onlyDependOnClassesThat(
              resideInAnyPackage(FOLD, WIRE, MODEL, "java.lang..", "java.util..", "java.math..")
                  .and(resideOutsideOfPackage("java.util.concurrent..")))
          .as("domain-model's fold package depends only on the fold, the wire values, the model and the domain's JDK packages");

  static JavaClasses moduleClasses() {
    String path = System.getProperty("module.mainClasses");
    assertThat(path).as("the module.mainClasses system property (set by this module's build script)").isNotBlank();
    List<Path> roots = Arrays.stream(path.split(java.io.File.pathSeparator)).map(Path::of).toList();
    return new ClassFileImporter().importPaths(roots);
  }

  @Test
  void theModuleClassesHoldTheBoundary() {
    JavaClasses classes = moduleClasses();
    for (String type : EXTRACTED_TYPES) {
      assertThat(classes.contain("org.speckitty.missionstatus.domain.model." + type)).as("%s is imported and checked", type).isTrue();
    }

    EvaluationResult result = BOUNDARY.evaluate(classes);
    assertThat(result.hasViolation()).as("violations:%n%s", result.getFailureReport()).isFalse();
    EvaluationResult fold = FOLD_BOUNDARY.evaluate(classes);
    assertThat(fold.hasViolation()).as("violations:%n%s", fold.getFailureReport()).isFalse();
    assertThat(classes.contain("org.speckitty.missionstatus.domain.fold.LedgerFold")).as("the fold package is imported and checked").isTrue();
    EvaluationResult wire = WIRE_BOUNDARY.evaluate(classes);
    assertThat(wire.hasViolation()).as("violations:%n%s", wire.getFailureReport()).isFalse();
    assertThat(classes.contain("org.speckitty.missionstatus.domain.wire.Jcs")).as("the wire package is imported and checked").isTrue();
  }

  @Test
  void aFileApiDependencyBreaksTheBoundary() {
    assertThat(BOUNDARY.evaluate(new ClassFileImporter().importClasses(FileReadingType.class)).hasViolation()).isTrue();
  }

  @Test
  void aConcurrencyDependencyBreaksTheBoundary() {
    assertThat(BOUNDARY.evaluate(new ClassFileImporter().importClasses(ConcurrencyUsingType.class)).hasViolation()).isTrue();
  }

  @Test
  void aConformingTypeHoldsTheBoundary() {
    assertThat(BOUNDARY.evaluate(new ClassFileImporter().importClasses(ConformingType.class)).hasViolation()).isFalse();
  }
}
