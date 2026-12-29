package org.speckitty.launcher.process;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.speckitty.launcher.filesystem.RepositoryIdentity;
import org.speckitty.launcher.filesystem.StateBinding;
import org.speckitty.launcher.filesystem.StateDirectoryRefused;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A service's start on the file system (LAUNCHER.md, spec-kitty-events#434): the storage directory's location, the state directory, its
 * binding (another root or storage directory is {@code STATE_DIR_ROOT_MISMATCH}, while the bound service holds the lock and after), then the
 * single-instance lock, with the read service's storage role ({@link StorageRole#READ_ONLY}), which never creates the storage directory.
 */
@Tag("native")
class LaunchTest {

  @TempDir Path root;
  @TempDir Path common;

  private final JsonMapper mapper = JsonMapper.builder().build();

  static final ServiceName NAME = new ServiceName("mission-status-api", "read service", "usage: mission-status-api serve ...");

  private static Optional<Launch> prepare(ServeOptions options) throws Exception {
    return Launch.prepare(options, NAME, StorageRole.READ_ONLY);
  }

  private Path state() {
    return common.resolve("spec-kitty-read-service");
  }

  private ServeOptions options(Path serving, Path storage) {
    return new ServeOptions(serving, state(), storage, ServeOptions.DEFAULT_IDLE_TIMEOUT);
  }

  private ServeOptions options() {
    return new ServeOptions(root, state(), root.resolve("kitty-events"), ServeOptions.DEFAULT_IDLE_TIMEOUT);
  }

  @Test
  void aStartBindsTheStateDirectoryToTheRootAndTheStorageAndCreatesNoStorage() throws Exception {
    Launch launch = prepare(options()).orElseThrow();
    try {
      JsonNode binding = mapper.readTree(Files.readAllBytes(state().resolve(StateBinding.NAME)));
      assertThat(binding.get("service").asString()).as("the service the state directory belongs to").isEqualTo("mission-status-api");
      assertThat(binding.get("root").asString()).isEqualTo(root.toRealPath().toString().replace('\\', '/'));
      assertThat(binding.get("storage").asString()).isEqualTo(root.toRealPath().resolve("kitty-events").toString().replace('\\', '/'));
      assertThat(launch.storageText()).isEqualTo(binding.get("storage").asString());
      assertThat(launch.storage()).isEqualTo(root.toRealPath().resolve("kitty-events"));
      assertThat(launch.options().idleTimeout()).isEqualTo(Duration.ofSeconds(1800));
      assertThat(launch.repository()).isEqualTo(RepositoryIdentity.of(root));
      assertThat(launch.endpointFile(mapper).path()).isEqualTo(state().resolve("endpoint.json"));
      assertThat(root.resolve("kitty-events")).as("the reader never creates the storage").doesNotExist();
      if (state().getFileSystem().supportedFileAttributeViews().contains("posix")) {
        assertThat(Files.getPosixFilePermissions(state())).isEqualTo(PosixFilePermissions.fromString("rwx------"));
      }
    } finally {
      launch.releaseLock();
    }
  }

  @Test
  void aSecondStartOnTheSameStateDirectoryIsRefusedWhileTheLockIsHeldAndAdmittedAfter() throws Exception {
    Launch first = prepare(options()).orElseThrow();
    try {
      assertThat(prepare(options())).as("the lock is held").isEmpty();
    } finally {
      first.releaseLock();
    }
    Optional<Launch> again = prepare(options());
    assertThat(again).as("the same binding, the lock released").isPresent();
    again.get().releaseLock();
  }

  /** The main-working-tree rule: a Core in a linked worktree that took the worktree for the root is refused by name. */
  @Test
  void anotherRootOnABoundStateDirectoryIsAMismatchWhileItRunsAndAfter() throws Exception {
    Path worktree = Files.createDirectories(root.resolve(".worktrees/feature"));
    Launch bound = prepare(options()).orElseThrow();
    try {
      assertThatThrownBy(() -> prepare(options(worktree, root.resolve("kitty-events")))).isInstanceOf(Launch.RootMismatch.class);
    } finally {
      bound.releaseLock();
    }
    assertThatThrownBy(() -> prepare(new ServeOptions(worktree, state(), worktree.resolve("kitty-events"), ServeOptions.DEFAULT_IDLE_TIMEOUT))).isInstanceOf(Launch.RootMismatch.class);
  }

  /** Core passes both services the same storage directory; another one on a bound state directory fails closed. */
  @Test
  void anotherStorageDirectoryOnABoundStateDirectoryIsAMismatch() throws Exception {
    prepare(options()).orElseThrow().releaseLock();

    assertThatThrownBy(() -> prepare(options(root, root.resolve("elsewhere")))).isInstanceOf(Launch.RootMismatch.class);
    assertThat(root.resolve("elsewhere")).doesNotExist();
  }

  @Test
  void aStorageDirectoryThatIsALinkOrNoDirectoryIsRefused() throws Exception {
    Path file = Files.writeString(root.resolve("ledgers"), "not a directory");
    assertThatThrownBy(() -> prepare(options(root, file))).isInstanceOf(StateDirectoryRefused.class).hasMessageContaining("not a directory");

    Path target = Files.createDirectory(root.resolve("target"));
    Path link = root.resolve("link");
    try {
      Files.createSymbolicLink(link, target);
    } catch (UnsupportedOperationException | java.io.IOException noLinks) {
      assumeTrue(false, "symbolic links are not available here");
    }
    assertThatThrownBy(() -> prepare(options(root, link))).isInstanceOf(StateDirectoryRefused.class).hasMessageContaining("symbolic link");
    assertThat(state()).as("nothing was prepared").doesNotExist();
  }

  @Test
  void aStateDirectoryInsideTheStorageDirectoryIsRefused() throws Exception {
    Path storage = Files.createDirectories(root.resolve("kitty-events"));
    ServeOptions inside = new ServeOptions(root, storage.resolve("state"), storage, ServeOptions.DEFAULT_IDLE_TIMEOUT);

    assertThatThrownBy(() -> prepare(inside)).isInstanceOf(StateDirectoryRefused.class).hasMessageContaining("inside the storage directory");
    assertThat(storage.resolve("state")).doesNotExist();
  }

  @Test
  void anExistingStateDirectoryOthersCanReachIsRefusedAndKeepsItsMode() throws Exception {
    Files.createDirectory(state());
    assumeTrue(state().getFileSystem().supportedFileAttributeViews().contains("posix"), "POSIX modes only");
    Files.setPosixFilePermissions(state(), PosixFilePermissions.fromString("rwxr-xr-x"));

    assertThatThrownBy(() -> prepare(options())).isInstanceOf(StateDirectoryRefused.class).hasMessageContaining("reachable by other users; the read service does not change");
    assertThat(Files.getPosixFilePermissions(state())).isEqualTo(PosixFilePermissions.fromString("rwxr-xr-x"));
  }
}
