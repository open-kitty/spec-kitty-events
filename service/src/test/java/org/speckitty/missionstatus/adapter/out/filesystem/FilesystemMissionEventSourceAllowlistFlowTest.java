package org.speckitty.missionstatus.adapter.out.filesystem;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.speckitty.missionstatus.adapter.out.filesystem.Allowlist.Access;
import org.speckitty.missionstatus.adapter.out.filesystem.Allowlist.OpenMode;
import org.speckitty.missionstatus.adapter.out.filesystem.Allowlist.PathClass;
import org.speckitty.missionstatus.application.query.port.in.dto.StreamScope;
import org.speckitty.missionstatus.application.query.port.in.Subscription;
import org.speckitty.missionstatus.domain.model.MissionId;
import org.speckitty.missionstatus.testsupport.Rows;

/**
 * The flow-level allowlist and read-only checks (AC-10a, AC-16a..16d): the full fixture flow through the real service over the real
 * source, under the recorder, over a storage directory (spec-kitty-events#418). Every access is on the allowlist and read-only, each
 * Mission is read from its own folder by its id and from nowhere else (no {@code meta.json}, no lock or quarantine file, no planning file),
 * and the storage is the same after as before.
 */
class FilesystemMissionEventSourceAllowlistFlowTest {

  @TempDir Path sandbox;
  Path root;
  AdapterServiceHarness harness;

  @BeforeEach
  void setUp() throws IOException {
    root = Files.createDirectory(sandbox.resolve("kitty-events"));
    buildProject(root, "");
    harness = new AdapterServiceHarness(root);
  }

  /** Two Missions of the storage, with decoys beside each ledger that the service must never open. */
  static void buildProject(Path root, String configExtra) {
    AdapterServiceHarness.write(root.resolve("config.yaml"), "project:\n  slug: fixture-project\n" + configExtra);
    Path alpha = AdapterServiceHarness.mission(root, AdapterServiceHarness.ALPHA, Rows.ALPHA_ID, null, AdapterServiceHarness.laneRow(1, "WP01", "planned", "claimed"));
    AdapterServiceHarness.write(alpha.resolve("meta.json"), "{\"mission_id\":\"" + Rows.ALPHA_ID + "\"}");
    AdapterServiceHarness.write(alpha.resolve("tasks/WP01.md"), "---\nwork_package_id: WP01\n---\n");
    AdapterServiceHarness.write(alpha.resolve("status.events.jsonl.lock"), "");
    AdapterServiceHarness.write(alpha.resolve("status.events.jsonl.torn"), "{\"torn\n");
    Path beta = AdapterServiceHarness.mission(root, AdapterServiceHarness.BETA, Rows.BETA_ID, null, AdapterServiceHarness.laneRow(1, "WP09", "planned", "claimed"));
    AdapterServiceHarness.write(beta.resolve("lanes.json"), "{\"decoy\":\"never read\"}");
  }

  /** The whole fixture flow: the listing and a Mission history through {@code MissionStatusQuery}, plus Mission-scoped and unscoped streams. */
  static void runFlow(AdapterServiceHarness h) throws Exception {
    h.overviews();
    h.query.missionHistory(Rows.ALPHA_ID, new org.speckitty.missionstatus.application.query.port.in.dto.HistoryRequest(List.of(), false, null, null));
    h.query.mission(Rows.BETA_ID);
    h.query.changesSince(new StreamScope.All(), Optional.empty());
    for (StreamScope scope : List.of(StreamScope.mission(new MissionId(Rows.ALPHA_ID)), StreamScope.mission(new MissionId(Rows.BETA_ID)))) {
      // a resume from an id the ledger does not hold reads the whole ledger (the scan, Q-6), as the former start cursor did
      h.query.changesSince(scope, Optional.of(Rows.id(999_999)));
      try (Subscription scoped = h.query.subscribe(scope, Optional.of(Rows.id(999_999)))) {
        h.executor.tick();
        h.clock.advance(java.time.Duration.ofSeconds(2));
        h.executor.tick();
      }
    }
    try (Subscription all = h.query.subscribe(new StreamScope.All(), Optional.empty())) {
      h.executor.tick();
    }
  }

  // ---- AC-10a -------------------------------------------------------------------------------------------------------------------

  @Test
  void everyReadOfTheFlowIsOnTheAllowlistAndReadsTheLedgersOnly() throws Exception {
    runFlow(harness);

    List<Access> accesses = harness.recorder.accesses();
    assertThat(accesses).isNotEmpty();
    assertThat(harness.recorder.violations()).as("accesses outside the allowlist").isEmpty();

    List<String> paths = accesses.stream().filter(a -> a.mode() == OpenMode.READ).map(Access::path).distinct().sorted().toList();
    assertThat(paths).containsExactly(Rows.ALPHA_ID + "/status.events.jsonl", Rows.BETA_ID + "/status.events.jsonl");
  }

  @Test
  void aReadOfAWorkPackageFileIsFlaggedByTheRecorderPositiveControl() throws Exception {
    runFlow(harness);
    harness.recorder.record(root.resolve(Rows.ALPHA_ID).resolve("tasks/WP01.md"), OpenMode.READ);
    assertThat(harness.recorder.violations()).hasSize(1).first().satisfies(v -> assertThat(v.access().path()).endsWith("tasks/WP01.md"));
  }

  @Test
  void aReadOfMetaJsonIsFlaggedByTheRecorderPositiveControl() throws Exception {
    runFlow(harness);
    harness.recorder.record(root.resolve(Rows.ALPHA_ID).resolve("meta.json"), OpenMode.READ);
    assertThat(harness.recorder.violations()).hasSize(1);
  }

  // ---- AC-16a -------------------------------------------------------------------------------------------------------------------

  @Test
  void noAccessOfTheFlowIsAnythingButReadOnly() throws Exception {
    runFlow(harness);
    assertThat(harness.recorder.accesses()).allMatch(access -> access.mode().readOnly(), "read-only mode");
    assertThat(harness.recorder.accesses()).extracting(Access::mode).doesNotContain(OpenMode.CREATE, OpenMode.WRITE, OpenMode.APPEND, OpenMode.TRUNCATE, OpenMode.DELETE_ON_CLOSE, OpenMode.RENAME, OpenMode.DELETE);
  }

  @Test
  void aWriteOpenIsFlaggedByTheRecorderPositiveControl() throws Exception {
    runFlow(harness);
    harness.recorder.record(root.resolve(Rows.ALPHA_ID).resolve("status.events.jsonl"), OpenMode.APPEND);
    assertThat(harness.recorder.violations()).hasSize(1).first().satisfies(v -> assertThat(v.reason()).contains("not read-only"));
  }

  // ---- AC-16c -------------------------------------------------------------------------------------------------------------------

  @Test
  void anUnknownConfigKeyChangesNothingAndThePersonalConfigIsNeverRead() throws Exception {
    List<String> answers = new ArrayList<>();
    for (String key : new String[] {"example:\n  flag: true\n", "example:\n  flag: false\n", ""}) {
      Path project = Files.createDirectory(sandbox.resolve("key-" + answers.size()));
      Path personal = sandbox.resolve("home-" + answers.size() + "/spec-kitty/config.toml");
      AdapterServiceHarness.write(personal, "[example]\nflag = true\n");
      AdapterServiceHarness.write(project.resolve("config.toml"), "[example]\nflag = true\n");
      buildProject(project, key);
      AdapterServiceHarness h = new AdapterServiceHarness(project);
      runFlow(h);
      assertThat(h.recorder.accesses()).as("key=[" + key.strip() + "]").noneMatch(access -> access.path().endsWith("config.toml"));
      assertThat(h.recorder.violations()).isEmpty();
      answers.add(h.overviews().toString());
    }
    assertThat(answers).hasSize(3);
    assertThat(answers.get(1)).isEqualTo(answers.get(0));
    assertThat(answers.get(2)).isEqualTo(answers.get(0));
  }

  // ---- AC-16b -------------------------------------------------------------------------------------------------------------------

  @Test
  void theProjectIsTheSameAfterTheFlowAsBefore() throws Exception {
    List<String> before = fingerprint(root);
    runFlow(harness);
    assertThat(fingerprint(root)).as("content hash, listing names and counts (lock and temp names included), modification times").isEqualTo(before);
  }

  /** Every entry under {@code root}: relative path, type, size, modification time, and for a file its SHA-256. */
  static List<String> fingerprint(Path root) {
    try (Stream<Path> walk = Files.walk(root)) {
      List<Path> all = walk.sorted().toList();
      List<String> lines = new ArrayList<>();
      for (Path path : all) {
        String relative = root.relativize(path).toString();
        if (Files.isDirectory(path)) {
          try (Stream<Path> children = Files.list(path)) {
            lines.add("D " + relative + " children=" + children.map(child -> child.getFileName().toString()).sorted().toList() + " mtime=" + Files.getLastModifiedTime(path));
          }
        } else {
          lines.add("F " + relative + " size=" + Files.size(path) + " mtime=" + Files.getLastModifiedTime(path) + " sha=" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));
        }
      }
      return lines;
    } catch (IOException failure) {
      throw new UncheckedIOException(failure);
    } catch (java.security.NoSuchAlgorithmException impossible) {
      throw new IllegalStateException(impossible);
    }
  }

  // ---- AC-16d -------------------------------------------------------------------------------------------------------------------

  @Test
  void aProjectWhoseDirectoriesAreReadOnlyIsServedTheSame() throws Exception {
    assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"), "POSIX permissions are unavailable on this file system (Windows)");
    String expected = harness.overviews().toString();
    List<Path> directories;
    try (Stream<Path> walk = Files.walk(root)) {
      directories = walk.filter(Files::isDirectory).toList();
    }
    Set<PosixFilePermission> readOnly = java.nio.file.attribute.PosixFilePermissions.fromString("r-xr-xr-x");
    Set<PosixFilePermission> normal = java.nio.file.attribute.PosixFilePermissions.fromString("rwxr-xr-x");
    try {
      try {
        for (Path directory : directories) {
          Files.setPosixFilePermissions(directory, readOnly);
        }
      } catch (UnsupportedOperationException notPosix) {
        skip("the file system has no POSIX permissions");
      }
      // Enforcement test: a root user, or a file system that ignores the bits, can still create a file.
      Path probe = root.resolve("write-probe");
      boolean enforced;
      try {
        Files.createFile(probe);
        Files.delete(probe);
        enforced = false;
      } catch (IOException denied) {
        enforced = true;
      }
      if (!enforced) {
        skip("read-only directories are not enforced here (running as root, or a file system that ignores permissions)");
      }
      AdapterServiceHarness readOnlyRun = new AdapterServiceHarness(root);
      assertThat(readOnlyRun.overviews().toString()).isEqualTo(expected);
      assertThat(readOnlyRun.recorder.violations()).isEmpty();
    } finally {
      for (Path directory : directories) {
        Files.setPosixFilePermissions(directory, normal);
      }
    }
  }

  private static void skip(String reason) {
    String line = "NOT RUN ON THIS LEG: " + reason;
    System.out.println(line);
    assumeTrue(false, line);
  }
}
