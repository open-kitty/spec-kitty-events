package org.speckitty.missionstatus.nativesmoke;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.List;

/**
 * Owner-only access as the launcher contract states it and Core's endpoint reader checks it: mode 0700 for the state directory and 0600 for
 * its files on POSIX; on Windows an ACL whose every entry allows the file's owner and no one else.
 */
final class OwnerOnlyAssert {

  private OwnerOnlyAssert() {}

  static void directory(Path path) throws IOException {
    check(path, true);
  }

  static void file(Path path) throws IOException {
    check(path, false);
  }

  private static void check(Path path, boolean directory) throws IOException {
    assertThat(Files.isSymbolicLink(path)).isFalse();
    assertThat(directory ? Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS) : Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)).isTrue();
    if (path.getFileSystem().supportedFileAttributeViews().contains("posix")) {
      assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(path, LinkOption.NOFOLLOW_LINKS)))
          .as((directory ? "the state directory" : "the endpoint file") + "'s mode")
          .isEqualTo(directory ? "rwx------" : "rw-------");
      return;
    }
    AclFileAttributeView acl = Files.getFileAttributeView(path, AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
    assertThat(acl).as("an ACL view where there are no POSIX modes").isNotNull();
    UserPrincipal owner = acl.getOwner();
    List<AclEntry> entries = acl.getAcl();
    assertThat(entries).as("the ACL of " + (directory ? "the state directory" : "the endpoint file")).isNotEmpty();
    assertThat(entries).allSatisfy(entry -> {
      assertThat(entry.type()).isEqualTo(AclEntryType.ALLOW);
      assertThat(entry.principal()).isEqualTo(owner);
    });
  }
}
