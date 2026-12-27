package org.speckitty.commandcli.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.Architectures.onionArchitecture;
import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.core.importer.Location;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The onion layout of the write service (charter: ArchUnit onion and boundary rules are mandatory for service modules; plan C-003).
 * The domain is framework-free and file-free, the application depends only on the domain, adapters never depend on each other, and
 * nothing but configuration wires them together.
 */
class ArchitectureRulesTest {

  static final String ROOT = "org.speckitty.commandcli";

  /**
   * No process creation (ProcessBuilder, Process, Runtime.exec) anywhere: the service runs no git and no other program (#404, the
   * configured root replaced the git-verified root checkout). Reading the current pid (ProcessHandle) is not process creation and stays
   * allowed. Shared with ProcessCreationRuleTest.
   */
  static final ArchRule NO_PROCESS_CREATION =
      noClasses()
          .should()
          .dependOnClassesThat(
              DescribedPredicate.describe(
                  "ProcessBuilder or Process",
                  (JavaClass c) -> c.getName().equals("java.lang.ProcessBuilder") || c.getName().equals("java.lang.Process")))
          .orShould()
          .callMethodWhere(
              DescribedPredicate.describe(
                  "Runtime.exec",
                  (JavaMethodCall c) -> c.getTargetOwner().getName().equals("java.lang.Runtime") && c.getName().equals("exec")))
          .as("no process creation");

  private static JavaClasses main;

  @BeforeAll
  static void importMainClasses() {
    main =
        new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .withImportOption((Location location) -> !location.contains("/classes/java/aotTest/"))
            .importPackages(ROOT);
  }

  @Test
  void theProductionClassSetIsNotEmpty() {
    assertThat(main.size()).isPositive();
  }

  @Test
  void theLayersFormAnOnion() {
    ArchRule rule =
        onionArchitecture()
            .domainModels(ROOT + ".domain..")
            .applicationServices(ROOT + ".application..")
            .adapter("http", ROOT + ".adapter.in.http..")
            .adapter("filesystem", ROOT + ".adapter.out.filesystem..")
            .adapter("mission", ROOT + ".adapter.out.mission..")
            .adapter("statuslog", ROOT + ".adapter.out.statuslog..")
            .ignoreDependency(
                com.tngtech.archunit.base.DescribedPredicate.describe("configuration", c -> c.getPackageName().startsWith(ROOT + ".config")),
                com.tngtech.archunit.base.DescribedPredicate.alwaysTrue())
            .withOptionalLayers(true);
    rule.check(main);
  }

  @Test
  void theDomainUsesNoFrameworkAndNoFiles() {
    noClasses()
        .that()
        .resideInAPackage(ROOT + ".domain..")
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage("org.springframework..", "tools.jackson..", "com.fasterxml..", "jakarta..", "java.nio.file..", "java.io..", "java.nio.channels..")
        .allowEmptyShould(true)
        .check(main);
  }

  @Test
  void theApplicationUsesNoWebFrameworkAndNoFiles() {
    noClasses()
        .that()
        .resideInAPackage(ROOT + ".application..")
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage("org.springframework.web..", "jakarta.servlet..", "tools.jackson..", "java.nio.file..", "java.nio.channels..")
        .allowEmptyShould(true)
        .check(main);
  }

  /**
   * The application reads ledgers through domain-model's shared domain (the one line reader and the one fold, FR-010, #436 WP04: both
   * services read a ledger by the same rules), and depends on nothing else of the read side: not the read service, not the event log's
   * adapters.
   */
  @Test
  void theApplicationDependsOnTheSharedDomainOnlyAndNotOnTheReadServiceOrTheEventLog() {
    noClasses()
        .that()
        .resideInAPackage(ROOT + ".application..")
        .should()
        .dependOnClassesThat(
            com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage("org.speckitty.missionstatus..")
                .and(com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackages("org.speckitty.missionstatus.domain.wire..",
                    "org.speckitty.missionstatus.domain.fold..", "org.speckitty.missionstatus.domain.model..")))
        .allowEmptyShould(true)
        .check(main);
  }

  @Test
  void onlyConfigurationDependsOnConfiguration() {
    noClasses()
        .that()
        .resideOutsideOfPackage(ROOT + ".config..")
        .should()
        .dependOnClassesThat()
        .resideInAPackage(ROOT + ".config..")
        .allowEmptyShould(true)
        .check(main);
  }

  @Test
  void theServiceCreatesNoProcess() {
    NO_PROCESS_CREATION.check(main);
  }

  /**
   * The rule covers the modules that run in the service's process too: the event log (the ledger lock, the appender, the codec) and the
   * domain model it reads with (#418 review of #416).
   */
  @Test
  void theModulesItRunsInProcessCreateNoProcessEither() {
    JavaClasses inProcess =
        new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .withImportOption((Location location) -> !location.contains("testFixtures") && !location.contains("test-fixtures"))
            .importPackages("org.speckitty.missionstatus");
    assertThat(inProcess.stream().map(JavaClass::getName))
        .as("the event log's appender and the domain model are imported")
        .anyMatch(name -> name.endsWith(".StatusLogAppender"))
        .anyMatch(name -> name.endsWith(".domain.fold.LedgerFold"));
    NO_PROCESS_CREATION.check(inProcess);
  }
}
