package org.speckitty.missionstatus.application.query.port.in.dto;

import org.speckitty.missionstatus.application.query.port.in.exceptions.MissionDirectoryRefused;

/**
 * Where a Mission's status log is read, as the caller names it (Operator ruling of 25 December 2026, "The caller passes the ledger path"):
 * the Mission directory, relative to the project root the service was started on, with {@code /} between segments. The directory holds the
 * Mission's {@code meta.json}, whose {@code mission_id} must be the Mission asked for, and its status log {@code status.events.jsonl}. The
 * service resolves nothing of Core's layout to find it (no stored topology, coordination branch, {@code lanes.json} or coordination
 * worktree): the caller, as for a write's {@code missionDirectory}, decides which directory is the Mission's ledger.
 *
 * <p>The form: at most {@value #MAX_LENGTH} characters; one or more segments separated by {@code /}; no segment empty, {@code .} or
 * {@code ..}; no backslash, no control character and none of {@code < > : " | ? *} (so no drive letter and no absolute path). Anything else
 * is refused before a file is touched, with {@link MissionDirectoryRefused}.
 */
public record MissionDirectory(String path) {

  /** The longest path accepted. */
  public static final int MAX_LENGTH = 1024;

  public MissionDirectory {
    if (!wellFormed(path)) {
      throw new MissionDirectoryRefused();
    }
  }

  /** The caller's value, or {@link MissionDirectoryRefused} when it is absent or not of the form. */
  public static MissionDirectory of(String path) {
    return new MissionDirectory(path);
  }

  static boolean wellFormed(String path) {
    if (path == null || path.isEmpty() || path.length() > MAX_LENGTH) {
      return false;
    }
    for (String segment : path.split("/", -1)) {
      if (segment.isEmpty() || segment.equals(".") || segment.equals("..") || segment.chars().anyMatch(MissionDirectory::forbidden)) {
        return false;
      }
    }
    return true;
  }

  private static boolean forbidden(int c) {
    return c < ' ' || c == 0x7f || "\\<>:\"|?*".indexOf(c) >= 0;
  }
}
