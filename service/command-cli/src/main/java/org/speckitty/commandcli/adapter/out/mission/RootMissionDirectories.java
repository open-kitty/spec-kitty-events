package org.speckitty.commandcli.adapter.out.mission;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import org.speckitty.commandcli.application.write.port.MissionDirectories;
import org.speckitty.commandcli.application.write.port.MissionRef;

/**
 * The storage boundary of the write service: the root directory it was started on ({@code serve --root}). A Mission directory the
 * caller names is accepted when its real path is an existing directory at or under the root's real path; the containment is checked on
 * every write, after every link is followed, so a link that leaves the root is refused. The service runs no git and reads no Core
 * layout (spec-kitty-events#404).
 */
public final class RootMissionDirectories implements MissionDirectories {
  private final Path root;

  /** @param root the real path of the configured root, taken once at startup */
  public RootMissionDirectories(Path root) {
    this.root = root;
  }

  public Path root() {
    return root;
  }

  @Override
  public Resolution resolve(String missionId, String missionDirectory) {
    try {
      Path named = root.resolve(missionDirectory);
      if (!Files.exists(named, LinkOption.NOFOLLOW_LINKS)) return new Absent();
      Path real = named.toRealPath();
      if (!real.startsWith(root) || !Files.isDirectory(real, LinkOption.NOFOLLOW_LINKS)) return new Outside();
      String relative = root.relativize(real).toString().replace(File.separator, "/");
      return new Inside(new MissionRef(missionId, relative));
    } catch (IOException | RuntimeException unresolvable) {
      // a dangling link, an unreadable path or anything unexpected is not a location inside the root
      return new Outside();
    }
  }
}
