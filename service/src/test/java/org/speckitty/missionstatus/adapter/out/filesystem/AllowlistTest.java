package org.speckitty.missionstatus.adapter.out.filesystem;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.speckitty.missionstatus.adapter.out.filesystem.Allowlist.Access;
import org.speckitty.missionstatus.adapter.out.filesystem.Allowlist.OpenMode;
import org.speckitty.missionstatus.adapter.out.filesystem.Allowlist.PathClass;

/** The explicit read allowlist (FR-010 items 1-6, AC-10a at primitive level): what is classified, what is refused, which modes. */
class AllowlistTest {

  @TempDir Path root;

  private Optional<PathClass> classify(String relative) {
    return Allowlist.classify(root, root.resolve(relative));
  }

  @Test
  void theConstantListsEveryFr010ItemInOrder() {
    assertThat(Allowlist.PATTERNS).containsExactly("<mission-dir>/status.events.jsonl", "<mission-dir>/meta.json", "kitty-specs/ (names only)");
    assertThat(Allowlist.ENTRIES).hasSameSizeAs(Allowlist.PATTERNS);
  }

  @Test
  void theMissionDirectoryFilesAreClassifiedWhereverTheCallerNamesTheDirectory() {
    assertThat(classify("kitty-specs/m-01ABCDEF/status.events.jsonl")).contains(PathClass.LEDGER);
    assertThat(classify("kitty-specs/m-01ABCDEF/meta.json")).contains(PathClass.MISSION_META);
    assertThat(classify("kitty-specs/m-01ABCDEF")).contains(PathClass.MISSION_DIR);
    assertThat(classify("kitty-specs")).contains(PathClass.SPECS_DIR);
    // a directory the caller names elsewhere in the project (the service resolves no coordination worktree by itself)
    assertThat(classify(".worktrees/m-01ABCDEF-coord/kitty-specs/m-01ABCDEF/status.events.jsonl")).contains(PathClass.LEDGER);
    assertThat(classify(".worktrees/m-01ABCDEF-coord/kitty-specs/m-01ABCDEF/meta.json")).contains(PathClass.MISSION_META);
  }

  @Test
  void theProjectRootIsClassifiedAndNothingOutsideIs() {
    assertThat(Allowlist.classify(root, root)).contains(PathClass.PROJECT_ROOT);
    assertThat(Allowlist.classify(root, root.getParent().resolve("elsewhere").resolve("HEAD"))).isEmpty();
  }

  @Test
  void nothingElseInTheTreeMayBeRead() {
    List<String> neverRead =
        List.of(
            "tasks/WP01.md",
            "kitty-specs/m-01ABCDEF/tasks/WP01.md",
            "kitty-specs/m-01ABCDEF/spec.md",
            "kitty-specs/m-01ABCDEF/plan.md",
            "kitty-specs/m-01ABCDEF/status.json",
            "kitty-specs/m-01ABCDEF/lanes.json",
            "kitty-specs/m-01ABCDEF/research/notes.md",
            "config.toml",
            ".kittify/config.yaml",
            ".kittify/metadata.yaml",
            ".kittify/charter/charter.md",
            ".git/HEAD",
            ".git/packed-refs",
            ".git/refs/heads/main",
            ".git/config",
            "kitty-specs/../secret",
            "kitty-specs/./m/meta.json");
    for (String path : neverRead) {
      Optional<PathClass> pathClass = classify(path);
      assertThat(pathClass.isPresent() && Allowlist.permits(pathClass.get(), OpenMode.READ)).as(path).isFalse();
    }
    assertThat(classify("kitty-specs/../secret")).isEmpty();
    assertThat(Allowlist.classify(root, root.getParent().resolve("elsewhere").resolve("config.toml"))).isEmpty();
  }

  @Test
  void classesPermitReadsAndStatsAndNeverAWrite() {
    for (PathClass pathClass : PathClass.values()) {
      for (OpenMode mode : OpenMode.values()) {
        if (!mode.readOnly()) {
          assertThat(Allowlist.permits(pathClass, mode)).as(pathClass + " " + mode).isFalse();
        }
      }
    }
    assertThat(Allowlist.permits(PathClass.LEDGER, OpenMode.READ)).isTrue();
    assertThat(Allowlist.permits(PathClass.SPECS_DIR, OpenMode.LIST)).isTrue();
    assertThat(Allowlist.permits(PathClass.MISSION_DIR, OpenMode.STAT)).isTrue();
    assertThat(Allowlist.permits(PathClass.MISSION_DIR, OpenMode.READ)).isFalse();
    assertThat(Allowlist.permits(PathClass.MISSION_DIR, OpenMode.LIST)).isFalse();
    assertThat(Allowlist.permits(PathClass.LEDGER, OpenMode.LIST)).isFalse();
  }

  @Test
  void aSequenceOfAllowedAccessesHasNoViolation() {
    List<Access> sequence =
        List.of(
            new Access(PathClass.SPECS_DIR, "kitty-specs", OpenMode.LIST),
            new Access(PathClass.MISSION_META, "kitty-specs/m/meta.json", OpenMode.READ),
            new Access(PathClass.LEDGER, "kitty-specs/m/status.events.jsonl", OpenMode.READ));
    assertThat(Allowlist.violations(sequence)).isEmpty();
  }

  @Test
  void anUnclassifiedAccessAndAnyWriteModeAreViolations() {
    Access unclassified = new Access(null, "kitty-specs/m/tasks/WP01.md", OpenMode.READ);
    Access write = new Access(PathClass.LEDGER, "kitty-specs/m/status.events.jsonl", OpenMode.WRITE);
    List<Allowlist.Violation> violations = Allowlist.violations(List.of(unclassified, write));
    assertThat(violations).extracting(Allowlist.Violation::access).containsExactly(unclassified, write);
    for (OpenMode mode : OpenMode.values()) {
      if (!mode.readOnly()) {
        assertThat(Allowlist.violations(List.of(new Access(PathClass.LEDGER, "kitty-specs/m/status.events.jsonl", mode))))
            .as(mode.name())
            .hasSize(1);
      }
    }
  }
}
