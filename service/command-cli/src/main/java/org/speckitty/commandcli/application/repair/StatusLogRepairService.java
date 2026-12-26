package org.speckitty.commandcli.application.repair;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import org.speckitty.commandcli.application.diagnostics.FailureRecord;
import org.speckitty.commandcli.application.write.OtherLedger;
import org.speckitty.commandcli.application.write.WriteRequest;
import org.speckitty.commandcli.application.write.WriteTurn;
import org.speckitty.commandcli.application.write.port.MissionRef;
import org.speckitty.commandcli.application.write.port.RowCodec;
import org.speckitty.commandcli.application.write.port.StatusLog;
import org.speckitty.commandcli.domain.authority.Events12Log;
import org.speckitty.commandcli.domain.authority.LedgerIdentity;
import org.speckitty.commandcli.domain.authority.LogLine;
import org.speckitty.commandcli.domain.authority.MissionContinuity;
import org.speckitty.commandcli.domain.authority.WriteFold;
import org.speckitty.commandcli.domain.service.RefusalCode;

/**
 * The explicit, operator-invoked repair of a Mission's torn status log (#222), or of the Mission's own ledger of Mission-level rows
 * ({@code mission.events.jsonl}, spec-kitty-events#402) when the request names {@link MissionRef.Ledger#MISSION}. It is never part of a write. It finds the Mission's ledger
 * by its id as a write does (a Mission with no ledger is not found, and nothing is created; nor is one with a row of another Mission in
 * either of its ledgers, Operator ruling of 26 December 2026, "Write routes too"), takes the same in-process turn and the same Mission lock under the same budget, lets the log store repair the tail,
 * and reports what was done and whether the log it left reads and folds as the next write would.
 *
 * <p>The tail is completed only when the fragment is exactly one status row that folds after the log's prefix, with an {@code event_id}
 * no earlier row has; any other fragment is quarantined, so a repair never leaves the log LF-terminated but unfoldable. For the Mission's
 * own ledger the same holds with the Mission ledger's reading in place of the fold: the fragment must be one Mission-level row of the
 * Mission and the prefix followed by it must give the Mission's position ({@link MissionContinuity#held}, the rule both services read that
 * ledger by); the quarantine file is {@code mission.events.jsonl.torn}. A complete line that is no row of the Mission is not repaired: it is
 * reported ({@code readableAfterRepair} false) and corrected by hand. Everything the
 * repair does after the store has acted (the readability check) is reported, never refused: a repair already done is not a 500.
 */
public final class StatusLogRepairService {
  private static final System.Logger LOG = System.getLogger(StatusLogRepairService.class.getName());
  private static final String NO_LEDGER_DETAIL = "The Mission has no status event log in the service's storage.";
  private static final String NO_MISSION_LEDGER_DETAIL = "The Mission has no ledger of Mission-level rows in the service's storage.";
  private static final String LOCK_HELD_DETAIL = "The Mission status lock is still held.";
  private static final String BUSY_DETAIL = "Another write is still in progress.";
  private static final String PERSISTENCE_DETAIL = "The status event log could not be repaired; no byte of it was lost, and the repair may have taken effect, so re-run it.";
  private static final String UNEXPECTED_DETAIL = "The repair failed unexpectedly; no byte of the log was lost, so re-run it.";

  private final StatusLog statusLog;
  private final RowCodec codec;
  private final WriteTurn turn;
  private final Duration budget;
  private final LongSupplier nanoClock;
  private final BooleanSupplier draining;

  /** A service that never abandons a wait: the signal is constant false. */
  public StatusLogRepairService(StatusLog statusLog, RowCodec codec, WriteTurn turn, Duration budget, LongSupplier nanoClock) {
    this(statusLog, codec, turn, budget, nanoClock, () -> false);
  }

  /** {@code draining} is the service's drain signal (D10): a repair still waiting for the turn or the Mission lock stops waiting. */
  public StatusLogRepairService(StatusLog statusLog, RowCodec codec, WriteTurn turn, Duration budget, LongSupplier nanoClock,
      BooleanSupplier draining) {
    this.statusLog = Objects.requireNonNull(statusLog, "statusLog");
    this.codec = Objects.requireNonNull(codec, "codec");
    this.turn = Objects.requireNonNull(turn, "turn");
    this.budget = Objects.requireNonNull(budget, "budget");
    this.nanoClock = Objects.requireNonNull(nanoClock, "nanoClock");
    this.draining = Objects.requireNonNull(draining, "draining");
  }
  /** The shared write budget this service waits under (the same bean as the write path's). */
  public Duration budget() {
    return budget;
  }


  /** The repair of the Mission's status log; see {@link #repair(String, MissionRef.Ledger, WriteRequest.Context)}. */
  public RepairOutcome repair(String missionId, WriteRequest.Context context) {
    return repair(missionId, MissionRef.Ledger.STATUS, context);
  }

  /**
   * The repair of the Mission's {@code ledger}. Never answers with anything but a coded outcome; the turn and the ledger's lock are released
   * before an unexpected failure is mapped.
   */
  public RepairOutcome repair(String missionId, MissionRef.Ledger ledger, WriteRequest.Context context) {
    try {
      return checkedRepair(new MissionRef(missionId, ledger));
    } catch (RuntimeException unexpected) {
      return unexpectedFailure(unexpected);
    }
  }

  /** The one seam of the last-resort catch-all: it logs the content-free {@link FailureRecord} once, then answers the coded 500. */
  private RepairOutcome unexpectedFailure(RuntimeException unexpected) {
    LOG.log(System.Logger.Level.WARNING,
        FailureRecord.describe("repairStatusLog", RefusalCode.STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED.name(), unexpected));
    return new RepairOutcome.Refused(RefusalCode.STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED, UNEXPECTED_DETAIL);
  }

  private RepairOutcome checkedRepair(MissionRef mission) {
    // a Mission with no ledger has nothing to repair, and a repair never creates one (spec-kitty-events#418)
    if (!statusLog.holdsLedger(mission)) {
      return new RepairOutcome.Refused(RefusalCode.MISSION_NOT_FOUND, isMissionLedger(mission) ? NO_MISSION_LEDGER_DETAIL : NO_LEDGER_DETAIL);
    }
    RepairOutcome foreign = otherLedgerRefusal(mission);
    if (foreign != null) return foreign;
    return lockedRepair(mission);
  }

  private static boolean isMissionLedger(MissionRef mission) {
    return mission.ledger() == MissionRef.Ledger.MISSION;
  }

  private RepairOutcome lockedRepair(MissionRef mission) {
    long deadline = nanoClock.getAsLong() + budget.toNanos();
    WriteTurn.Acquisition acquisition = turn.acquire(deadline - nanoClock.getAsLong(), draining);
    if (acquisition instanceof WriteTurn.Abandoned) return new RepairOutcome.Refused(RefusalCode.SERVICE_DRAINING, null);
    if (!(acquisition instanceof WriteTurn.Acquired acquired)) return new RepairOutcome.Refused(RefusalCode.SERVICE_BUSY, BUSY_DETAIL);
    try (WriteTurn.Turn ignored = acquired.turn()) {
      StatusLog.LockResult<RepairOutcome> result =
          statusLog.withLock(mission, deadline, draining,
              session -> isMissionLedger(mission) ? insideMissionLedgerLock(mission.missionId(), session) : insideLock(mission.missionId(), session));
      return switch (result) {
        case StatusLog.LockResult.Completed<RepairOutcome> completed -> completed.value();
        case StatusLog.LockResult.LockHeld<RepairOutcome> held ->
            new RepairOutcome.Refused(RefusalCode.STATUS_LOCK_HELD, LOCK_HELD_DETAIL);
        case StatusLog.LockResult.Abandoned<RepairOutcome> abandoned ->
            new RepairOutcome.Refused(RefusalCode.SERVICE_DRAINING, null);
        case StatusLog.LockResult.PersistenceFailed<RepairOutcome> failed ->
            new RepairOutcome.Refused(RefusalCode.STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED, PERSISTENCE_DETAIL);
      };
    }
  }

  private RepairOutcome insideLock(String missionId, StatusLog.Session session) {
    // another Mission's log is not this Mission's to repair; a log the codec cannot decode is left to the repair, which keeps every byte
    if (holdsAnotherMission(session.storedBytes(), missionId)) {
      return new RepairOutcome.Refused(RefusalCode.MISSION_NOT_FOUND, LedgerIdentity.DETAIL);
    }
    // an Events 12 log is not one this service reads, so it does not repair it either: service-v0.1.0-rc.5 does
    if (holdsEvents12Rows(session.storedBytes())) {
      return new RepairOutcome.Refused(RefusalCode.EVENTS_12_LOG, Events12Log.DETAIL);
    }
    StatusLog.RepairResult result = session.repairTail(this::isCompleteRow);
    return new RepairOutcome.Repaired(result.action(), result.movedBytes(), readable(result));
  }

  /**
   * The repair of the Mission's own ledger (spec-kitty-events#402), under its lock: a ledger holding a row of another Mission is not this
   * Mission's to repair; otherwise the tail is completed when the fragment is one Mission-level row the ledger reads with, and quarantined
   * else. There are no Events 12 rows in this ledger: the write service creates it with Events 13 rows only.
   */
  private RepairOutcome insideMissionLedgerLock(String missionId, StatusLog.Session session) {
    if (holdsAnotherMissionLevel(session.storedBytes(), missionId)) {
      return new RepairOutcome.Refused(RefusalCode.MISSION_NOT_FOUND, LedgerIdentity.MISSION_LEDGER_DETAIL);
    }
    StatusLog.RepairResult result = session.repairTail((prefix, fragment) -> isCompleteMissionRow(prefix, fragment, missionId));
    return new RepairOutcome.Repaired(result.action(), result.movedBytes(), readableMissionLedger(result, missionId));
  }

  /**
   * A row of another Mission in the Mission's other ledger makes the Mission unknown for a repair of either ledger too (Operator ruling of
   * 26 December 2026, "Write routes too"; {@link OtherLedger}): checked before the repaired ledger is locked, and nothing is repaired.
   */
  private RepairOutcome otherLedgerRefusal(MissionRef mission) {
    String detail = OtherLedger.anotherMissionDetail(statusLog, codec, mission);
    return detail == null ? null : new RepairOutcome.Refused(RefusalCode.MISSION_NOT_FOUND, detail);
  }

  private boolean holdsAnotherMissionLevel(byte[] stored, String missionId) {
    try {
      return LedgerIdentity.holdsAnotherMissionLevel(codec.decode(stored).values(), missionId);
    } catch (RuntimeException undecodable) {
      return false;
    }
  }

  /** Whether the Mission ledger the repair left reads as the next write reads it; any failure of the check is {@code false}. */
  private boolean readableMissionLedger(StatusLog.RepairResult result, String missionId) {
    if (result.action() == StatusLog.RepairResult.Action.COMPLETED) return true;
    try {
      MissionContinuity.held(codec.decode(result.bytesAfter()).values(), missionId);
      return true;
    } catch (RuntimeException unreadable) {
      return false;
    }
  }

  /**
   * True iff {@code fragment} plus a LF decodes to exactly one row, the {@code prefix} decodes, no row of the prefix has the row's
   * {@code event_id}, and the prefix followed by the row reads as the Mission's ledger ({@link MissionContinuity#held}). False on any doubt.
   */
  boolean isCompleteMissionRow(byte[] prefix, byte[] fragment, String missionId) {
    try {
      LogLine.Value row = singleRow(fragment);
      if (row == null) return false;
      List<LogLine> lines = new ArrayList<>(codec.decode(prefix).values());
      if (repeatsAnEventId(lines, row)) return false;
      lines.add(row);
      MissionContinuity.held(lines, missionId);
      return true;
    } catch (RuntimeException unfit) {
      return false;
    }
  }

  /** Whether the stored log holds a row of another Mission (its decodable lines only). */
  private boolean holdsAnotherMission(byte[] stored, String missionId) {
    try {
      return LedgerIdentity.holdsAnotherMission(codec.decode(stored).values(), missionId);
    } catch (RuntimeException undecodable) {
      return false;
    }
  }

  /** Whether the stored log holds a row written for Events 12; a log the codec cannot decode is left to the repair, which keeps every byte. */
  private boolean holdsEvents12Rows(byte[] stored) {
    try {
      return WriteFold.holdsEvents12Rows(codec.decode(stored).values());
    } catch (RuntimeException undecodable) {
      return false;
    }
  }

  /** Whether the log the repair left reads and folds as the next write would; any failure of the check is {@code false}, never an error. */
  private boolean readable(StatusLog.RepairResult result) {
    if (result.action() == StatusLog.RepairResult.Action.COMPLETED) return true;
    try {
      WriteFold.fold(codec.decode(result.bytesAfter()).values());
      return true;
    } catch (RuntimeException unreadable) {
      return false;
    }
  }

  /**
   * True iff {@code fragment} plus a LF decodes to exactly one status row, the {@code prefix} decodes, no row of the prefix has the
   * row's {@code event_id}, and the prefix followed by the row folds. False on any doubt, including any exception.
   */
  boolean isCompleteRow(byte[] prefix, byte[] fragment) {
    try {
      LogLine.Value row = singleRow(fragment);
      if (row == null) return false;
      List<LogLine> lines = new ArrayList<>(codec.decode(prefix).values());
      if (repeatsAnEventId(lines, row)) return false;
      lines.add(row);
      WriteFold.fold(lines);
      return true;
    } catch (RuntimeException unfit) {
      return false;
    }
  }

  /** The one row the fragment reads as under the log reader's codec, or null: the strictness of the write path's read-back. */
  private LogLine.Value singleRow(byte[] fragment) {
    byte[] line = new byte[fragment.length + 1];
    System.arraycopy(fragment, 0, line, 0, fragment.length);
    line[fragment.length] = '\n';
    List<RowCodec.Line> lines = codec.decode(line).lines().stream().filter(entry -> !(entry.value() instanceof LogLine.Blank)).toList();
    if (lines.size() != 1 || !(lines.getFirst().value() instanceof LogLine.Value value)) return null;
    return value;
  }

  /**
   * A row whose {@code event_id} equals an earlier row's would be folded away or conflict, so it is not a row to complete. A row without an id is not a repeat.
   */
  private static boolean repeatsAnEventId(List<LogLine> earlier, LogLine.Value row) {
    Object id = row.row().get("event_id");
    if (id == null) return false;
    for (LogLine line : earlier) {
      if (line instanceof LogLine.Value value && id.equals(value.row().get("event_id"))) return true;
    }
    return false;
  }
}
