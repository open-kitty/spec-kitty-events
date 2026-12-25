package org.speckitty.commandcli.application.write.port;

/**
 * Resolves the Mission directory a request names inside the service's storage boundary, the root it was started on
 * (spec-kitty-events#404, Operator ruling of 25 December 2026, "Configured root"). The caller names the ledger's location; nothing of
 * Core's layout is consulted to find or check it: no {@code kitty-specs/} scan, no {@code meta.json}, no git.
 */
public interface MissionDirectories {
  sealed interface Resolution permits Inside, Absent, Outside {}

  /** An existing directory inside the root: {@code mission.directory()} is its real path, relative to the root's real path. */
  record Inside(MissionRef mission) implements Resolution {}

  /** Nothing exists at the named path. */
  record Absent() implements Resolution {}

  /** The path resolves outside the root (through a link), or is not a directory. */
  record Outside() implements Resolution {}

  Resolution resolve(String missionId, String missionDirectory);
}
