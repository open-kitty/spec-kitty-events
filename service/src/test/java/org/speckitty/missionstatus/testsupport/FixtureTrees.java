package org.speckitty.missionstatus.testsupport;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Both directions between the source-neutral {@link FixtureSpec} and a project tree on disk: {@link #write} realises a spec as a
 * tree for the filesystem source, {@link #specOf} reads a committed conformance fixture as a spec so that the AC-2a shells can drive
 * any source with it. A tree holds the storage directory {@code kitty-events/} with one folder per Mission id and its ledger
 * (spec-kitty-events#418).
 */
final class FixtureTrees {

  /** The storage directory of a tree: the default, {@code <root>/kitty-events}. */
  static final String STORAGE = "kitty-events";

  private FixtureTrees() {}

  /** Writes a spec the way the write service keeps it: {@code kitty-events/<missionId>/status.events.jsonl} (empty when the spec has none). */
  static void write(FixtureSpec spec, Path root) {
    try {
      Files.createDirectories(root.resolve(STORAGE));
      for (FixtureSpec.Mission mission : spec.missions()) {
        put(root.resolve(STORAGE).resolve(mission.missionId()).resolve("status.events.jsonl"), mission.ledger() == null ? new byte[0] : mission.ledger());
      }
    } catch (IOException failure) {
      throw new UncheckedIOException(failure);
    }
  }

  private static void put(Path file, byte[] bytes) throws IOException {
    Files.createDirectories(file.getParent());
    Files.write(file, bytes);
  }

  /**
   * A committed conformance fixture as a spec: every Mission folder of its {@code kitty-events/} that holds a ledger. A tree that needs more
   * than that (a symbolic link) is not source-neutral and is refused.
   */
  static FixtureSpec specOf(ConformanceTree.TreeFixture fixture) {
    try {
      Path dir = fixture.dir();
      if (Files.exists(dir.resolve("SYMLINK_PLAN"))) {
        throw new IllegalArgumentException(fixture.key() + " is not source-neutral: it holds SYMLINK_PLAN");
      }
      List<FixtureSpec.Mission> missions = new ArrayList<>();
      Path storage = dir.resolve(STORAGE);
      if (Files.isDirectory(storage)) {
        try (Stream<Path> entries = Files.list(storage)) {
          for (Path mission : entries.filter(Files::isDirectory).sorted().toList()) {
            Path ledger = mission.resolve("status.events.jsonl");
            if (!Files.isRegularFile(ledger)) {
              continue;
            }
            String id = mission.getFileName().toString();
            missions.add(new FixtureSpec.Mission(id, id, Files.readAllBytes(ledger)));
          }
        }
      }
      return new FixtureSpec(missions);
    } catch (IOException failure) {
      throw new UncheckedIOException(failure);
    }
  }
}
