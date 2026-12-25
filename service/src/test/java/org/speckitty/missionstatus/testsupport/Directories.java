package org.speckitty.missionstatus.testsupport;

import java.util.Map;
import org.speckitty.missionstatus.application.query.port.in.dto.MissionDirectory;
import org.speckitty.missionstatus.application.query.port.in.dto.StreamScope;
import org.speckitty.missionstatus.domain.model.MissionId;

/**
 * The Mission directory a test names for a Mission, as a caller does (the service resolves none). The fixtures keep one convention: the
 * Mission of {@link Rows#ALPHA_ID} lives in {@code kitty-specs/alpha}, and so on; any other id names a directory that no fixture has, so a
 * request for it is answered as an unknown Mission.
 */
public final class Directories {

  private static final Map<String, String> SLUGS = Map.of(Rows.ALPHA_ID, "alpha", Rows.BETA_ID, "beta", Rows.GAMMA_ID, "gamma");

  private Directories() {}

  /** {@code kitty-specs/<slug>} of a well-known Mission id. */
  public static String path(String missionId) {
    return missionId == null ? "kitty-specs/absent" : "kitty-specs/" + SLUGS.getOrDefault(missionId, "absent-" + missionId);
  }

  public static MissionDirectory of(String missionId) {
    return new MissionDirectory(path(missionId));
  }

  public static MissionDirectory of(MissionId missionId) {
    return of(missionId.value());
  }

  /** The Mission-scoped stream of a well-known Mission, in its conventional directory. */
  public static StreamScope scope(MissionId missionId) {
    return StreamScope.mission(missionId, of(missionId));
  }

  /**
   * The directory under {@code kitty-specs/} of a tree (a project root or a conformance fixture) whose {@code meta.json} carries the id, as a
   * caller that knows its Missions names it; {@code kitty-specs/absent-<id>} when none does.
   */
  public static String find(java.nio.file.Path tree, String missionId) {
    java.nio.file.Path specs = tree.resolve("kitty-specs");
    if (java.nio.file.Files.isDirectory(specs)) {
      try (java.util.stream.Stream<java.nio.file.Path> dirs = java.nio.file.Files.list(specs)) {
        for (java.nio.file.Path dir : dirs.sorted().toList()) {
          java.nio.file.Path meta = dir.resolve("meta.json");
          if (java.nio.file.Files.isRegularFile(meta) && java.nio.file.Files.readString(meta).contains("\"" + missionId + "\"")) {
            return "kitty-specs/" + dir.getFileName();
          }
        }
      } catch (java.io.IOException | RuntimeException unreadable) {
        // a tree that cannot be read names no directory
      }
    }
    // a Mission whose meta.json cannot be read is still where the caller keeps it: the conventional directory of a well-known id
    return path(missionId);
  }

  /** The query string a route takes for a Mission of a tree: {@code missionDirectory=<its directory>}. */
  public static String query(java.nio.file.Path tree, String missionId) {
    return "missionDirectory=" + find(tree, missionId);
  }

  /** The query string a route takes for a well-known Mission: {@code missionDirectory=kitty-specs/<slug>}. */
  public static String query(String missionId) {
    return "missionDirectory=" + path(missionId);
  }
}
