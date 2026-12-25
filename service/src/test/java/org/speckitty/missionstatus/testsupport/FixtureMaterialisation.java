package org.speckitty.missionstatus.testsupport;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The shared materialisation step: it turns a committed static fixture tree into a project root, with the rules the Python side runs
 * ({@code tests/contract/_mission_status_conformance.py}, {@code provision}) and the manifest's {@code provisioning} section states:
 *
 * <ul>
 *   <li>the tree is copied without {@link #NOT_COPIED} (provisioning inputs, never copied as they are);
 *   <li>a {@code SYMLINK_PLAN} is run at test time: one {@code link<TAB>target} per line, relative to the project root, the target
 *       relative to the link's own directory, or {@code @outside/<path>} for a sibling directory built from the fixture's
 *       {@code outside/} tree.
 * </ul>
 */
public final class FixtureMaterialisation {

  /** The fixture entries (at the top level of a fixture) that are provisioning inputs and are not copied into the project root. */
  public static final Set<String> NOT_COPIED = Set.of("golden", "SYMLINK_PLAN", "outside");

  private static final String OUTSIDE_PREFIX = "@outside/";

  private FixtureMaterialisation() {}

  /** Materialises {@code fixtureDir} into the existing empty directory {@code projectRoot}. */
  public static void materialise(Path fixtureDir, Path projectRoot) {
    try {
      copyPrimaryTree(fixtureDir, projectRoot);
      installSymlinks(fixtureDir, projectRoot);
    } catch (IOException failure) {
      throw new UncheckedIOException(failure);
    }
  }

  private static void copyPrimaryTree(Path fixtureDir, Path projectRoot) throws IOException {
    try (Stream<Path> entries = Files.list(fixtureDir)) {
      for (Path entry : entries.sorted().toList()) {
        if (!NOT_COPIED.contains(entry.getFileName().toString())) {
          copyTree(entry, projectRoot.resolve(entry.getFileName().toString()));
        }
      }
    }
  }

  private static void installSymlinks(Path fixtureDir, Path projectRoot) throws IOException {
    Path plan = fixtureDir.resolve("SYMLINK_PLAN");
    if (!Files.isRegularFile(plan)) {
      return;
    }
    Path outsideSource = fixtureDir.resolve("outside");
    Path outside = projectRoot.resolveSibling("outside");
    if (Files.isDirectory(outsideSource)) {
      copyTree(outsideSource, outside);
    }
    for (String line : Files.readString(plan, StandardCharsets.UTF_8).split("\n")) {
      if (line.isBlank()) {
        continue;
      }
      String[] parts = line.split("\t", 2);
      if (parts.length != 2) {
        throw new IllegalStateException("a SYMLINK_PLAN line is 'link<TAB>target': " + line);
      }
      Path link = projectRoot.resolve(parts[0]);
      Files.createDirectories(link.getParent());
      String target = parts[1];
      Path linkTarget = target.startsWith(OUTSIDE_PREFIX) ? outside.resolve(target.substring(OUTSIDE_PREFIX.length())) : Path.of(target);
      Files.createSymbolicLink(link, linkTarget);
    }
  }

  /** Copies a tree byte for byte (CRLF stays CRLF); a link in the source is recreated as a link. */
  static void copyTree(Path source, Path target) throws IOException {
    Files.walkFileTree(
        source,
        new SimpleFileVisitor<>() {
          @Override
          public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attributes) throws IOException {
            Files.createDirectories(target.resolve(source.relativize(dir).toString()));
            return FileVisitResult.CONTINUE;
          }

          @Override
          public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
            Path destination = target.resolve(source.relativize(file).toString());
            if (Files.isSymbolicLink(file)) {
              Files.createSymbolicLink(destination, Files.readSymbolicLink(file));
            } else if (!Files.exists(destination, LinkOption.NOFOLLOW_LINKS)) {
              Files.copy(file, destination);
            } else {
              Files.copy(file, destination, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            return FileVisitResult.CONTINUE;
          }
        });
  }
}
