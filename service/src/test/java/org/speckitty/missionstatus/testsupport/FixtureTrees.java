package org.speckitty.missionstatus.testsupport;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Both directions between the source-neutral {@link FixtureSpec} and a project tree on disk: {@link #write} realises a spec as a
 * tree for the filesystem source, {@link #specOf} reads a committed conformance fixture as a spec so that the AC-2a shells can drive
 * any source with it.
 */
final class FixtureTrees {

  private FixtureTrees() {}

  /** Writes a spec the way a live project holds it: one directory per Mission under {@code kitty-specs/}. */
  static void write(FixtureSpec spec, Path root) {
    try {
      Files.createDirectories(root.resolve("kitty-specs"));
      for (FixtureSpec.Mission mission : spec.missions()) {
        Path dir = root.resolve("kitty-specs").resolve(mission.name());
        put(dir.resolve("meta.json"), mission.metaJson());
        if (mission.ledger() != null) {
          put(dir.resolve("status.events.jsonl"), mission.ledger());
        }
        if (mission.lanesJson() != null) {
          put(dir.resolve("lanes.json"), mission.lanesJson().getBytes(StandardCharsets.UTF_8));
        }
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
   * A committed conformance fixture as a spec: every Mission directory that holds a {@code meta.json}. A tree that needs more than that
   * (a coordination worktree, a husk, a symbolic link) is not source-neutral and is refused.
   */
  static FixtureSpec specOf(ConformanceTree.TreeFixture fixture) {
    try {
      Path dir = fixture.dir();
      for (String name : List.of("coord-worktree", "husk-worktree", "SYMLINK_PLAN")) {
        if (Files.exists(dir.resolve(name))) {
          throw new IllegalArgumentException(fixture.key() + " is not source-neutral: it holds " + name);
        }
      }
      List<FixtureSpec.Mission> missions = new ArrayList<>();
      Path specs = dir.resolve("kitty-specs");
      if (Files.isDirectory(specs)) {
        try (Stream<Path> entries = Files.list(specs)) {
          for (Path mission : entries.filter(Files::isDirectory).sorted().toList()) {
            Path meta = mission.resolve("meta.json");
            if (!Files.isRegularFile(meta)) {
              continue;
            }
            Path ledger = mission.resolve("status.events.jsonl");
            Path lanes = mission.resolve("lanes.json");
            missions.add(
                new FixtureSpec.Mission(
                    mission.getFileName().toString(),
                    Files.readAllBytes(meta),
                    Files.isRegularFile(ledger) ? Files.readAllBytes(ledger) : null,
                    Files.isRegularFile(lanes) ? Files.readString(lanes, StandardCharsets.UTF_8) : null));
          }
        }
      }
      return new FixtureSpec(missions);
    } catch (IOException failure) {
      throw new UncheckedIOException(failure);
    }
  }
}
