package org.speckitty.missionstatus.application.query.port.out.dto;

import java.util.Objects;

/**
 * The handle of one Mission directory: its path relative to the project root, with {@code /} between segments (for example
 * {@code kitty-specs/alpha}). The directory holds the Mission's {@code meta.json} and its status log {@code status.events.jsonl}. The
 * listing names the directories under {@code kitty-specs/}; on every other route the caller names it ({@code missionDirectory}, Operator
 * ruling of 25 December 2026, "The caller passes the ledger path"). The application only passes it back; the source checks it.
 */
public record MissionRef(String directory) {

  public MissionRef {
    Objects.requireNonNull(directory, "directory");
  }
}
