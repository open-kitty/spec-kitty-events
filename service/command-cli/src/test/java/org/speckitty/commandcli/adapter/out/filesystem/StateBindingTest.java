package org.speckitty.commandcli.adapter.out.filesystem;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** #418: a state directory serves the one root and storage directory it was first started with. */
class StateBindingTest {

  @TempDir Path base;

  @Test
  void aStateDirectoryAdmitsTheBindingItRecordedAndNoOther() throws Exception {
    Path root = Files.createDirectory(base.resolve("repo")).toRealPath();
    Path worktree = Files.createDirectories(root.resolve(".worktrees/feature")).toRealPath();
    StateDirectory state = StateDirectory.prepare(base.resolve("state"));
    StateBinding own = StateBinding.of(root, root.resolve("kitty-events"));

    assertThat(own.admittedBy(state)).as("an unbound state directory admits any binding").isTrue();
    own.recordIn(state);

    assertThat(own.admittedBy(state)).isTrue();
    assertThat(StateBinding.of(worktree, worktree.resolve("kitty-events")).admittedBy(state)).as("another root").isFalse();
    assertThat(StateBinding.of(root, base.resolve("ledgers")).admittedBy(state)).as("another storage directory").isFalse();
    StateBinding.of(worktree, worktree.resolve("kitty-events")).recordIn(state);
    assertThat(own.admittedBy(state)).as("a binding is recorded once and never replaced").isTrue();
  }

  @Test
  void anUnreadableBindingAdmitsNothing() throws Exception {
    StateDirectory state = StateDirectory.prepare(base.resolve("state"));
    Files.writeString(state.resolve(StateBinding.NAME), "{not json");

    assertThat(StateBinding.of(base, base.resolve("kitty-events")).admittedBy(state)).isFalse();
  }
}
