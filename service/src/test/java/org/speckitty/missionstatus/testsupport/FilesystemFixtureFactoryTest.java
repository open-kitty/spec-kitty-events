package org.speckitty.missionstatus.testsupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.speckitty.missionstatus.adapter.out.filesystem.RecordingAllowlistAccess;
import org.speckitty.missionstatus.application.query.port.in.exceptions.MissionStatusUnavailable;
import org.speckitty.missionstatus.application.query.port.in.dto.PageRequest;
import org.speckitty.missionstatus.domain.model.DiagnosticCode;
import org.speckitty.missionstatus.testsupport.ConformanceTree.TreeFixture;
import org.speckitty.missionstatus.testsupport.FilesystemFixtureFactory.Built;

/**
 * The shared plumbing of the golden suite (T048): the static fixture tree is copied into a scratch directory and materialised by the
 * same materialisation step the Python side ran, with no git binary, then served by the real service over the real adapter.
 */
class FilesystemFixtureFactoryTest {

  private static TreeFixture fixture(String tag, String name) {
    return ConformanceTree.fixturesOf(tag).stream().filter(candidate -> candidate.name().equals(name)).findFirst().orElseThrow();
  }

  private static Path materialise(TreeFixture fixture) throws IOException {
    Path root = Files.createDirectories(ScratchDirs.create().resolve("project"));
    FixtureMaterialisation.materialise(fixture.dir(), root);
    return root;
  }


  @Test
  void theProvisioningInputsAreNotCopiedIntoTheProjectRoot() throws IOException {
    Path root = materialise(fixture("symlink", "symlinked-ledger"));

    for (String name : List.of("golden", "SYMLINK_PLAN", "outside")) {
      assertThat(root.resolve(name)).as(name).doesNotExist();
    }
    assertThat(root.resolve("kitty-specs")).isDirectory();
  }

  @Test
  void aSymlinkPlanCreatesLinksAtTestTime() throws IOException {
    Path root = materialise(fixture("symlink", "symlinked-ledger"));
    Path link = root.resolve("kitty-specs/symlink-symlinked-ledger/status.events.jsonl");

    assertThat(Files.isSymbolicLink(link)).isTrue();
    assertThat(Files.readSymbolicLink(link).toString()).isEqualTo("status.events.real.jsonl");
    assertThat(root.resolve("SYMLINK_PLAN")).doesNotExist();
  }

  @Test
  void anOutsideTargetPointsIntoASiblingDirectoryOfTheProjectRoot() throws IOException {
    Path root = materialise(fixture("symlink", "mission-directory-escapes-root"));
    Path link = root.resolve("kitty-specs/symlink-mission-directory-escapes-root");

    assertThat(Files.isSymbolicLink(link)).isTrue();
    Path real = link.toRealPath();
    assertThat(real.startsWith(root.toRealPath())).as("the link leaves the project root").isFalse();
    assertThat(real.resolve("meta.json")).isRegularFile();
    assertThat(real.getParent()).isEqualTo(root.toRealPath().resolveSibling("outside"));
  }

  @Test
  void aTreeFixtureIsServedByTheRealServiceOverTheRealAdapter() {
    Built built = FilesystemFixtureFactory.fromTree(fixture("interleaved", "two-missions").dir());

    assertThat(built.query().missions(new PageRequest(50, null)).items()).extracting(item -> item.slug()).containsExactlyInAnyOrder("interleaved-alpha", "interleaved-beta");
    assertThat(built.source()).isNotNull();
    assertThat(built.handles().allowlistRecorder()).as("no recorder was given").isNull();
  }

  @Test
  void aRecordingTreeFixtureReportsItsAccessesAndNoViolations() {
    Built built = FilesystemFixtureFactory.fromTreeRecording(fixture("interleaved", "two-missions").dir());

    built.query().missions(new PageRequest(50, null));

    assertThat(built.handles().allowlistAccessCount()).isPositive();
    assertThat(built.handles().allowlistViolations()).isEmpty();
  }

  @Test
  void aRecorderThatWasGivenIsExposedAndSeesOnlyAllowedReads() {
    Built built = FilesystemFixtureFactory.fromTree(fixture("interleaved", "two-missions").dir(), RecordingAllowlistAccess::new);

    built.query().missions(new PageRequest(50, null));

    RecordingAllowlistAccess recorder = built.handles().allowlistRecorder();
    assertThat(recorder).isNotNull();
    assertThat(recorder.accesses()).isNotEmpty();
    assertThat(recorder.violations()).isEmpty();
  }

  @Test
  void aSpecIsWrittenAsATreeAndServedByTheSameService() {
    FixtureSpec spec = PortFixtures.interleavedPair();

    Built built = FilesystemFixtureFactory.fromSpec(spec);

    assertThat(built.root().resolve(".kittify")).as("no project configuration is written: none is read").doesNotExist();
    assertThat(built.query().missions(new PageRequest(null, null)).items()).hasSize(2);
  }

  @Test
  void anAbsentLedgerWritesNoFile() throws IOException {
    FixtureSpec spec = new FixtureSpec(List.of(FixtureSpec.Mission.of("alpha", Rows.meta(Rows.ALPHA_ID, "alpha", PortFixtures.CREATED), null)));

    Built built = FilesystemFixtureFactory.fromSpec(spec);

    assertThat(built.root().resolve(".git")).doesNotExist();
    assertThat(built.root().resolve("kitty-specs/alpha/status.events.jsonl")).doesNotExist();
    assertThat(built.query().missions(new PageRequest(null, null)).items()).hasSize(1);
  }

  @Test
  void aTornTailIsRefusedThroughTheFilesystemSourceAndTheDiagnosticIsRecorded() {
    String torn = Rows.status(Rows.id(1), "2026-09-01T10:00:00Z", "WP01", "planned", "claimed") + "{\"actor\":\"claude\",\"at\":\"2026-09-01T10:10:";
    Built built = FilesystemFixtureFactory.fromSpec(FixtureSpec.of(PortFixtures.mission("alpha", Rows.ALPHA_ID, PortFixtures.CREATED, torn)));

    assertThatThrownBy(() -> built.query().missions(new PageRequest(null, null))).isInstanceOfSatisfying(MissionStatusUnavailable.class, refusal -> assertThat(refusal.code()).isEqualTo(DiagnosticCode.LEDGER_TORN_TAIL));
    assertThat(built.diagnostics()).isNotEmpty();
  }

  @Test
  void theFixturesOnDiskAreExactlyTheOnesTheManifestCounts() throws IOException {
    try (var classDirectories = Files.list(ConformanceTree.root())) {
      assertThat(classDirectories.filter(Files::isDirectory).map(dir -> dir.getFileName().toString()).toList())
          .as("class directories")
          .containsExactlyInAnyOrderElementsOf(ConformanceTree.classes().stream().map(ConformanceTree.ClassEntry::tag).toList());
    }
    for (ConformanceTree.ClassEntry entry : ConformanceTree.classes()) {
      try (var directories = Files.list(ConformanceTree.root().resolve(entry.tag()))) {
        assertThat(directories.filter(Files::isDirectory).map(dir -> dir.getFileName().toString()).toList())
            .as(entry.tag())
            .containsExactlyInAnyOrderElementsOf(entry.fixtures().stream().map(ConformanceTree.TreeFixture::name).toList());
      }
    }
  }
}
