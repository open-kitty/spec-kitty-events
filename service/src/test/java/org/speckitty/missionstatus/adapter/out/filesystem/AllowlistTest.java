package org.speckitty.missionstatus.adapter.out.filesystem;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.speckitty.missionstatus.adapter.out.filesystem.Allowlist.Access;
import org.speckitty.missionstatus.adapter.out.filesystem.Allowlist.OpenMode;
import org.speckitty.missionstatus.adapter.out.filesystem.Allowlist.PathClass;

/**
 * The allowlist (FR-010) of the storage directory (spec-kitty-events#418): its listing, each Mission folder named by a Mission id and the
 * folder's status ledger, and nothing else: no {@code meta.json}, no {@code kitty-specs/}, no planning file, read-only modes only.
 */
class AllowlistTest {

  private static final Path STORAGE = Path.of("/srv/project/kitty-events");
  private static final String ID = "01J01000000000000000000001";

  private static Optional<PathClass> classify(String relative) {
    return Allowlist.classify(STORAGE, relative.isEmpty() ? STORAGE : STORAGE.resolve(relative));
  }

  @Test
  void theConstantNamesTheLedgerAndTheStorageListingOnly() {
    assertThat(Allowlist.PATTERNS).containsExactly("<storage>/<mission_id>/status.events.jsonl", "<storage>/<mission_id>/mission.events.jsonl",
        "<storage>/ (names only)");
  }

  @Test
  void theStorageAMissionFolderAndItsLedgerAreClassified() {
    assertThat(classify("")).contains(PathClass.STORAGE_DIR);
    assertThat(classify(ID)).contains(PathClass.MISSION_DIR);
    assertThat(classify(ID + "/status.events.jsonl")).contains(PathClass.LEDGER);
    assertThat(classify(ID + "/mission.events.jsonl")).contains(PathClass.MISSION_LEDGER);
    assertThat(classify(ID + "/mission.events.jsonl.lock")).isEmpty();
  }

  @Test
  void nothingElseIsOnTheAllowlist() {
    for (String path :
        List.of(
            ID + "/meta.json",
            ID + "/status.events.jsonl.lock",
            ID + "/status.events.jsonl.torn",
            "kitty-specs/m/status.events.jsonl",
            "not-a-mission-id/status.events.jsonl",
            ID.toLowerCase(java.util.Locale.ROOT) + "/status.events.jsonl",
            ID + "/../secret",
            ID + "/./status.events.jsonl")) {
      assertThat(classify(path)).as(path).isEmpty();
    }
    assertThat(Allowlist.classify(STORAGE, Path.of("/srv/project/kitty-specs/m/meta.json"))).as("outside the storage").isEmpty();
  }

  @Test
  void onlyReadOnlyModesOfTheirClassArePermitted() {
    List<Access> fine =
        List.of(
            new Access(PathClass.STORAGE_DIR, "", OpenMode.LIST),
            new Access(PathClass.MISSION_DIR, ID, OpenMode.REALPATH),
            new Access(PathClass.LEDGER, ID + "/status.events.jsonl", OpenMode.READ));
    assertThat(Allowlist.violations(fine)).isEmpty();
    for (OpenMode mode : OpenMode.values()) {
      if (!mode.readOnly()) {
        assertThat(Allowlist.violations(List.of(new Access(PathClass.LEDGER, ID + "/status.events.jsonl", mode)))).as(mode.name()).hasSize(1);
      }
    }
    assertThat(Allowlist.violations(List.of(new Access(PathClass.MISSION_DIR, ID, OpenMode.READ)))).hasSize(1);
    assertThat(Allowlist.violations(List.of(new Access(null, ID + "/meta.json", OpenMode.READ)))).hasSize(1);
  }
}
