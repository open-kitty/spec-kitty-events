package org.speckitty.launcher.process;

import java.nio.file.Path;
import org.speckitty.launcher.filesystem.StateDirectoryRefused;
import org.speckitty.launcher.filesystem.StorageLocation;

/**
 * What a service does with its storage directory at its start, the one point the two services differ in (spec-kitty-events#418, #434):
 * the write service creates the storage directory under the lock, after the binding is checked, so a refused start creates nothing; the
 * read service only refuses one that exists and is not a directory, before anything is prepared, and never creates it. Both refuse a
 * storage directory that is itself a symbolic link ({@link Launch}).
 */
public interface StorageRole {

  /** The read service's role: a storage directory that exists and is not a directory is refused, and nothing is created. */
  StorageRole READ_ONLY =
      new StorageRole() {
        @Override
        public void check(Path storage) throws StateDirectoryRefused {
          StorageLocation.refuseNonDirectory(storage);
        }

        @Override
        public void prepare(Path storage) {
          // a reader never creates the storage directory: until the write service has, it lists no Mission
        }
      };

  /** Before the state directory is prepared. */
  void check(Path storage) throws StateDirectoryRefused;

  /** Once the lock is held, before the binding is recorded. */
  void prepare(Path storage) throws StateDirectoryRefused;
}
