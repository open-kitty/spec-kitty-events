package org.speckitty.launcher.process;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The command line of LAUNCHER.md, both services': {@code serve --root <abs> --state-dir <abs> --storage-dir <abs> [--idle-timeout <seconds>]}
 * (FR-001, #404, #434).
 */
@Tag("native")
class ServeOptionsTest {

  @TempDir Path root;

  private String state() {
    return root.resolve("state").toString();
  }

  private String storage() {
    return root.resolve("ledgers").toString();
  }

  @Test
  void parsesTheLauncherCommandLineWithTheDefaultIdleTimeout() {
    ServeOptions options = ServeOptions.parse(new String[] {"serve", "--root", root.toString(), "--state-dir", state(), "--storage-dir", storage()});

    assertThat(options.root()).isEqualTo(root.toAbsolutePath());
    assertThat(options.stateDirectory()).isEqualTo(Path.of(state()));
    assertThat(options.storageDirectory()).isEqualTo(Path.of(storage()));
    assertThat(options.idleTimeout()).isEqualTo(Duration.ofSeconds(1800));
  }

  /** #465: the service has no storage of its own choosing, so a command line without one is refused rather than given a default. */
  @Test
  void refusesACommandLineWithoutAStorageDirectory() {
    assertThatThrownBy(() -> ServeOptions.parse(new String[] {"serve", "--root", root.toString(), "--state-dir", state()}))
        .isInstanceOf(UsageException.class)
        .hasMessageContaining("--storage-dir is required");
  }

  @Test
  void parsesAnExplicitIdleTimeoutAndTheEqualsForm() {
    ServeOptions options = ServeOptions.parse(new String[] {"serve", "--root=" + root, "--state-dir=" + state(), "--storage-dir=" + storage(), "--idle-timeout", "2"});

    assertThat(options.root()).isEqualTo(root.toAbsolutePath());
    assertThat(options.idleTimeout()).isEqualTo(Duration.ofSeconds(2));
  }

  @Test
  void acceptsTheFlagsInAnyOrder() {
    ServeOptions options = ServeOptions.parse(new String[] {"serve", "--idle-timeout=60", "--storage-dir", storage(), "--state-dir", state(), "--root", root.toString()});

    assertThat(options.idleTimeout()).isEqualTo(Duration.ofSeconds(60));
    assertThat(options.root()).isEqualTo(root.toAbsolutePath());
  }

  static Stream<Arguments> refused() {
    return Stream.of(
        Arguments.of("no arguments", new String[] {}),
        Arguments.of("no subcommand", new String[] {"--root", "/tmp", "--state-dir", "/tmp/s"}),
        Arguments.of("unknown subcommand", new String[] {"run", "--root", "/tmp", "--state-dir", "/tmp/s"}),
        Arguments.of("no root", new String[] {"serve", "--state-dir", "/tmp/s"}),
        Arguments.of("no state directory", new String[] {"serve", "--root", "/tmp"}),
        Arguments.of("the retired git common dir", new String[] {"serve", "--git-common-dir", "/tmp"}),
        Arguments.of("the read service's retired keys", new String[] {"--mission-status.project-root=/tmp", "--mission-status.port=8787"}),
        Arguments.of("a retired key after serve", new String[] {"serve", "--root", "/tmp", "--state-dir", "/tmp/s", "--mission-status.storage-dir=/tmp/k"}),
        Arguments.of("a Spring property", new String[] {"serve", "--root", "/tmp", "--state-dir", "/tmp/s", "--server.address=0.0.0.0"}),
        Arguments.of("flag without value", new String[] {"serve", "--state-dir", "/tmp/s", "--root"}),
        Arguments.of("empty value", new String[] {"serve", "--root=", "--state-dir", "/tmp/s"}),
        Arguments.of("relative root", new String[] {"serve", "--root", "relative", "--state-dir", "/tmp/s"}),
        Arguments.of("relative state directory", new String[] {"serve", "--root", "/tmp", "--state-dir", "relative"}),
        Arguments.of("drive-letter path on POSIX", new String[] {"serve", "--root", "C:relative", "--state-dir", "/tmp/s"}),
        Arguments.of("storage directory ending in a dot segment",
            new String[] {"serve", "--root", "/tmp", "--state-dir", "/tmp/s", "--storage-dir", "/tmp/link/."}),
        Arguments.of("storage directory with a dot-dot segment",
            new String[] {"serve", "--root", "/tmp", "--state-dir", "/tmp/s", "--storage-dir", "/tmp/link/sub/.."}),
        Arguments.of("storage directory that is the file system root", new String[] {"serve", "--root", "/tmp", "--state-dir", "/tmp/s", "--storage-dir", "/"}),
        Arguments.of("unknown flag", new String[] {"serve", "--root", "/tmp", "--state-dir", "/tmp/s", "--port", "1"}),
        Arguments.of("positional extra", new String[] {"serve", "--root", "/tmp", "--state-dir", "/tmp/s", "extra"}),
        Arguments.of("repeated root", new String[] {"serve", "--root", "/tmp", "--root", "/tmp", "--state-dir", "/tmp/s"}),
        Arguments.of("repeated state directory", new String[] {"serve", "--root", "/tmp", "--state-dir", "/tmp/s", "--state-dir", "/tmp/s"}),
        Arguments.of("zero idle timeout", new String[] {"serve", "--root", "/tmp", "--state-dir", "/tmp/s", "--idle-timeout", "0"}),
        Arguments.of("negative idle timeout", new String[] {"serve", "--root", "/tmp", "--state-dir", "/tmp/s", "--idle-timeout", "-5"}),
        Arguments.of("signed idle timeout", new String[] {"serve", "--root", "/tmp", "--state-dir", "/tmp/s", "--idle-timeout", "+5"}),
        Arguments.of("fractional idle timeout", new String[] {"serve", "--root", "/tmp", "--state-dir", "/tmp/s", "--idle-timeout", "1.5"}),
        Arguments.of("overflowing idle timeout",
            new String[] {"serve", "--root", "/tmp", "--state-dir", "/tmp/s", "--idle-timeout", "99999999999999999999"}),
        Arguments.of("repeated idle timeout",
            new String[] {"serve", "--root", "/tmp", "--state-dir", "/tmp/s", "--idle-timeout", "1", "--idle-timeout", "2"}));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("refused")
  void refusesAnythingElseWithAUsageError(String name, String[] argv) {
    assertThatThrownBy(() -> ServeOptions.parse(argv)).isInstanceOf(UsageException.class).hasMessageContaining("usage:");
  }

  @Test
  void refusesARootThatIsNotADirectory() throws Exception {
    Path file = Files.createFile(root.resolve("not-a-dir"));

    assertThatThrownBy(() -> ServeOptions.parse(new String[] {"serve", "--root", file.toString(), "--state-dir", state()}))
        .isInstanceOf(UsageException.class)
        .hasMessageContaining("not a directory");
  }

  @Test
  void refusesARootThatDoesNotExist() {
    Path missing = root.resolve("missing");

    assertThatThrownBy(() -> ServeOptions.parse(new String[] {"serve", "--root", missing.toString(), "--state-dir", state()}))
        .isInstanceOf(UsageException.class)
        .hasMessageContaining("not a directory");
  }

  @Test
  void theUsageMessageNamesNoPathItWasGiven() {
    assertThatThrownBy(() -> ServeOptions.parse(new String[] {"serve", "--root", "/secret/place/x", "--bogus"}))
        .isInstanceOf(UsageException.class)
        .message()
        .doesNotContain("/secret/place");
  }
}
