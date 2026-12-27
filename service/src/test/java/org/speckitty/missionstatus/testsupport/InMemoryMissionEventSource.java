package org.speckitty.missionstatus.testsupport;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.speckitty.missionstatus.adapter.out.filesystem.codec.LedgerLineDecoder;
import org.speckitty.missionstatus.application.query.port.out.dto.LedgerEnd;
import org.speckitty.missionstatus.application.query.port.out.dto.LedgerRead;
import org.speckitty.missionstatus.application.query.port.out.dto.LedgerStamp;
import org.speckitty.missionstatus.application.query.port.out.dto.LedgerWindow;
import org.speckitty.missionstatus.application.query.port.out.MissionEventSource;
import org.speckitty.missionstatus.application.query.port.out.dto.MissionRef;
import org.speckitty.missionstatus.application.query.port.out.exceptions.SourceFault;
import org.speckitty.missionstatus.domain.readmodel.cursor.StreamCursor;
import org.speckitty.missionstatus.domain.model.TailClassification;

/**
 * The second source of FR-013: a {@link MissionEventSource} built from RAW bytes, never from {@code LedgerLine} values. Ledger bytes are
 * decoded through the production {@link LedgerLineDecoder}. Missions are kept by id, as the storage keeps them (spec-kitty-events#418), and a
 * test names one by the {@code name} of its {@link FixtureSpec.Mission}.
 * It also carries the instrumentation and the fault injection that the application tests need.
 */
public final class InMemoryMissionEventSource implements MissionEventSource {

  /** The operation a fault is injected into. */
  public enum Op {
    STAMP,
    LEDGER,
    WINDOW
  }

  private static final String EMPTY_DIGEST = StreamCursor.start().invariant();

  private static final class State {
    final String missionId;
    byte[] ledger;
    long version;
    final Map<Op, SourceFault.Kind> faults = new EnumMap<>(Op.class);
    final java.util.Set<Op> unexpected = java.util.EnumSet.noneOf(Op.class);

    State(String missionId, byte[] ledger) {
      this.missionId = missionId;
      this.ledger = ledger == null ? new byte[0] : ledger;
    }
  }

  /** By the test's name of each Mission. */
  private final Map<String, State> missions = new TreeMap<>();
  private SourceFault.Kind listingFault;
  private Runnable beforeWindowRead;
  private java.util.function.LongConsumer windowReads = offset -> { };
  private final Map<String, AtomicInteger> calls = new HashMap<>();

  private InMemoryMissionEventSource() {}

  /** Realises a fixture description in memory. */
  public static InMemoryMissionEventSource from(FixtureSpec spec) {
    InMemoryMissionEventSource source = new InMemoryMissionEventSource();
    spec.missions().forEach(source::addMission);
    return source;
  }

  // ---- instrumentation -----------------------------------------------------------------------------------------------------

  public int calls(String operation) {
    return calls.computeIfAbsent(operation, key -> new AtomicInteger()).get();
  }

  public void resetCalls() {
    calls.clear();
  }

  private void count(String operation) {
    calls.computeIfAbsent(operation, key -> new AtomicInteger()).incrementAndGet();
  }

  // ---- mutation and fault injection ----------------------------------------------------------------------------------------

  public synchronized void addMission(FixtureSpec.Mission mission) {
    missions.put(mission.name(), new State(mission.missionId(), mission.ledger()));
  }

  /** The Mission's folder disappears: the listing drops it and every later operation reports a vanish. */
  public synchronized void removeMission(String name) {
    missions.remove(name);
  }

  public synchronized void appendLedger(String name, String text) {
    appendLedger(name, Rows.forMission(state(name).missionId, text).getBytes(StandardCharsets.UTF_8));
  }

  public synchronized void appendLedger(String name, byte[] bytes) {
    State state = state(name);
    byte[] current = state.ledger == null ? new byte[0] : state.ledger;
    byte[] joined = Arrays.copyOf(current, current.length + bytes.length);
    System.arraycopy(bytes, 0, joined, current.length, bytes.length);
    state.ledger = joined;
    state.version++;
  }

  /** Replaces the whole ledger (a rewrite, shorter or the same length). */
  public synchronized void replaceLedger(String name, byte[] bytes) {
    State state = state(name);
    state.ledger = bytes;
    state.version++;
  }

  /** The ledger is gone (and with it the Mission: a folder without its ledger is no Mission). */
  public synchronized void deleteLedger(String name) {
    State state = state(name);
    state.ledger = null;
    state.version++;
  }

  public synchronized void inject(String name, Op op, SourceFault.Kind kind) {
    state(name).faults.put(op, kind);
  }

  /** The operation fails with a runtime exception that is not a {@link SourceFault} (a bug in the source). */
  public synchronized void injectUnexpected(String name, Op op) {
    state(name).unexpected.add(op);
  }

  public synchronized void clear(String name, Op op) {
    state(name).faults.remove(op);
  }

  /** Runs the action once, just before the next windowed read is served (a write that lands between two readers). */
  public synchronized void beforeNextWindowRead(Runnable action) {
    this.beforeWindowRead = action;
  }

  /** Tells the consumer the offset of every windowed read from now on (how far back a resume reads). */
  public synchronized void onWindowRead(java.util.function.LongConsumer consumer) {
    this.windowReads = consumer;
  }

  /** The storage directory cannot be listed (null repairs it). */
  public synchronized void failListing(SourceFault.Kind kind) {
    this.listingFault = kind;
  }

  private State state(String name) {
    State state = missions.get(name);
    if (state == null) {
      throw new IllegalArgumentException("no Mission " + name);
    }
    return state;
  }

  private State resolve(MissionRef ref, Op op) {
    State state = missions.values().stream().filter(candidate -> candidate.missionId.equals(ref.missionId())).findFirst().orElse(null);
    if (state == null || state.ledger == null) {
      throw new SourceFault(SourceFault.Kind.VANISHED);
    }
    if (state.unexpected.contains(op)) {
      throw new IllegalStateException("injected failure");
    }
    SourceFault.Kind kind = state.faults.get(op);
    if (kind != null) {
      throw new SourceFault(kind);
    }
    return state;
  }

  // ---- the outbound port ---------------------------------------------------------------------------------------------------

  @Override
  public synchronized List<MissionRef> listMissions() {
    count("listMissions");
    if (listingFault != null) {
      throw new SourceFault(listingFault);
    }
    List<MissionRef> refs = new ArrayList<>();
    missions.values().stream().filter(state -> state.ledger != null).map(state -> state.missionId).sorted().forEach(id -> refs.add(new MissionRef(id)));
    return refs;
  }

  @Override
  public synchronized LedgerStamp stampLedger(MissionRef ref) {
    count("stampLedger");
    return stamp(resolve(ref, Op.STAMP));
  }

  @Override
  public synchronized LedgerEnd ledgerEnd(MissionRef ref) {
    count("ledgerEnd");
    State state = resolve(ref, Op.STAMP);
    int end = terminatedLength(state.ledger);
    return new LedgerEnd(end, digestOfLastLine(state.ledger, end), stamp(state));
  }

  @Override
  public synchronized LedgerRead readLedger(MissionRef ref, LedgerStamp stamp) {
    count("readLedger");
    State state = resolve(ref, Op.LEDGER);
    LedgerLineDecoder.Decoded decoded = LedgerLineDecoder.decode(state.ledger);
    return new LedgerRead(decoded.lines(), decoded.tail());
  }

  @Override
  public synchronized LedgerWindow readLedgerFrom(MissionRef ref, long offset) {
    count("readLedgerFrom");
    windowReads.accept(offset);
    if (beforeWindowRead != null) {
      Runnable action = beforeWindowRead;
      beforeWindowRead = null;
      action.run();
    }
    State state = resolve(ref, Op.WINDOW);
    byte[] ledger = state.ledger;
    if (offset > ledger.length) {
      return new LedgerWindow(ledger.length, false, EMPTY_DIGEST, List.of(), TailClassification.NONE);
    }
    int at = (int) offset;
    boolean aligned = at == 0 || ledger[at - 1] == '\n';
    String preceding = !aligned ? EMPTY_DIGEST : at == 0 ? EMPTY_DIGEST : digestOfLastLine(ledger, at);
    LedgerLineDecoder.Decoded decoded = LedgerLineDecoder.decode(Arrays.copyOfRange(ledger, at, ledger.length));
    return new LedgerWindow(ledger.length, aligned, preceding, decoded.lines(), decoded.tail());
  }

  // ---- helpers -------------------------------------------------------------------------------------------------------------

  private static LedgerStamp stamp(State state) {
    byte[] ledger = state.ledger;
    int end = terminatedLength(ledger);
    return LedgerStamp.of(ledger.length, state.version, end, digestOfLastLine(ledger, end));
  }

  private static int terminatedLength(byte[] ledger) {
    for (int i = ledger.length - 1; i >= 0; i--) {
      if (ledger[i] == '\n') {
        return i + 1;
      }
    }
    return 0;
  }

  /** The digest of the physical line that ends at {@code end} (an offset just after a newline). */
  private static String digestOfLastLine(byte[] ledger, int end) {
    if (end == 0) {
      return EMPTY_DIGEST;
    }
    int start = end - 1;
    while (start > 0 && ledger[start - 1] != '\n') {
      start--;
    }
    return org.speckitty.missionstatus.testsupport.Sha256.hex(Arrays.copyOfRange(ledger, start, end));
  }
}
