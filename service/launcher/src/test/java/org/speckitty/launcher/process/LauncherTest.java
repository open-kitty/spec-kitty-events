package org.speckitty.launcher.process;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The exit codes and the first stderr line of a start, one table for both services (LAUNCHER.md, spec-kitty-events#434): 2 for a usage
 * error, 1 for a refused directory, 3 for {@code STATE_DIR_ROOT_MISMATCH}, 0 when another instance holds the lock. The lines are the ones
 * command-cli printed before the launcher was shared, named by the service's {@link ServiceName}.
 */
@Tag("native")
class LauncherTest {

  static final ServiceName WRITE =
      new ServiceName("command-cli", "write service", "usage: command-cli serve --root <absolute directory> --state-dir <absolute path> --storage-dir <absolute path> [--idle-timeout <seconds>]");

  static final StorageRole NONE =
      new StorageRole() {
        @Override
        public void check(Path storage) {}

        @Override
        public void prepare(Path storage) {}
      };

  @TempDir Path root;
  @TempDir Path common;

  private final List<Integer> exits = new ArrayList<>();
  private final ByteArrayOutputStream err = new ByteArrayOutputStream();

  /** Starts with {@code argv} and, as every launcher must name one (#465), {@code --storage-dir <root>/kitty-events} after it. */
  private Optional<Launch> start(String... argv) {
    List<String> withStorage = new ArrayList<>(List.of(argv));
    withStorage.addAll(List.of("--storage-dir", root.resolve("kitty-events").toString()));
    return Launcher.start(withStorage.toArray(String[]::new), WRITE, NONE, exits::add, new PrintStream(err, true, StandardCharsets.UTF_8));
  }

  private String err() {
    return err.toString(StandardCharsets.UTF_8);
  }

  private String state() {
    return common.resolve("spec-kitty-write-service").toString();
  }

  @Test
  void aStartAnswersThePreparedLaunchAndExitsNothing() throws Exception {
    Optional<Launch> launch = start("serve", "--root", root.toString(), "--state-dir", state());
    assertThat(launch).isPresent();
    assertThat(exits).isEmpty();
    launch.get().releaseLock();
  }

  @Test
  void aUsageErrorExitsTwoWithTheReasonAndTheServicesUsageLine() {
    assertThat(start("serve", "--state-dir", state())).isEmpty();

    assertThat(exits).containsExactly(Launcher.EXIT_USAGE);
    assertThat(err()).isEqualTo("--root is required\n" + WRITE.usage() + System.lineSeparator());
  }

  @Test
  void anotherRootExitsThreeByName() throws Exception {
    start("serve", "--root", root.toString(), "--state-dir", state()).orElseThrow().releaseLock();
    Path other = Files.createDirectories(root.resolve(".worktrees/feature"));

    assertThat(start("serve", "--root", other.toString(), "--state-dir", state())).isEmpty();

    assertThat(exits).containsExactly(Launcher.EXIT_ROOT_MISMATCH);
    assertThat(err()).startsWith("command-cli: STATE_DIR_ROOT_MISMATCH: the state directory serves another root or storage directory;");
  }

  /**
   * A state directory a build before #434 bound (binding.json without a service) exits three with advice that can succeed: the same flags
   * cannot, so the message names the stale state directory instead of the root-mismatch advice. Nothing is published or rewritten.
   */
  @Test
  void aStateDirectoryAnOlderBuildBoundExitsThreeAndSaysToReplaceIt() throws Exception {
    start("serve", "--root", root.toString(), "--state-dir", state()).orElseThrow().releaseLock();
    Path state = Path.of(state());
    String posix = root.toRealPath().toString().replace('\\', '/');
    String older = "{\"root\":\"" + posix + "\",\"storage\":\"" + posix + "/kitty-events\"}\n";
    Files.writeString(state.resolve("binding.json"), older);

    assertThat(start("serve", "--root", root.toString(), "--state-dir", state())).isEmpty();

    assertThat(exits).containsExactly(Launcher.EXIT_ROOT_MISMATCH);
    assertThat(err())
        .startsWith("command-cli: STATE_DIR_ROOT_MISMATCH: the state directory was bound by an older build of the service")
        .contains("remove the stale state directory, or point --state-dir at a new one")
        .doesNotContain("same --root, --storage-dir and --state-dir");
    assertThat(state.resolve("endpoint.json")).doesNotExist();
    assertThat(Files.readString(state.resolve("binding.json"))).isEqualTo(older);
  }

  /** The two services never share a state directory: the second, on the same root and storage, is refused by name and publishes nothing. */
  @Test
  void theOtherServiceOnABoundStateDirectoryExitsThreeByName() throws Exception {
    start("serve", "--root", root.toString(), "--state-dir", state()).orElseThrow().releaseLock();
    ServiceName read = new ServiceName("mission-status-api", "read service", "usage: mission-status-api serve ...");

    Optional<Launch> other =
        Launcher.start(new String[] {"serve", "--root", root.toString(), "--state-dir", state(), "--storage-dir", root.resolve("kitty-events").toString()}, read, NONE, exits::add, new PrintStream(err, true, StandardCharsets.UTF_8));

    assertThat(other).isEmpty();
    assertThat(exits).containsExactly(Launcher.EXIT_ROOT_MISMATCH);
    assertThat(err()).startsWith("mission-status-api: STATE_DIR_ROOT_MISMATCH: the state directory belongs to the other service;");
    assertThat(common.resolve("spec-kitty-write-service").resolve("endpoint.json")).doesNotExist();
  }

  @Test
  void aRefusedStateDirectoryExitsOneNamingTheCase() throws Exception {
    Path storage = Files.createDirectories(root.resolve("kitty-events"));

    assertThat(start("serve", "--root", root.toString(), "--state-dir", storage.resolve("state").toString())).isEmpty();

    assertThat(exits).containsExactly(Launcher.EXIT_FAILURE);
    assertThat(err()).startsWith("command-cli: the state directory is inside the storage directory");
  }

  @Test
  void aHeldLockExitsZeroWithoutPublishing() throws Exception {
    Launch first = start("serve", "--root", root.toString(), "--state-dir", state()).orElseThrow();
    try {
      assertThat(start("serve", "--root", root.toString(), "--state-dir", state())).isEmpty();
    } finally {
      first.releaseLock();
    }

    assertThat(exits).containsExactly(Launcher.EXIT_OK);
    assertThat(err()).isEqualTo("command-cli: another write service holds the lock of this state directory; exiting without publishing" + System.lineSeparator());
    assertThat(common.resolve("spec-kitty-write-service").resolve("endpoint.json")).doesNotExist();
  }
}
