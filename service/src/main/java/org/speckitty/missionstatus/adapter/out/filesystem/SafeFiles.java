package org.speckitty.missionstatus.adapter.out.filesystem;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Optional;
import org.speckitty.missionstatus.application.query.port.out.exceptions.SourceFault;
import org.speckitty.missionstatus.application.query.port.out.exceptions.SourceFault.Kind;

/**
 * Reads that never follow a final-component symbolic link, and directories that stay inside the real storage directory (FR-010, AC-10d; spec-kitty-events#418).
 * It is the Java form of {@code O_NOFOLLOW} in the oracle's {@code _read_text_without_following_symlinks}, which Windows lacks: a
 * {@code NOFOLLOW_LINKS} attribute check that the target is a regular file, then a {@code NOFOLLOW_LINKS} open.
 *
 * <p>Every operation goes through the {@link AllowlistAccess} seam. A refused link is refused before it is opened, so the target's
 * content is never read and never appears in a message: faults are a {@link SourceFault} that carries only its kind.
 *
 * <p>The kind a caller passes for a refusal says which row applies: {@code LEDGER_UNREADABLE} for a ledger (L2),
 * {@code PATH_REFUSED} for a Mission folder (L9).
 */
public final class SafeFiles {

  private final Path root;
  private final AllowlistAccess access;
  private Path realRoot;

  public SafeFiles(Path root, AllowlistAccess access) {
    this.root = root;
    this.access = access;
  }

  /** The storage directory as configured (not resolved). */
  public Path root() {
    return root;
  }

  /** Whether the failure means "there is nothing at this path": a missing entry, or a path through something that is not a directory. */
  static boolean isAbsent(IOException failure) {
    if (failure instanceof NoSuchFileException || failure instanceof NotDirectoryException) {
      return true;
    }
    return failure instanceof FileSystemException system && "Not a directory".equals(system.getReason());
  }

  /** The attributes of {@code path} without following a final link; empty when nothing is there. */
  public Optional<BasicFileAttributes> statNoFollow(Path path) {
    try {
      return Optional.of(access.stat(path, false));
    } catch (IOException failure) {
      if (isAbsent(failure)) {
        return Optional.empty();
      }
      throw new SourceFault(Kind.DIR_UNREADABLE);
    }
  }

  /** The attributes of {@code path}, following links; empty when nothing is there (a dangling link is nothing). */
  public Optional<BasicFileAttributes> statFollow(Path path) {
    try {
      return Optional.of(access.stat(path, true));
    } catch (IOException failure) {
      if (isAbsent(failure)) {
        return Optional.empty();
      }
      throw new SourceFault(Kind.DIR_UNREADABLE);
    }
  }

  /**
   * A Mission's own primary directory, checked: it exists as a real directory (not a link of any kind) and its real path is inside the
   * real path of the storage directory. Gone is {@code VANISHED}; a link or an escape is {@code PATH_REFUSED}; anything the operating system
   * will not say is {@code DIR_UNREADABLE}.
   */
  public Path requireContainedDir(Path dir) {
    BasicFileAttributes attributes;
    try {
      attributes = access.stat(dir, false);
    } catch (IOException failure) {
      throw new SourceFault(isAbsent(failure) ? Kind.VANISHED : Kind.DIR_UNREADABLE);
    }
    if (attributes.isSymbolicLink()) {
      throw new SourceFault(Kind.PATH_REFUSED);
    }
    if (!attributes.isDirectory()) {
      throw new SourceFault(Kind.VANISHED);
    }
    Path real;
    try {
      real = access.realPath(dir);
    } catch (IOException failure) {
      throw new SourceFault(isAbsent(failure) ? Kind.VANISHED : Kind.DIR_UNREADABLE);
    }
    if (!real.startsWith(realRoot())) {
      throw new SourceFault(Kind.PATH_REFUSED);
    }
    return dir;
  }

  /**
   * Whether {@code dir} is a directory (a link followed) whose real path is inside the real storage directory. Absent, not a directory and
   * outside are all {@code false}: the coordination fallback to the primary directory. An operating-system failure is a fault.
   */
  public boolean isContainedDirectory(Path dir) {
    Optional<BasicFileAttributes> attributes = statFollow(dir);
    if (attributes.isEmpty() || !attributes.get().isDirectory()) {
      return false;
    }
    try {
      return access.realPath(dir).startsWith(realRoot());
    } catch (IOException failure) {
      if (isAbsent(failure)) {
        return false;
      }
      throw new SourceFault(Kind.DIR_UNREADABLE);
    }
  }

  /**
   * Whether {@code file}, with every link on its way followed, lies inside the real storage directory. Nothing there is "contained" (there is
   * nothing to read, and the read finds that out); a path that resolves outside is not. An operating-system failure is a fault.
   */
  public boolean isContainedPath(Path file) {
    try {
      return access.realPath(file).startsWith(realRoot());
    } catch (IOException failure) {
      if (isAbsent(failure)) {
        return true;
      }
      throw new SourceFault(Kind.DIR_UNREADABLE);
    }
  }

  private Path realRoot() {
    if (realRoot == null) {
      try {
        realRoot = access.realPath(root);
      } catch (IOException failure) {
        throw new SourceFault(Kind.DIR_UNREADABLE);
      }
    }
    return realRoot;
  }
}
