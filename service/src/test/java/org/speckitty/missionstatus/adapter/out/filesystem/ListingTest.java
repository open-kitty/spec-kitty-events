package org.speckitty.missionstatus.adapter.out.filesystem;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.speckitty.missionstatus.adapter.out.filesystem.Allowlist.OpenMode;
import org.speckitty.missionstatus.adapter.out.filesystem.Allowlist.PathClass;
import org.speckitty.missionstatus.application.query.port.out.exceptions.SourceFault;
import org.speckitty.missionstatus.application.query.port.out.exceptions.SourceFault.Kind;

/**
 * The Missions of the storage directory (spec-kitty-events#418): an entry is a Mission when its name is a Mission id and it holds a
 * ledger; the ids are sorted by code point; no {@code meta.json} is read; and the L6/L9/L11 faults.
 */
class ListingTest {

  private static final String A = "01J01000000000000000000001";
  private static final String B = "01J02000000000000000000002";
  private static final String C = "01J0300000000000000000000Z";

  @TempDir Path sandbox;
  Path storage;
  RecordingAllowlistAccess recorder;
  Listing listing;

  @BeforeEach
  void setUp() throws IOException {
    storage = Files.createDirectory(sandbox.resolve("kitty-events"));
    recorder = new RecordingAllowlistAccess(storage);
    listing = new Listing(new SafeFiles(storage, recorder), recorder);
  }

  private void mission(String id) throws IOException {
    Files.writeString(Files.createDirectories(storage.resolve(id)).resolve("status.events.jsonl"), "");
  }

  @Test
  void theMissionsAreTheIdFoldersThatHoldALedgerInCodePointOrder() throws IOException {
    mission(C);
    mission(A);
    mission(B);
    Files.createDirectories(storage.resolve("not-a-mission-id"));
    Files.writeString(storage.resolve("not-a-mission-id").resolve("status.events.jsonl"), "");
    Files.createDirectories(storage.resolve(A.toLowerCase(java.util.Locale.ROOT)));
    Files.createDirectories(storage.resolve("01J04000000000000000000004"));
    Files.writeString(Files.createDirectories(storage.resolve("01J05000000000000000000005")).resolve("meta.json"), "{}");
    Files.writeString(storage.resolve(".gitignore"), "*.lock\n");

    assertThat(listing.missionIds()).containsExactly(A, B, C);
    assertThat(recorder.accesses()).noneMatch(access -> access.path().endsWith("meta.json"));
    assertThat(recorder.violations()).isEmpty();
  }

  @Test
  void anAbsentStorageDirectoryListsNothing() throws IOException {
    Files.delete(storage);
    assertThat(listing.missionIds()).isEmpty();
  }

  @Test
  void anUnlistableStorageDirectoryIsADirectoryFaultRowL11() throws IOException {
    mission(A);
    recorder.failWhen(access -> access.pathClass() == PathClass.STORAGE_DIR && access.mode() == OpenMode.LIST, () -> new AccessDeniedException("injected"));
    assertThatThrownBy(listing::missionIds).isInstanceOfSatisfying(SourceFault.class, fault -> assertThat(fault.kind()).isEqualTo(Kind.DIR_UNREADABLE));
  }

  @Test
  void aMissionFolderIsResolvedByIdAndAnIdOutsideTheGrammarIsRefusedBeforeAnyAccess() throws IOException {
    mission(A);
    assertThat(listing.missionDir(A)).isEqualTo(storage.resolve(A));
    recorder.clear();
    for (String bad : new String[] {"../" + A, A.toLowerCase(java.util.Locale.ROOT), A + "/x", "", "kitty-specs"}) {
      assertThatThrownBy(() -> listing.missionDir(bad)).isInstanceOfSatisfying(SourceFault.class, fault -> assertThat(fault.kind()).isEqualTo(Kind.PATH_REFUSED));
    }
    assertThat(recorder.accesses()).isEmpty();
  }

  @Test
  void aMissionFolderThatVanishedIsRowL6AndOneThatIsALinkIsRowL9() throws IOException {
    assertThatThrownBy(() -> listing.missionDir(A)).isInstanceOfSatisfying(SourceFault.class, fault -> assertThat(fault.kind()).isEqualTo(Kind.VANISHED));
    Path elsewhere = Files.createDirectory(sandbox.resolve("elsewhere"));
    Files.writeString(elsewhere.resolve("status.events.jsonl"), "");
    try {
      Files.createSymbolicLink(storage.resolve(B), elsewhere);
    } catch (UnsupportedOperationException | IOException noLinks) {
      assumeTrue(false, "symbolic links are not available here");
    }
    assertThat(listing.missionIds()).as("a linked folder is listed, so its refusal is reported").containsExactly(B);
    assertThatThrownBy(() -> listing.missionDir(B)).isInstanceOfSatisfying(SourceFault.class, fault -> assertThat(fault.kind()).isEqualTo(Kind.PATH_REFUSED));
  }
}
