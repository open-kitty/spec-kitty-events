package org.speckitty.commandcli.adapter.out.filesystem;

import org.speckitty.launcher.filesystem.StateDirectoryRefused;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The storage directory at startup (#418): created durably, refused when it is a link, and carrying its own ignore file. */
class StorageDirectoryTest {

  @TempDir Path root;

  @Test
  void aNewStorageDirectoryIsSyncedIntoItsParentAndGetsItsIgnoreFile() throws Exception {
    Path real = root.toRealPath();
    List<Path> synced = new ArrayList<>();

    Path storage = StorageDirectory.prepare(real.resolve("kitty-events"), synced::add);

    assertThat(storage).isEqualTo(real.resolve("kitty-events")).isDirectory();
    assertThat(synced).containsExactly(storage, real);
    assertThat(storage.resolve(".gitignore")).hasContent(StorageDirectory.GITIGNORE_CONTENT.strip());
    assertThat(storage.resolve(StorageDirectory.GITIGNORE_TEMPORARY)).doesNotExist();
  }

  /**
   * An earlier start may have created the directory and stopped before its sync: every start syncs the directory and its parent, so the
   * entries it left become durable.
   */
  @Test
  void everyStartSyncsTheDirectoryAndItsParentAgain() throws Exception {
    Path real = root.toRealPath();
    Path storage = Files.createDirectory(real.resolve("kitty-events"));
    List<Path> synced = new ArrayList<>();

    StorageDirectory.prepare(storage, synced::add);
    StorageDirectory.prepare(storage, synced::add);

    assertThat(synced).containsExactly(storage, real, storage, real);
  }

  /** A deleted ignore file is written again at the next start. */
  @Test
  void aDeletedIgnoreFileIsWrittenAgain() throws Exception {
    Path storage = StorageDirectory.prepare(root.resolve("kitty-events"), directory -> {});
    Files.delete(storage.resolve(".gitignore"));

    StorageDirectory.prepare(storage, directory -> {});

    assertThat(storage.resolve(".gitignore")).hasContent(StorageDirectory.GITIGNORE_CONTENT.strip());
  }

  /**
   * The ignore file is written whole and renamed into place: a temporary file a start cut short left is overwritten, never taken for the
   * ignore file, and a start that cannot write the temporary file leaves no ignore file at all, rather than a partial one no start repairs.
   */
  @Test
  void theIgnoreFileIsNeverLeftPartial() throws Exception {
    Path storage = Files.createDirectory(root.resolve("kitty-events"));
    Files.writeString(storage.resolve(StorageDirectory.GITIGNORE_TEMPORARY), "# Written by the spec-kitty-events wri");

    StorageDirectory.prepare(storage, directory -> {});

    assertThat(storage.resolve(".gitignore")).hasContent(StorageDirectory.GITIGNORE_CONTENT.strip());
    assertThat(storage.resolve(StorageDirectory.GITIGNORE_TEMPORARY)).doesNotExist();

    Path blocked = Files.createDirectory(root.resolve("blocked"));
    Files.createDirectory(blocked.resolve(StorageDirectory.GITIGNORE_TEMPORARY)); // the temporary file cannot be opened for writing
    assertThatThrownBy(() -> StorageDirectory.prepare(blocked, directory -> {})).isInstanceOf(StateDirectoryRefused.class);
    assertThat(blocked.resolve(".gitignore")).doesNotExist();
  }

  @Test
  void anExistingIgnoreFileIsLeftAsItIs() throws Exception {
    Path real = root.toRealPath(); // the synced directory is the real path, which on Windows may spell the temporary root differently (8.3)
    Path storage = Files.createDirectory(real.resolve("kitty-events"));
    Files.writeString(storage.resolve(".gitignore"), "mine\n");
    List<Path> synced = new ArrayList<>();

    StorageDirectory.prepare(storage, synced::add);

    assertThat(storage.resolve(".gitignore")).hasContent("mine");
    assertThat(synced).containsExactly(storage, real);
  }

  /** The ignore file keeps lock and quarantine files out of commits and nothing else: git itself answers which paths it ignores. */
  @Test
  void gitIgnoresTheLockAndQuarantineFilesAndKeepsTheLedger() throws Exception {
    assumeTrue(gitAvailable(), "git is not available here");
    run(root, "git", "init", "-q");
    Path storage = StorageDirectory.prepare(root.resolve("kitty-events"));
    Path folder = Files.createDirectory(storage.resolve("01J6XW9KQT7M0YB3N4R5CQZ2EX"));
    for (String name : List.of("status.events.jsonl", "status.events.jsonl.lock", "status.events.jsonl.torn")) {
      Files.writeString(folder.resolve(name), "");
    }

    String untracked = run(root, "git", "status", "--porcelain", "--untracked-files=all");

    assertThat(untracked).contains("kitty-events/.gitignore", "kitty-events/01J6XW9KQT7M0YB3N4R5CQZ2EX/status.events.jsonl\n")
        .doesNotContain(".lock").doesNotContain(".torn");
  }

  @Test
  void aStorageDirectoryThatIsALinkIsRefusedAndNothingIsWrittenThroughIt() throws Exception {
    Path elsewhere = Files.createDirectory(root.resolve("elsewhere"));
    Path link = root.resolve("kitty-events");
    try {
      Files.createSymbolicLink(link, elsewhere);
    } catch (UnsupportedOperationException | java.io.IOException noLinks) {
      assumeTrue(false, "symbolic links are not available here");
    }

    assertThatThrownBy(() -> StorageDirectory.refuseLink(link)).isInstanceOf(StateDirectoryRefused.class).hasMessageContaining("symbolic link");
    assertThatThrownBy(() -> StorageDirectory.prepare(link)).isInstanceOf(StateDirectoryRefused.class).hasMessageContaining("symbolic link");
    try (var written = Files.list(elsewhere)) {
      assertThat(written).isEmpty();
    }
  }

  /**
   * {@code <link>/.} and {@code <link>/sub/..} reach a link through a dot segment, and the link is refused with nothing written through it
   * (the command line refuses such paths before this). Which check refuses it depends on the platform's path semantics, and both reasons
   * are true: on POSIX the dot segments are resolved through the link, so the last segment is no link itself and the real path, checked
   * against the parent's, is "not where its path names it"; on Windows the dot segments are removed from the path before it reaches the
   * file system, so the path names the link itself, which "is a symbolic link" and is refused before anything is created.
   */
  @Test
  void aPathThatReachesALinkThroughADotSegmentIsRefusedAndNothingIsWrittenThroughIt() throws Exception {
    Path elsewhere = Files.createDirectory(root.resolve("elsewhere"));
    Files.createDirectory(elsewhere.resolve("sub"));
    Path link = root.resolve("kitty-events");
    try {
      Files.createSymbolicLink(link, elsewhere);
    } catch (UnsupportedOperationException | java.io.IOException noLinks) {
      assumeTrue(false, "symbolic links are not available here");
    }

    for (Path through : List.of(link.resolve("."), link.resolve("sub").resolve(".."))) {
      assertThatThrownBy(() -> StorageDirectory.prepare(through, directory -> {})).as(through.toString())
          .isInstanceOf(StateDirectoryRefused.class).message().containsAnyOf("not where its path names it", "is a symbolic link");
    }
    try (var written = Files.list(elsewhere)) {
      assertThat(written).extracting(path -> path.getFileName().toString()).containsExactly("sub");
    }
  }

  @Test
  void aFileIsRefused() throws Exception {
    Path file = Files.writeString(root.resolve("kitty-events"), "");

    assertThatThrownBy(() -> StorageDirectory.prepare(file)).isInstanceOf(StateDirectoryRefused.class).hasMessageContaining("not a directory");
  }

  private static boolean gitAvailable() {
    try {
      return new ProcessBuilder("git", "--version").redirectErrorStream(true).start().waitFor() == 0;
    } catch (Exception absent) {
      return false;
    }
  }

  private static String run(Path dir, String... command) throws Exception {
    Process process = new ProcessBuilder(command).directory(dir.toFile()).redirectErrorStream(true).start();
    String out = new String(process.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
    assertThat(process.waitFor()).as(out).isZero();
    return out;
  }
}
