package org.speckitty.launcher;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

/**
 * What the shared launcher may use (spec-kitty-events#434): the JDK, Jackson (the endpoint and binding files) and event-log's storage
 * layout, never Spring or a service's own packages, so both services can run it in their own layers. Its domain and lifecycle use no file
 * API; it creates no process.
 */
class LauncherBoundaryTest {

  private static final JavaClasses MAIN =
      new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS).importPackages("org.speckitty.launcher");

  @Test
  void theModuleUsesTheJdkJacksonAndTheStorageLayoutOnly() {
    assertThat(MAIN.size()).isPositive();
    classes()
        .should()
        .onlyDependOnClassesThat(
            DescribedPredicate.describe(
                "the JDK, Jackson, this module or event-log's LedgerLayout",
                (JavaClass c) ->
                    c.getPackageName().startsWith("java.")
                        || c.getPackageName().startsWith("tools.jackson.")
                        || c.getPackageName().startsWith("org.speckitty.launcher")
                        || c.getName().equals("org.speckitty.missionstatus.adapter.out.statuslog.LedgerLayout")
                        || c.isPrimitive()
                        || c.isArray()))
        .check(MAIN);
  }

  @Test
  void theDomainAndTheLifecycleUseNoFileApi() {
    noClasses()
        .that()
        .resideInAnyPackage("org.speckitty.launcher.domain..", "org.speckitty.launcher.lifecycle..")
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage("java.nio.file..", "java.io..", "java.nio.channels..", "tools.jackson..")
        .check(MAIN);
  }

  /** FR-010's launcher part: only the filesystem package writes files (the state directory's lock, binding and endpoint file). */
  @Test
  void onlyTheFilesystemPackageWritesFiles() {
    noClasses()
        .that()
        .resideOutsideOfPackage("org.speckitty.launcher.filesystem..")
        .should()
        .callCodeUnitWhere(org.speckitty.missionstatus.architecture.FileWriteApis.jdkOpenForWriteApi())
        .check(MAIN);
  }

  @Test
  void theLauncherCreatesNoProcess() {
    noClasses()
        .should()
        .dependOnClassesThat(DescribedPredicate.describe("ProcessBuilder", (JavaClass c) -> c.getName().equals("java.lang.ProcessBuilder")))
        .orShould()
        .callMethodWhere(
            DescribedPredicate.describe(
                "Runtime.exec", (JavaMethodCall c) -> c.getTargetOwner().getName().equals("java.lang.Runtime") && c.getName().equals("exec")))
        .check(MAIN);
  }
}
