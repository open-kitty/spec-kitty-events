package org.speckitty.missionstatus.adapter.out.statuslog;

import java.nio.file.Path;
import java.util.regex.Pattern;

/**
 * Where the services keep a Mission's ledgers in the storage directory they are configured with (spec-kitty-events#418, Operator rulings
 * of 25 December 2026, "Land #416, follow up" and "Repository folder for now"): one folder per Mission, named by its {@code mission_id},
 * with the Mission's work-package status ledger in it, {@code <storage>/<mission_id>/status.events.jsonl}, and beside it the Mission's own
 * ledger of Mission-level rows, {@code <storage>/<mission_id>/mission.events.jsonl} (spec-kitty-events#402). Each ledger file has its own
 * lock ({@link LedgerLockPath}), so a write to one never waits for the other.
 *
 * <p>The write and the read service share this one rule, so a ledger one writes is the ledger the other reads. The path is computed by
 * the service from the Mission's id alone: no caller names a path, and nothing of Core's layout ({@code kitty-specs/}, {@code meta.json},
 * a checkout) is consulted. The id is the only path component that comes from a request, so its grammar is checked strictly here: a
 * 26-character ULID in Crockford base32, upper case (so it is one safe segment on every platform, and two ids never differ by case only).
 */
public final class LedgerLayout {

  /**
   * The storage directory's name under the root when none is configured: a visible folder beside Core's {@code kitty-specs/} and
   * {@code kitty-ops/}, owned by Events and outside {@code .kittify/} (Core's and the Charter's tree), so the user's ordinary commits
   * carry it.
   */
  public static final String DEFAULT_STORAGE_DIRECTORY = "kitty-events";

  /** The file name of a Mission's work-package status ledger in its folder. */
  public static final String STATUS_LEDGER = "status.events.jsonl";

  /**
   * The file name of a Mission's ledger of Mission-level rows in its folder (spec-kitty-events#402): the rows that record the Mission
   * itself ({@code MissionCreated} and the step-progression rows), kept apart from the work-package status ledger.
   */
  public static final String MISSION_LEDGER = "mission.events.jsonl";

  private static final Pattern MISSION_ID = Pattern.compile("[0-9A-HJKMNP-TV-Z]{26}");

  private LedgerLayout() {}

  /** Whether {@code missionId} is a Mission id this layout accepts as a folder name: exactly a ULID, upper case. */
  public static boolean isMissionId(String missionId) {
    return missionId != null && MISSION_ID.matcher(missionId).matches();
  }

  /** The storage directory under {@code root} when none is configured. */
  public static Path defaultStorage(Path root) {
    return root.resolve(DEFAULT_STORAGE_DIRECTORY);
  }

  /**
   * The Mission's folder, {@code <storage>/<missionId>}.
   *
   * @throws IllegalArgumentException when {@code missionId} is not a Mission id ({@link #isMissionId})
   */
  public static Path missionFolder(Path storage, String missionId) {
    if (!isMissionId(missionId)) {
      throw new IllegalArgumentException("not a Mission id");
    }
    return storage.resolve(missionId);
  }

  /** The Mission's work-package status ledger, {@code <storage>/<missionId>/status.events.jsonl}. */
  public static Path statusLedger(Path storage, String missionId) {
    return missionFolder(storage, missionId).resolve(STATUS_LEDGER);
  }

  /** The Mission's ledger of Mission-level rows, {@code <storage>/<missionId>/mission.events.jsonl} (spec-kitty-events#402). */
  public static Path missionLedger(Path storage, String missionId) {
    return missionFolder(storage, missionId).resolve(MISSION_LEDGER);
  }
}
