package org.speckitty.commandcli.adapter.out.filesystem;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The state directory core's launcher and endpoint reader expect: a real directory, owner-only (core ADR 2026-10-27-1 D-2). */
@Tag("native")
class StateDirectoryTest {

  @TempDir Path gcd;

  @Test
  void createsTheDirectoryOwnerOnly() throws Exception {
    StateDirectory directory = StateDirectory.prepare(gcd.resolve("spec-kitty-write-service"));

    assertThat(directory.path()).isEqualTo(gcd.resolve("spec-kitty-write-service")).isDirectory();
    assumeTrue(OwnerOnly.posix(gcd));
    assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(directory.path()))).isEqualTo("rwx------");
  }

  /** #418: the service never changes the access of a directory it did not create; a loose existing one is refused, unchanged. */
  @Test
  void refusesAnExistingDirectoryOthersCanReachAndLeavesItsModeAndContent() throws Exception {
    assumeTrue(OwnerOnly.posix(gcd));
    Path existing = Files.createDirectory(gcd.resolve("spec-kitty-write-service"), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwxr-xr-x")));
    Files.setPosixFilePermissions(existing, PosixFilePermissions.fromString("rwxr-xr-x"));
    Files.writeString(existing.resolve("service.log"), "kept\n");

    assertThatThrownBy(() -> StateDirectory.prepare(gcd.resolve("spec-kitty-write-service")))
        .isInstanceOf(StateDirectoryRefused.class).hasMessageContaining("did not create").hasMessageNotContaining(gcd.toString());

    assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(existing))).isEqualTo("rwxr-xr-x");
    assertThat(existing.resolve("service.log")).hasContent("kept");
  }

  @Test
  void reusesAnExistingOwnerOnlyDirectory() throws Exception {
    assumeTrue(OwnerOnly.posix(gcd));
    Path existing = Files.createDirectory(gcd.resolve("spec-kitty-write-service"), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
    Files.writeString(existing.resolve("service.log"), "kept\n");

    StateDirectory directory = StateDirectory.prepare(gcd.resolve("spec-kitty-write-service"));

    assertThat(directory.path()).isEqualTo(existing);
    assertThat(existing.resolve("service.log")).hasContent("kept");
  }

  /** #418: a state directory inside the storage directory, which ordinary commits carry, is refused before anything is created. */
  @Test
  void refusesAStateDirectoryInsideTheStorageDirectory() throws Exception {
    Path storage = Files.createDirectory(gcd.resolve("kitty-events")).toRealPath();

    assertThatThrownBy(() -> StateDirectory.prepare(storage.resolve("state"), storage))
        .isInstanceOf(StateDirectoryRefused.class).hasMessageContaining("storage directory");
    assertThatThrownBy(() -> StateDirectory.prepare(storage, storage)).isInstanceOf(StateDirectoryRefused.class);
    assertThat(storage.resolve("state")).doesNotExist();
    assertThat(StateDirectory.prepare(gcd.resolve("spec-kitty-write-service"), storage).path()).isDirectory();
  }

  @Test
  void refusesASymbolicLinkAndNeverFollowsIt() throws Exception {
    Path elsewhere = Files.createDirectory(gcd.resolve("elsewhere"));
    try {
      Files.createSymbolicLink(gcd.resolve("spec-kitty-write-service"), elsewhere);
    } catch (UnsupportedOperationException | java.io.IOException noLinks) {
      assumeTrue(false, "symbolic links are not available here");
    }

    assertThatThrownBy(() -> StateDirectory.prepare(gcd.resolve("spec-kitty-write-service"))).isInstanceOf(StateDirectoryRefused.class).hasMessageContaining("symbolic link");
    assertThat(Files.isSymbolicLink(gcd.resolve("spec-kitty-write-service"))).isTrue();
  }

  @Test
  void refusesAFileInThePlaceOfTheDirectory() throws Exception {
    Files.writeString(gcd.resolve("spec-kitty-write-service"), "not a directory");

    assertThatThrownBy(() -> StateDirectory.prepare(gcd.resolve("spec-kitty-write-service"))).isInstanceOf(StateDirectoryRefused.class).hasMessageContaining("not a directory");
  }

  @Test
  void refusesAGitCommonDirThatIsGone() {
    assertThatThrownBy(() -> StateDirectory.prepare(gcd.resolve("gone").resolve("spec-kitty-write-service"))).isInstanceOf(StateDirectoryRefused.class).hasMessageNotContaining(gcd.toString());
  }

  @Test
  void resolvesNamesInsideTheDirectory() throws Exception {
    StateDirectory directory = StateDirectory.prepare(gcd.resolve("spec-kitty-write-service"));

    assertThat(directory.resolve("endpoint.json")).isEqualTo(gcd.resolve("spec-kitty-write-service").resolve("endpoint.json"));
    assertThat(Files.isDirectory(directory.path(), LinkOption.NOFOLLOW_LINKS)).isTrue();
  }
}
