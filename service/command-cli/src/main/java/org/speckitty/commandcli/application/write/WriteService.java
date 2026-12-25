package org.speckitty.commandcli.application.write;

import java.time.Duration;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import org.speckitty.commandcli.application.diagnostics.FailureRecord;
import org.speckitty.commandcli.application.write.port.MissionRef;
import org.speckitty.commandcli.application.write.port.RowCodec;
import org.speckitty.commandcli.application.write.port.StatusLog;
import org.speckitty.commandcli.domain.authority.Authority;
import org.speckitty.commandcli.domain.authority.Events12Log;
import org.speckitty.commandcli.domain.authority.Judgement;
import org.speckitty.commandcli.domain.authority.LedgerIdentity;
import org.speckitty.commandcli.domain.authority.Refusal;
import org.speckitty.commandcli.domain.authority.UnitInput;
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
  private static final String UNREADABLE_DETAIL = "A row cannot be read back from the status event log, so it is refused and nothing was written.";
  private static final String PERSISTENCE_DETAIL = "The status event log could not be verified or persisted; nothing was acknowledged.";

  private final StatusLog statusLog;
  private final RowCodec codec;
  private final WriteTurn turn;
  private final Authority authority;
  private final Duration budget;
  private final LongSupplier nanoClock;
  private final BooleanSupplier draining;
  private final InstantSource clock;

  /** A service that never abandons a wait: the signal is constant false. */
  public WriteService(StatusLog statusLog, RowCodec codec, WriteTurn turn, Authority authority, Duration budget, LongSupplier nanoClock) {
    this(statusLog, codec, turn, authority, budget, nanoClock, () -> false);
  }

  /** {@code draining} is the service's drain signal (D10): a request still waiting for the turn or the Mission lock stops waiting. */
  public WriteService(StatusLog statusLog, RowCodec codec, WriteTurn turn, Authority authority, Duration budget, LongSupplier nanoClock,
      BooleanSupplier draining) {
    this(statusLog, codec, turn, authority, budget, nanoClock, draining, InstantSource.system());
  }

  /**
   * {@code clock} gives the write's instant, against which the authority bounds the {@code at} of a row on a work package held by
   * continuity (spec-kitty-events#380); the authority itself reads no clock.
   */
  public WriteService(StatusLog statusLog, RowCodec codec, WriteTurn turn, Authority authority, Duration budget, LongSupplier nanoClock,
      BooleanSupplier draining, InstantSource clock) {
    this.clock = clock;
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
   * Never answers with anything but a coded outcome: an unexpected failure anywhere on the write path is a persistence-verification
   * refusal with a fixed detail. The turn and the Mission lock are released by their try-with-resources before it is mapped, and a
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
      }, RefusalCode.STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED.name(), unexpected));
      return refused(RefusalCode.STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED, PERSISTENCE_DETAIL, null);
    }
  }

  private WriteOutcome checkedWrite(WriteRequest request) {
    WriteOutcome refusal = validateRows(request);
    if (refusal != null) return refusal;
    refusal = checkDuplicateIds(request);
    if (refusal != null) return refusal;
    MissionRef mission = new MissionRef(request.missionId());
    if (!statusLog.holdsLedger(mission)) {
      // The Mission has no ledger yet, so this write would create it: judge it first against the empty log it would start, and leave
      // nothing behind (no folder, no lock file) for a write that is refused. A write judged acceptable is judged again under the lock.
      WriteOutcome firstWrite = insideLock(request, new FirstWrite());
      if (firstWrite instanceof WriteOutcome.Refused) return firstWrite;
    }
    return lockedWrite(request, mission);
  }

  private WriteOutcome validateRows(WriteRequest request) {
    for (int index = 0; index < request.units().size(); index++) {
      for (WriteRequest.Row row : request.units().get(index).rows()) {
        String detail = codec.refusal(cast(row.value()));
        if (detail != null) return refused(RefusalCode.REQUEST_MALFORMED, detail, batchIndex(request, index));
      }
    }
    return null;
  }

  private WriteOutcome checkDuplicateIds(WriteRequest request) {
    Set<String> ids = new HashSet<>();
    for (int index = 0; index < request.units().size(); index++) {
      for (WriteRequest.Row row : request.units().get(index).rows()) {
        if (!ids.add(row.eventId())) {
          return refused(RefusalCode.BOOKKEEPING_DOUBLE_EVENT_ID,
              "An event_id occurs more than once in the request.", batchIndex(request, index));
        }
      }
    }
    return null;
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
          session -> insideLock(request, session));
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

  private WriteOutcome insideLock(WriteRequest request, StatusLog.Session session) {
    RowCodec.DecodedLog log = codec.decode(session.currentBytes());
    if (LedgerIdentity.holdsAnotherMission(log.values(), request.missionId())) {
      return refused(RefusalCode.MISSION_NOT_FOUND, LedgerIdentity.DETAIL, null);
    }
    try {
      WriteFold.fold(log.values());
    } catch (Events12Log exception) {
      return refused(RefusalCode.EVENTS_12_LOG, Events12Log.DETAIL, null);
    } catch (UnreducibleLog exception) {
      return refused(RefusalCode.STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED, PERSISTENCE_DETAIL, null);
    }
    ReplayClassifier.Result replay = ReplayClassifier.classify(request, log, codec);
    if (replay instanceof ReplayClassifier.Conflict conflict) {
      return refused(RefusalCode.EVENT_ID_CONFLICT, "The request's event ids conflict with the status event log.",
          conflict.unitIndex());
    }
    List<ReplayClassifier.Unit> units = ((ReplayClassifier.Classified) replay).units();
    List<ReplayClassifier.Unit> newUnits = units.stream().filter(unit -> !unit.replayed()).toList();
    Judgement judgement;
    try {
      judgement = authority.judge(log.values(), newUnits.stream().map(unit -> input(unit.request())).toList(),
          request.kind() == WriteRequest.Kind.BATCH, clock.instant());
    } catch (UnreducibleLog exception) {
      return unjudgeable(request, log, newUnits);
    }
    if (judgement instanceof Judgement.Refused refused) return authorityRefusal(request, newUnits, refused.refusal());
    int unreadable = AppendVerifier.firstUnreadable(codec, log, newUnits);
    if (unreadable >= 0) return unreadableRefusal(request, newUnits, unreadable);
    appendNewUnits(session, newUnits);
    return acknowledged(request, units);
  }

  /** The authority re-folded the log with the new units and could not: a new unit is to blame, else the log itself. */
  private WriteOutcome unjudgeable(WriteRequest request, RowCodec.DecodedLog log, List<ReplayClassifier.Unit> newUnits) {
    int unreadable = AppendVerifier.firstUnreadable(codec, log, newUnits);
    if (unreadable >= 0) return unreadableRefusal(request, newUnits, unreadable);
    return refused(RefusalCode.STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED, PERSISTENCE_DETAIL, null);
  }

  /** The client's row is one the service cannot accept: it would not read back from the log, so nothing is written. */
  private static WriteOutcome unreadableRefusal(WriteRequest request, List<ReplayClassifier.Unit> newUnits, int position) {
    return refused(RefusalCode.REQUEST_MALFORMED, UNREADABLE_DETAIL, unitIndex(request, newUnits, position));
  }

  private WriteOutcome authorityRefusal(WriteRequest request, List<ReplayClassifier.Unit> newUnits, Refusal refusal) {
    Integer index = refusal.unitIndex() == null ? null : unitIndex(request, newUnits, refusal.unitIndex());
    return new WriteOutcome.Refused(refusal.code(), refusal.reason(), refusal.detail(), index);
  }

  /** The request position of a new unit, which only a batch names. */
  private static Integer unitIndex(WriteRequest request, List<ReplayClassifier.Unit> newUnits, int position) {
    return request.kind() == WriteRequest.Kind.BATCH ? newUnits.get(position).index() : null;
  }

  private static void appendNewUnits(StatusLog.Session session, List<ReplayClassifier.Unit> newUnits) {
    if (newUnits.isEmpty()) return;
    int size = newUnits.stream().flatMap(unit -> unit.encodedRows().stream()).mapToInt(row -> row.length).sum();
    byte[] append = new byte[size];
    int offset = 0;
    for (ReplayClassifier.Unit unit : newUnits) {
      for (byte[] row : unit.encodedRows()) {
        System.arraycopy(row, 0, append, offset, row.length);
        offset += row.length;
      }
    }
    session.appendAndSync(append);
  }

  private static WriteOutcome acknowledged(WriteRequest request, List<ReplayClassifier.Unit> units) {
    List<WriteOutcome.UnitAck> acknowledgements = new ArrayList<>();
    for (ReplayClassifier.Unit unit : units) {
      acknowledgements.add(new WriteOutcome.UnitAck(unit.eventIds(), unit.replayed() ? 0 : unit.encodedRows().size(),
          unit.replayed()));
    }
    boolean batch = request.kind() == WriteRequest.Kind.BATCH;
    int fsyncs = units.stream().allMatch(ReplayClassifier.Unit::replayed) ? 0 : 1;
    return new WriteOutcome.Acked(acknowledgements, batch, fsyncs);
  }

  /**
   * The session of a Mission that has no ledger yet: an empty log, and an append that is only noted. A first write is judged against it
   * before anything is created.
   */
  private static final class FirstWrite implements StatusLog.Session {
    @Override
    public byte[] currentBytes() {
      return new byte[0];
    }

    @Override
    public void appendAndSync(byte[] bytes) {
      // nothing is written: the write is judged again, and appended, under the ledger lock
    }
  }

  private static UnitInput input(WriteRequest.UnitRequest unit) {
    return new UnitInput(unit.wpId(), unit.rows().stream().map(row -> cast(row.value())).toList());
  }

  private static WriteOutcome refused(RefusalCode code, String detail, Integer index) {
    return new WriteOutcome.Refused(code, null, detail, index);
  }

  private static Integer batchIndex(WriteRequest request, int index) {
    return request.kind() == WriteRequest.Kind.BATCH ? index : null;
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> cast(Object value) {
    return (Map<String, Object>) value;
  }
}
