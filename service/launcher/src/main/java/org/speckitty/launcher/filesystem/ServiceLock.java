package org.speckitty.launcher.filesystem;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Optional;

/**
 * The single-instance lock of LAUNCHER.md (contracts/mission-write, contracts/mission-status): an exclusive OS lock on
 * {@code <state dir>/service.lock}, held for the life of the process. Only instances of the service the state directory belongs to take
 * this file (core's launcher never writes it), so the JDK's {@link FileChannel#tryLock()} (an
 * {@code fcntl} record lock on POSIX, {@code LockFileEx} on Windows) excludes across processes without a native downcall.
 *
 * <p>A POSIX record lock is released when ANY descriptor of the file closes in the same process, so the lock file is opened here and
 * nowhere else, at most once at a time in a process: a second attempt in the same process on a state directory whose lock this process
 * holds is refused before it opens the file. The guard is keyed by the lock file under the state directory's real path, so a second path to
 * the same state directory (a symbolic link to it, say) is refused too, while the locks of different state directories can be held at once.
 * A service process takes one lock; only tests hold several.
 */
public final class ServiceLock implements AutoCloseable {

  /** The lock file's name in the state directory. */
  public static final String NAME = "service.lock";

  /**
   * The real paths of the lock files this process holds: a second in-process attempt on one must not even open it, since closing that
   * descriptor would drop the OS lock.
   */
  private static final java.util.Set<Path> HELD_HERE = java.util.concurrent.ConcurrentHashMap.newKeySet();

  private final Path key;
  private final FileChannel channel;
  private final FileLock lock;
  private boolean closed;

  private ServiceLock(Path key, FileChannel channel, FileLock lock) {
    this.key = key;
    this.channel = channel;
    this.lock = lock;
  }

  /** Takes the lock, or answers empty when another process (or this one) holds it. */
  public static Optional<ServiceLock> tryAcquire(StateDirectory directory) throws IOException {
    Path key = directory.path().toRealPath().resolve(NAME);
    if (!HELD_HERE.add(key)) {
      return Optional.empty();
    }
    try {
      Optional<ServiceLock> lock = open(key, directory);
      if (lock.isEmpty()) {
        HELD_HERE.remove(key);
      }
      return lock;
    } catch (IOException | RuntimeException e) {
      HELD_HERE.remove(key);
      throw e;
    }
  }

  private static Optional<ServiceLock> open(Path key, StateDirectory directory) throws IOException {
    Path file = directory.resolve(NAME);
    FileChannel channel =
        FileChannel.open(
            file,
            java.util.Set.of(StandardOpenOption.CREATE, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS),
            OwnerOnly.fileAttributes(file));
    FileLock lock;
    try {
      lock = channel.tryLock();
    } catch (OverlappingFileLockException held) {
      lock = null;
    } catch (IOException | RuntimeException e) {
      channel.close();
      throw e;
    }
    if (lock == null) {
      channel.close();
      return Optional.empty();
    }
    return Optional.of(new ServiceLock(key, channel, lock));
  }

  public boolean held() {
    return lock.isValid();
  }

  /**
   * Releases the lock and closes the file, once: a later or concurrent call does nothing. The process's shutdown and the owner of the
   * lock may both close it, and a second caller that saw the lock valid must not release it after the first has closed the channel.
   */
  @Override
  public synchronized void close() throws IOException {
    if (closed) {
      return;
    }
    closed = true;
    try {
      if (lock.isValid()) {
        lock.release();
      }
    } finally {
      try {
        channel.close();
      } finally {
        HELD_HERE.remove(key);
      }
    }
  }
}
