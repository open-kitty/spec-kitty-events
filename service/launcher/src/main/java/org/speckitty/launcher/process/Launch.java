package org.speckitty.launcher.process;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import org.speckitty.launcher.domain.RepositoryId;
import org.speckitty.launcher.filesystem.EndpointFile;
import org.speckitty.launcher.filesystem.RepositoryIdentity;
import org.speckitty.launcher.filesystem.ServiceLock;
import org.speckitty.launcher.filesystem.StateBinding;
import org.speckitty.launcher.filesystem.StateDirectory;
import org.speckitty.launcher.filesystem.StateDirectoryRefused;
import org.speckitty.launcher.filesystem.StorageLocation;
import tools.jackson.databind.json.JsonMapper;

/**
 * A service's start on the file system, in the order of LAUNCHER.md (contracts/mission-write and contracts/mission-status): the storage
 * directory (a link is refused; then the service's own {@link StorageRole#check}), its location, the state directory (a state directory
 * that cannot be prepared, a link, an unsafe directory or one inside the storage directory is refused), the state directory's binding
 * (the other service, another root or another storage directory: {@link RootMismatch}), then the single-instance lock (held by another instance: empty, nothing bound
 * or created); under the lock the service's {@link StorageRole#prepare} and the binding is recorded. The binding is checked before the
 * lock, so a start with another root is refused by name even while the bound service runs.
 */
public final class Launch {

  private final ServeOptions options;
  private final StateDirectory directory;
  private final ServiceLock lock;
  private final Path storage;
  private final RepositoryId repository;

  private Launch(ServeOptions options, StateDirectory directory, ServiceLock lock, Path storage, RepositoryId repository) {
    this.options = options;
    this.directory = directory;
    this.lock = lock;
    this.storage = storage;
    this.repository = repository;
  }

  /** A state directory bound to the other service or to another root or storage directory ({@code STATE_DIR_ROOT_MISMATCH}). */
  public static final class RootMismatch extends Exception {
    private static final long serialVersionUID = 1L;

    private final StateBinding.Mismatch kind;

    RootMismatch(StateBinding.Mismatch kind) {
      this.kind = kind;
    }

    /** Whether the state directory is bound to the other service, or to another root or storage directory. */
    public StateBinding.Mismatch kind() {
      return kind;
    }
  }

  /** Prepares the start described by {@code options}; empty when another instance holds the state directory's lock. */
  public static Optional<Launch> prepare(ServeOptions options, ServiceName name, StorageRole role) throws StateDirectoryRefused, RootMismatch, IOException {
    StorageLocation.refuseLink(options.storageDirectory());
    role.check(options.storageDirectory());
    Path storage = StorageLocation.locate(options.storageDirectory());
    StateDirectory directory = StateDirectory.prepare(options.stateDirectory(), storage, "the " + name.noun());
    StateBinding binding = StateBinding.of(name.program(), options.root().toRealPath(), storage);
    Optional<StateBinding.Mismatch> mismatch = binding.mismatch(directory);
    if (mismatch.isPresent()) {
      throw new RootMismatch(mismatch.get());
    }
    Optional<ServiceLock> lock = ServiceLock.tryAcquire(directory);
    if (lock.isEmpty()) {
      return Optional.empty();
    }
    try {
      role.prepare(options.storageDirectory());
      binding.recordIn(directory);
      return Optional.of(new Launch(options, directory, lock.get(), storage, RepositoryIdentity.of(options.root())));
    } catch (StateDirectoryRefused | IOException | RuntimeException failure) {
      lock.get().close();
      throw failure;
    }
  }

  public ServeOptions options() {
    return options;
  }

  public StateDirectory directory() {
    return directory;
  }

  public ServiceLock lock() {
    return lock;
  }

  public RepositoryId repository() {
    return repository;
  }

  /** The storage directory as it was located at the start (the binding's path). */
  public Path storage() {
    return storage;
  }

  /** The storage directory as it was located at the start, as text in the platform's form (for a caller that names no path type). */
  public String storagePath() {
    return storage.toString();
  }

  /** The storage directory as the endpoint file names it: the binding's path, with forward slashes. */
  public String storageText() {
    return storage.toString().replace('\\', '/');
  }

  /** The endpoint file of the state directory. */
  public EndpointFile endpointFile(JsonMapper mapper) {
    return new EndpointFile(directory, mapper);
  }

  /** Releases the single-instance lock; the process's shutdown and the lock's owner may both call it. */
  public void releaseLock() throws IOException {
    lock.close();
  }
}
