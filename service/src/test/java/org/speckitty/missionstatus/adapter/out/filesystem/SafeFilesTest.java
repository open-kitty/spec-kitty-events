package org.speckitty.missionstatus.adapter.out.filesystem;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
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
 * Containment in the storage directory (FR-010, AC-10d; spec-kitty-events#418): a Mission folder is served only as a real directory, no
 * link of any kind, whose real path is inside the real path of the storage directory. The reads that never follow a link are the ledger's
 * ({@code FilesystemMissionEventSourceTest}).
 */
class SafeFilesTest {

  private static final String MISSION = "01J01000000000000000000001";

  @TempDir Path sandbox;
  Path root;
  Path outside;
  RecordingAllowlistAccess recorder;
  SafeFiles files;

  @BeforeEach
  void setUp() throws IOException {
    root = Files.createDirectory(sandbox.resolve("kitty-events"));
    outside = Files.createDirectory(sandbox.resolve("outside"));
    Files.createDirectories(root.resolve(MISSION));
    recorder = new RecordingAllowlistAccess(root);
    files = new SafeFiles(root, recorder);
  }

  private Kind faultOf(Runnable action) {
    try {
      action.run();
    } catch (SourceFault fault) {
      return fault.kind();
    }
    throw new AssertionError("no SourceFault");
  }

  @Test
  void anOrdinaryMissionFolderIsServed() {
    assertThat(files.requireContainedDir(root.resolve(MISSION))).isEqualTo(root.resolve(MISSION));
    assertThat(recorder.violations()).isEmpty();
  }

  @Test
  void aMissionFolderThatIsGoneIsVanished() {
    assertThat(faultOf(() -> files.requireContainedDir(root.resolve("01J02000000000000000000002")))).isEqualTo(Kind.VANISHED);
  }

  @Test
  void aMissionFolderThatIsALinkOutsideTheStorageIsL9() {
    SymlinkSupport.link(root.resolve("01J02000000000000000000002"), outside);
    assertThat(faultOf(() -> files.requireContainedDir(root.resolve("01J02000000000000000000002")))).isEqualTo(Kind.PATH_REFUSED);
  }

  @Test
  void aMissionFolderThatIsALinkInsideTheStorageIsL9Too() {
    SymlinkSupport.link(root.resolve("01J02000000000000000000002"), root.resolve(MISSION));
    assertThat(faultOf(() -> files.requireContainedDir(root.resolve("01J02000000000000000000002")))).isEqualTo(Kind.PATH_REFUSED);
  }

  @Test
  void aRegularFileWhereAMissionFolderShouldBeIsVanished() throws IOException {
    Files.writeString(root.resolve("01J02000000000000000000002"), "x");
    assertThat(faultOf(() -> files.requireContainedDir(root.resolve("01J02000000000000000000002")))).isEqualTo(Kind.VANISHED);
  }

  @Test
  void aStorageDirectoryThatCannotBeResolvedIsAnUnreadableDirectory() {
    recorder.failWhen(access -> access.mode() == OpenMode.REALPATH && access.pathClass() == PathClass.STORAGE_DIR, () -> new IOException("injected"));
    assertThat(faultOf(() -> files.requireContainedDir(root.resolve(MISSION)))).isEqualTo(Kind.DIR_UNREADABLE);
  }
}
