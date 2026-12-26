package org.speckitty.launcher.filesystem;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** #418, #434: a state directory serves the one service, root and storage directory it was first started with. */
@Tag("native")
class StateBindingTest {

  private static final String WRITE = "command-cli";
  private static final String READ = "mission-status-api";

  @TempDir Path base;

  @Test
  void aStateDirectoryAdmitsTheBindingItRecordedAndNoOther() throws Exception {
    Path root = Files.createDirectory(base.resolve("repo")).toRealPath();
    Path worktree = Files.createDirectories(root.resolve(".worktrees/feature")).toRealPath();
    StateDirectory state = StateDirectory.prepare(base.resolve("state"));
    StateBinding own = StateBinding.of(WRITE, root, root.resolve("kitty-events"));

    assertThat(own.admittedBy(state)).as("an unbound state directory admits any binding").isTrue();
    own.recordIn(state);

    assertThat(own.admittedBy(state)).isTrue();
    assertThat(StateBinding.of(WRITE, worktree, worktree.resolve("kitty-events")).admittedBy(state)).as("another root").isFalse();
    assertThat(StateBinding.of(WRITE, root, base.resolve("ledgers")).admittedBy(state)).as("another storage directory").isFalse();
    StateBinding.of(WRITE, worktree, worktree.resolve("kitty-events")).recordIn(state);
    assertThat(own.admittedBy(state)).as("a binding is recorded once and never replaced").isTrue();
  }

  @Test
  void aStateDirectoryBoundToOneServiceRefusesTheOtherOnTheSameRootAndStorage() throws Exception {
    Path root = Files.createDirectory(base.resolve("repo")).toRealPath();
    StateDirectory state = StateDirectory.prepare(base.resolve("state"));
    StateBinding.of(WRITE, root, root.resolve("kitty-events")).recordIn(state);

    StateBinding read = StateBinding.of(READ, root, root.resolve("kitty-events"));
    assertThat(read.admittedBy(state)).isFalse();
    assertThat(read.mismatch(state)).contains(StateBinding.Mismatch.SERVICE);
    assertThat(StateBinding.of(READ, base, base.resolve("x")).mismatch(state)).as("the other service is named first").contains(StateBinding.Mismatch.SERVICE);
    assertThat(StateBinding.of(WRITE, base, base.resolve("x")).mismatch(state)).contains(StateBinding.Mismatch.ROOT);
    assertThat(Files.readString(state.resolve(StateBinding.NAME))).startsWith("{\"service\":\"command-cli\",\"root\":");
  }

  /** A binding of a build before #434 (a root and a storage directory, no service) admits nothing, named as such, whatever is started. */
  @Test
  void aBindingWithoutItsServiceWasWrittenByAnOlderBuildAndAdmitsNothing() throws Exception {
    Path root = Files.createDirectory(base.resolve("repo")).toRealPath();
    StateDirectory state = StateDirectory.prepare(base.resolve("state"));
    String posix = root.toString().replace('\\', '/');
    Files.writeString(state.resolve(StateBinding.NAME), "{\"root\":\"" + posix + "\",\"storage\":\"" + posix + "/kitty-events\"}\n");

    assertThat(StateBinding.of(WRITE, root, root.resolve("kitty-events")).mismatch(state)).as("the same flags").contains(StateBinding.Mismatch.OLDER_BUILD);
    assertThat(StateBinding.of(READ, root, root.resolve("kitty-events")).mismatch(state)).as("the other service").contains(StateBinding.Mismatch.OLDER_BUILD);
    assertThat(StateBinding.of(WRITE, base, base.resolve("x")).mismatch(state)).as("other flags").contains(StateBinding.Mismatch.OLDER_BUILD);
  }

  @Test
  void anUnreadableBindingAdmitsNothing() throws Exception {
    StateDirectory state = StateDirectory.prepare(base.resolve("state"));
    Files.writeString(state.resolve(StateBinding.NAME), "{not json");

    assertThat(StateBinding.of(WRITE, base, base.resolve("kitty-events")).admittedBy(state)).isFalse();
    assertThat(StateBinding.of(WRITE, base, base.resolve("kitty-events")).mismatch(state)).as("not an older build's").contains(StateBinding.Mismatch.ROOT);
    Files.writeString(state.resolve(StateBinding.NAME), "{\"root\":\"/repo\"}");
    assertThat(StateBinding.of(WRITE, base, base.resolve("kitty-events")).mismatch(state)).as("no storage: not an older build's").contains(StateBinding.Mismatch.ROOT);
  }
}
