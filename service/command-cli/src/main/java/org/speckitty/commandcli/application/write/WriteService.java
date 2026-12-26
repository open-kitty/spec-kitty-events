package org.speckitty.commandcli.application.write;

import java.time.Duration;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import org.speckitty.commandcli.application.diagnostics.FailureRecord;
import org.speckitty.commandcli.application.write.port.MissionRef;
import org.speckitty.commandcli.application.write.port.RowCodec;
import org.speckitty.commandcli.application.write.port.StatusLog;
import org.speckitty.commandcli.domain.authority.Authority;
import org.speckitty.commandcli.domain.authority.Judgement;
import org.speckitty.commandcli.domain.authority.LedgerIdentity;
import org.speckitty.commandcli.domain.authority.Refusal;
import org.speckitty.commandcli.domain.authority.UnitInput;
import org.speckitty.commandcli.domain.authority.UnreadableMissionLedger;
import org.speckitty.commandcli.domain.authority.UnreducibleLog;
import org.speckitty.commandcli.domain.authority.WriteFold;
import org.speckitty.commandcli.domain.service.RefusalCode;
import org.speckitty.commandcli.domain.service.RefusalReason;

/**
 * The complete FR-026 write check order behind the log and codec ports. The Mission is the {@code missionId} of the request's path, and
 * every row names it (checked by the shape check); its ledger is the store's to find, and the first write creates it (spec-kitty-events#418).
 */
public final class WriteService {
  private static final System.Logger LOG = System.getLogger(WriteService.class.getName());
  private static final String UNREADABLE_DETAIL = "A row cannot be read back from the Mission's ledger, so it is refused and nothing was written.";
  static final String FAULT_DETAIL = "The service met a defect of its own; nothing was acknowledged.";
  static final String KEY_REUSED_DETAIL = "The Idempotency-Key names an earlier write in this Mission's work-package ledger whose rows are"
      + " neither this request's rows nor their first rows; nothing was written.";
  static final String MISSION_KEY_REUSED_DETAIL =
      "The Idempotency-Key names an earlier write with other rows in this Mission's ledger; nothing was written.";
  static final String KEY_PARTLY_WRITTEN_DETAIL =
      "Only the first rows of this request are recorded under this Idempotency-Key (a write cut short, or a key reused for a longer"
          + " request); nothing was written. Send the rest under a new Idempotency-Key.";
  private static final String PERSISTENCE_DETAIL = "The status event log could not be verified or persisted; nothing was acknowledged.";
  /** The refusal detail of a ledger that holds a complete line the fold cannot read: fixed text, naming no line content and no host path. */
  static final String STATUS_LOG_UNPARSEABLE_DETAIL = "The Mission's work-package ledger holds a line that is no stored work-package row, so"
      + " the record cannot be established; nothing was written. A line so damaged is corrected by hand (the status-log repair quarantines"
      + " only an unterminated last line).";

  private final StatusLog statusLog;
  private final RowCodec codec;
  private final WriteTurn turn;
  private final Authority authority;
  private final Duration budget;
  private final LongSupplier nanoClock;
  private final BooleanSupplier draining;
  private final LedgerAppend append;

  /** A service that never abandons a wait: the signal is constant false. */
  public WriteService(StatusLog statusLog, RowCodec codec, WriteTurn turn, Authority authority, Duration budget, LongSupplier nanoClock) {
    this(statusLog, codec, turn, authority, budget, nanoClock, () -> false);
  }

  /** {@code draining} is the service's drain signal (D10): a request still waiting for the turn or the Mission lock stops waiting. */
  public WriteService(StatusLog statusLog, RowCodec codec, WriteTurn turn, Authority authority, Duration budget, LongSupplier nanoClock,
      BooleanSupplier draining) {
    this(statusLog, codec, turn, authority, budget, nanoClock, draining, InstantSource.system());
  }

  /** {@code clock} is the service clock the minted {@code event_id}s take their time part from; no row's {@code at} is compared with it. */
  public WriteService(StatusLog statusLog, RowCodec codec, WriteTurn turn, Authority authority, Duration budget, LongSupplier nanoClock,
      BooleanSupplier draining, InstantSource clock) {
    this(statusLog, codec, turn, authority, budget, nanoClock, draining, clock, new LedgerAppend(clock, new java.security.SecureRandom()));
  }

  /** {@code append} mints the rows' ids and recognises a retry by its idempotency key (spec-kitty-events#418). */
  public WriteService(StatusLog statusLog, RowCodec codec, WriteTurn turn, Authority authority, Duration budget, LongSupplier nanoClock,
      BooleanSupplier draining, InstantSource clock, LedgerAppend append) {
    this.append = append;
    this.statusLog = statusLog;
    this.codec = codec;
    this.turn = turn;
    this.authority = authority;
    this.budget = budget;
    this.nanoClock = nanoClock;
    this.draining = draining;
  }

  public Duration budget() {
    return budget;
  }

  /**
   * Never answers with anything but a coded outcome: an unexpected failure anywhere on the write path is a defect of the service, answered
   * {@code SERVICE_FAULT} (500, #440) with a fixed detail, never a refusal of the request. The turn and the Mission lock are released by their try-with-resources before it is mapped, and a
   * row is appended only by the last step, so nothing a failed request did is left behind.
   */
  public WriteOutcome write(WriteRequest request) {
    try {
      return checkedWrite(request);
    } catch (RuntimeException unexpected) {
      LOG.log(System.Logger.Level.WARNING, FailureRecord.describe(switch (request.kind()) {
        case UNIT -> "recordWorkPackageTransition";
        case BATCH -> "recordWorkPackageTransitionBatch";
        case ANNOTATION -> "recordInnerStateAnnotation";
        case FACT -> "recordOperationalFact";
        case MISSION_ROWS -> "recordMissionRows";
      }, RefusalCode.SERVICE_FAULT.name(), unexpected));
      return refused(RefusalCode.SERVICE_FAULT, FAULT_DETAIL, null);
    }
  }

  private WriteOutcome checkedWrite(WriteRequest request) {
    MissionRef mission = new MissionRef(request.missionId(), ledgerOf(request));
    WriteOutcome foreign = otherLedgerRefusal(mission);
    if (foreign != null) return foreign;
    if (!statusLog.holdsLedger(mission)) {
      // The Mission has no ledger yet, so this write would create it: judge it first against the empty log it would start, and leave
      // nothing behind (no folder, no lock file) for a write that is refused. Its append is only noted: a write judged acceptable is
      // judged again, and appended, under the lock.
      WriteOutcome firstWrite = insideLock(request, new byte[0], bytes -> { });
      if (firstWrite instanceof WriteOutcome.Refused) return firstWrite;
    }
    return lockedWrite(request, mission);
  }

  private WriteOutcome lockedWrite(WriteRequest request, MissionRef mission) {
    long deadline = nanoClock.getAsLong() + budget.toNanos();
    WriteTurn.Acquisition acquisition = turn.acquire(deadline - nanoClock.getAsLong(), draining);
    if (acquisition instanceof WriteTurn.Abandoned) return drainingRefusal();
    if (!(acquisition instanceof WriteTurn.Acquired acquired)) {
      return refused(RefusalCode.SERVICE_BUSY, "Another write is still in progress.", null);
    }
    try (WriteTurn.Turn ignored = acquired.turn()) {
      StatusLog.LockResult<WriteOutcome> result = statusLog.withLock(mission, deadline, draining,
          session -> lockedOutcome(request, session));
      return switch (result) {
        case StatusLog.LockResult.Completed<WriteOutcome> completed -> completed.value();
        case StatusLog.LockResult.LockHeld<WriteOutcome> held -> refused(RefusalCode.STATUS_LOCK_HELD,
            "The Mission status lock is still held.", null);
        case StatusLog.LockResult.Abandoned<WriteOutcome> abandoned -> drainingRefusal();
        case StatusLog.LockResult.PersistenceFailed<WriteOutcome> failed -> refused(
            RefusalCode.STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED, PERSISTENCE_DETAIL, null);
      };
    }
  }

  private static WriteOutcome drainingRefusal() {
    return refused(RefusalCode.SERVICE_DRAINING, null, null);
  }

  /** The ledger a request appends to: the Mission's own for its Mission-level rows (spec-kitty-events#402), else the status ledger. */
  private static MissionRef.Ledger ledgerOf(WriteRequest request) {
    return request.kind() == WriteRequest.Kind.MISSION_ROWS ? MissionRef.Ledger.MISSION : MissionRef.Ledger.STATUS;
  }

  /**
   * The write under the ledger lock, either ledger's. A retry of a complete write appends nothing and is answered only once the ledger as
   * it stands is synced: the write that first appended its rows may have ended before its own sync (spec-kitty-events#419). A failed sync
   * answers no acknowledgement.
   */
  private WriteOutcome lockedOutcome(WriteRequest request, StatusLog.Session session) {
    WriteOutcome outcome = insideLock(request, session.currentBytes(), session::appendAndSync);
    if (outcome instanceof WriteOutcome.Acked acked && acked.appendedLines() == 0) {
      session.syncStored();
    }
    return outcome;
  }

  private WriteOutcome insideLock(WriteRequest request, byte[] current, Consumer<byte[]> appendAndSync) {
    if (request.kind() == WriteRequest.Kind.MISSION_ROWS) return insideMissionLock(request, current, appendAndSync);
    RowCodec.DecodedLog log = codec.decode(current);
    if (LedgerIdentity.holdsAnotherMission(log.values(), request.missionId())) {
      return refused(RefusalCode.MISSION_NOT_FOUND, LedgerIdentity.DETAIL, null);
    }
    try {
      WriteFold.fold(log.values());
    } catch (UnreducibleLog exception) {
      // a complete line that is no stored work-package row (an Events 12 row included, #431, #436): the read service refuses the same ledger
      // (ledger_unparseable). A torn tail never gets here: the session refuses it before the ledger is read.
      return refused(RefusalCode.LEDGER_UNPARSEABLE, STATUS_LOG_UNPARSEABLE_DETAIL, null);
    }
    LedgerAppend.Plan plan = append.plan(request, log, codec);
    if (plan instanceof LedgerAppend.KeyReused) return refused(RefusalCode.IDEMPOTENCY_KEY_REUSED, KEY_REUSED_DETAIL, null);
    List<LedgerAppend.Unit> units = ((LedgerAppend.Append) plan).units();
    List<LedgerAppend.Unit> judged = units.stream().filter(LedgerAppend.Unit::whollyNew).toList();
    Judgement judgement = authority.judge(log.values(), judged.stream().map(WriteService::input).toList(),
        request.kind() == WriteRequest.Kind.BATCH);
    if (judgement instanceof Judgement.Refused refused) return authorityRefusal(request, judged, refused.refusal());
    appendNewUnits(appendAndSync, units);
    return acknowledged(request, units);
  }

  /**
   * A write to the Mission's own ledger (spec-kitty-events#402), under its lock: the same identity guard, ids, idempotency key, read-back
   * and single append as a work-package write, with the Mission as the subject the authority judges. Nothing of the work packages' ledger
   * is read.
   */
  private WriteOutcome insideMissionLock(WriteRequest request, byte[] current, Consumer<byte[]> appendAndSync) {
    RowCodec.DecodedLog log = codec.decode(current);
    if (LedgerIdentity.holdsAnotherMissionLevel(log.values(), request.missionId())) {
      return refused(RefusalCode.MISSION_NOT_FOUND, LedgerIdentity.MISSION_LEDGER_DETAIL, null);
    }
    LedgerAppend.Plan plan = append.plan(request, log, codec);
    if (plan instanceof LedgerAppend.KeyReused reused) {
      return refused(RefusalCode.IDEMPOTENCY_KEY_REUSED, reused.partial() ? KEY_PARTLY_WRITTEN_DETAIL : MISSION_KEY_REUSED_DETAIL, null);
    }
    LedgerAppend.Unit unit = ((LedgerAppend.Append) plan).units().getFirst();
    if (unit.encodedRows().isEmpty()) return acknowledged(request, List.of(unit));
    Judgement judgement;
    try {
      judgement = authority.judgeMission(log.values(), unit.rows(), request.expectedPreviousEventId(), request.missionId());
    } catch (UnreadableMissionLedger exception) {
      // a complete line that is no row of the Mission: the same rule the read service refuses it by (ledger_unparseable)
      return refused(RefusalCode.LEDGER_UNPARSEABLE, UnreadableMissionLedger.DETAIL, null);
    }
    if (judgement instanceof Judgement.Refused refused) {
      Refusal refusal = refused.refusal();
      return new WriteOutcome.Refused(refusal.code(), refusal.reason(), refusal.detail(), refusal.unitIndex());
    }
    int unreadable = AppendVerifier.firstUnreadableMissionRow(codec, log, unit, request.missionId());
    if (unreadable >= 0) return refused(RefusalCode.REQUEST_MALFORMED, UNREADABLE_DETAIL, unreadable);
    appendNewUnits(appendAndSync, List.of(unit));
    return acknowledged(request, List.of(unit));
  }

  /**
   * A row of another Mission in the Mission's other ledger makes the Mission unknown for a write of either ledger (Operator ruling of
   * 26 December 2026, "Write routes too"), as the read service answers for it ({@link OtherLedger}). It is checked before the ledger written
   * is read, so a torn tail of that ledger does not hide it; the ledger's own rows are checked under its lock.
   */
  private WriteOutcome otherLedgerRefusal(MissionRef mission) {
    String detail = OtherLedger.anotherMissionDetail(statusLog, codec, mission);
    return detail == null ? null : refused(RefusalCode.MISSION_NOT_FOUND, detail, null);
  }

  private WriteOutcome authorityRefusal(WriteRequest request, List<LedgerAppend.Unit> newUnits, Refusal refusal) {
    Integer index = refusal.unitIndex() == null ? null : unitIndex(request, newUnits, refusal.unitIndex());
    return new WriteOutcome.Refused(refusal.code(), refusal.reason(), refusal.detail(), index);
  }

  /** The request position of a new unit, which only a batch names. */
  private static Integer unitIndex(WriteRequest request, List<LedgerAppend.Unit> newUnits, int position) {
    return request.kind() == WriteRequest.Kind.BATCH ? newUnits.get(position).index() : null;
  }

  private static void appendNewUnits(Consumer<byte[]> appendAndSync, List<LedgerAppend.Unit> newUnits) {
    int size = newUnits.stream().flatMap(unit -> unit.encodedRows().stream()).mapToInt(row -> row.length).sum();
    if (size == 0) return;
    byte[] append = new byte[size];
    int offset = 0;
    for (LedgerAppend.Unit unit : newUnits) {
      for (byte[] row : unit.encodedRows()) {
        System.arraycopy(row, 0, append, offset, row.length);
        offset += row.length;
      }
    }
    appendAndSync.accept(append);
  }

  /** The rows were appended and synced in one append, or were all stored already: each unit is acknowledged with the ids of all its rows. */
  private static WriteOutcome acknowledged(WriteRequest request, List<LedgerAppend.Unit> units) {
    List<WriteOutcome.UnitAck> acknowledgements = new ArrayList<>();
    int appended = 0;
    for (LedgerAppend.Unit unit : units) {
      acknowledgements.add(new WriteOutcome.UnitAck(unit.eventIds()));
      appended += unit.encodedRows().size();
    }
    return new WriteOutcome.Acked(acknowledgements, request.kind() == WriteRequest.Kind.BATCH, appended);
  }

  private static UnitInput input(LedgerAppend.Unit unit) {
    return new UnitInput(unit.wpId(), unit.rows());
  }

  private static WriteOutcome refused(RefusalCode code, String detail, Integer index) {
    return new WriteOutcome.Refused(code, null, detail, index);
  }

}
