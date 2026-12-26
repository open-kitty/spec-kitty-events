package org.speckitty.missionstatus.application.query;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ScheduledExecutorService;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import org.speckitty.missionstatus.application.query.port.in.dto.ChangeBatch;
import org.speckitty.missionstatus.application.query.port.in.MissionStatusQuery;
import org.speckitty.missionstatus.application.query.port.in.exceptions.MissionStatusUnavailable;
import org.speckitty.missionstatus.application.query.port.in.dto.PageRequest;
import org.speckitty.missionstatus.application.query.port.in.exceptions.StreamRefused;
import org.speckitty.missionstatus.application.query.port.in.exceptions.MissionHistoryNotFound;
import org.speckitty.missionstatus.application.query.port.in.exceptions.WorkPackageHistoryNotFound;
import org.speckitty.missionstatus.application.query.port.in.dto.StreamScope;
import org.speckitty.missionstatus.application.query.port.in.Subscription;
import org.speckitty.missionstatus.application.query.port.out.dto.LedgerRead;
import org.speckitty.missionstatus.application.query.port.out.dto.LedgerStamp;
import org.speckitty.missionstatus.application.query.port.out.MissionEventSource;
import org.speckitty.missionstatus.application.query.port.out.dto.MissionRef;
import org.speckitty.missionstatus.application.query.port.out.exceptions.SourceFault;
import org.speckitty.missionstatus.application.query.stream.ChangeFeed;
import org.speckitty.missionstatus.application.query.stream.Resume;
import org.speckitty.missionstatus.application.query.stream.StreamSettings;
import org.speckitty.missionstatus.domain.readmodel.cursor.StreamCursor;
import org.speckitty.missionstatus.domain.model.Diagnostic;
import org.speckitty.missionstatus.domain.model.DiagnosticCode;
import org.speckitty.missionstatus.domain.model.LedgerLine;
import org.speckitty.missionstatus.domain.model.LineKind;
import org.speckitty.missionstatus.domain.model.MalformedReason;
import org.speckitty.missionstatus.domain.model.MissionEvent;
import org.speckitty.missionstatus.domain.model.MissionId;
import org.speckitty.missionstatus.domain.model.MissionLedgerLine;
import org.speckitty.missionstatus.domain.model.MissionPosition;
import org.speckitty.missionstatus.domain.model.StatusSnapshot;
import org.speckitty.missionstatus.domain.model.TailClassification;
import org.speckitty.missionstatus.domain.model.WorkPackageHistory;
import org.speckitty.missionstatus.domain.readmodel.overview.LedgerState;
import org.speckitty.missionstatus.domain.readmodel.overview.MissionLedgerState;
import org.speckitty.missionstatus.domain.readmodel.overview.WorkPackageState;
import org.speckitty.missionstatus.domain.readmodel.overview.MissionOverview;
import org.speckitty.missionstatus.domain.readmodel.overview.MissionPage;
import org.speckitty.missionstatus.domain.readmodel.overview.OverviewDeriver;
import org.speckitty.missionstatus.domain.readmodel.overview.RecordView;
import org.speckitty.missionstatus.domain.readmodel.paging.Pager;
import org.speckitty.missionstatus.domain.redaction.LeakClasses;
import org.speckitty.missionstatus.domain.redaction.ProjectionError;
import org.speckitty.missionstatus.domain.redaction.Projector;
import org.speckitty.missionstatus.domain.redaction.RecordProjection;
import org.speckitty.missionstatus.domain.readmodel.reducer.AtThenEventId;
import org.speckitty.missionstatus.domain.readmodel.reducer.StatusReducer;
import org.speckitty.missionstatus.domain.readmodel.reducer.UnreducibleLedgerException;

/**
 * The application service behind {@link MissionStatusQuery}. It lists the Missions whose ledger the storage holds (spec-kitty-events#418:
 * identity from the folder's id and the ledger's rows, never {@code meta.json}), stamps each ledger,
 * serves the reduction from the {@link ProjectionCache} when the stamp is unchanged, derives the overview and pages it. Every fault of
 * the failure table is decided here: a row that omits a Mission, a row that serves an empty item, or a row that refuses the whole read
 * with {@link MissionStatusUnavailable}. Each occurrence is reported once through the injected diagnostics consumer; a diagnostic never
 * carries a path, a line text or an operating-system message.
 */
public final class MissionStatusQueryService implements MissionStatusQuery {

  /** The shape of an event id the projector serves: a ULID, anchored at the start as the oracle's pattern is. */
  private static final Pattern EVENT_ID = Pattern.compile("^[0-9A-HJKMNP-TV-Z]{26}$");

  /** The contract's {@code WpId}, matched whole. */
  private static final Pattern WP_ID = Pattern.compile("WP[0-9]{2,}");

  private static final int MAX_WP_ID_LENGTH = 64;

  /** The contract's bound of a served id. */
  private static final int MAX_ID_LENGTH = 64;

  private final MissionEventSource source;
  private final Consumer<Diagnostic> diagnostics;
  private final LeakClasses leaks;
  private final ProjectionCache cache;
  private final ChangeFeed feed;

  /**
   * @param source the outbound port
   * @param clock the clock the feed uses to decide when a re-list is due
   * @param diagnostics called once per occurrence of a fault
   * @param executor runs the feed's poll tick; the application creates no thread
   * @param settings poll and re-list intervals and the subscriber queue capacity
   * @param leaks the host-path, e-mail and secret patterns the projection applies
   */
  public MissionStatusQueryService(
      MissionEventSource source, Clock clock, Consumer<Diagnostic> diagnostics, ScheduledExecutorService executor, StreamSettings settings, LeakClasses leaks) {
    this(source, clock, diagnostics, executor, settings, leaks, new ProjectionCache(new StatusReducer(new AtThenEventId())));
  }

  MissionStatusQueryService(
      MissionEventSource source,
      Clock clock,
      Consumer<Diagnostic> diagnostics,
      ScheduledExecutorService executor,
      StreamSettings settings,
      LeakClasses leaks,
      ProjectionCache cache) {
    this.source = Objects.requireNonNull(source, "source");
    this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
    this.leaks = Objects.requireNonNull(leaks, "leaks");
    this.cache = Objects.requireNonNull(cache, "cache");
    this.feed =
        new ChangeFeed(
            source,
            Objects.requireNonNull(clock, "clock"),
            diagnostics,
            Objects.requireNonNull(executor, "executor"),
            Objects.requireNonNull(settings, "settings"),
            this::unwatched);
  }

  ProjectionCache cache() {
    return cache;
  }

  public ChangeFeed feed() {
    return feed;
  }

  // ---- missions ----------------------------------------------------------------------------------------------------------------

  @Override
  public MissionPage missions(PageRequest request) {
    return Pager.page(listing(), request.pageSize(), request.pageCursor());
  }

  // ---- one Mission, one work package (spec-kitty-events#385) --------------------------------------------------------------------

  /**
   * The overview of one Mission, as its item of the listing: an unknown Mission, or one whose ledger holds a row of another Mission, is not
   * found; a ledger that cannot be read or is an Events 12 log is served as the listing serves it (its record members null).
   */
  @Override
  public MissionOverview mission(String missionId) {
    if (missionId == null || !EVENT_ID.matcher(missionId).matches()) {
      throw new MissionHistoryNotFound();
    }
    MissionId id = new MissionId(missionId);
    try {
      return overviewOf(new Resolved(new MissionRef(missionId), id, id.mid8()));
    } catch (Mismatch foreign) {
      throw new MissionHistoryNotFound();
    } catch (SourceFault fault) {
      switch (fault.kind()) {
        case VANISHED -> throw new MissionHistoryNotFound();
        case PATH_REFUSED -> {
          // a Mission folder that is a link, or that leaves the storage directory, is no Mission of this storage
          note(DiagnosticCode.PATH_REFUSED, id.mid8());
          throw new MissionHistoryNotFound();
        }
        case DIR_UNREADABLE -> throw refuse(DiagnosticCode.MISSION_DIR_UNREADABLE, id.mid8(), null);
        case LEDGER_UNREADABLE -> throw refuse(DiagnosticCode.LEDGER_UNREADABLE, id.mid8(), null);
      }
      throw fault;
    }
  }

  /**
   * One work package's latest recorded state, its entry in the Mission's overview. Unlike the overview, a log that was not read is refused
   * (there is no entry to serve in its place): an Events 12 log with 422 {@code EVENTS_12_LOG}, an unreadable one with 500.
   */
  @Override
  public WorkPackageState workPackage(String missionId, String wpId) {
    if (missionId == null || !EVENT_ID.matcher(missionId).matches() || wpId == null || wpId.length() > MAX_WP_ID_LENGTH || !WP_ID.matcher(wpId).matches()) {
      throw new WorkPackageHistoryNotFound();
    }
    MissionOverview overview;
    try {
      overview = mission(missionId);
    } catch (MissionHistoryNotFound unknown) {
      throw new WorkPackageHistoryNotFound();
    }
    switch (overview.ledger()) {
      case EVENTS_12 -> throw refuse(DiagnosticCode.EVENTS_12_LOG, overview.mid8(), null);
      case UNREADABLE -> throw refuse(DiagnosticCode.LEDGER_UNREADABLE, overview.mid8(), null);
      case READ -> { }
    }
    return overview.workPackages().stream().filter(wp -> wp.wpId().equals(wpId)).findFirst().orElseThrow(WorkPackageHistoryNotFound::new);
  }

  // ---- the history of one work package ------------------------------------------------------------------------------------------

  /**
   * The history route (spec-kitty-events#380). The Mission is found as the stream finds it, by its id in the storage; the ledger is read whole on every call (the
   * cache keeps snapshots, not rows) and reduced with the same reducer, so a log that the overview refuses is refused here with the same
   * code. Unlike the overview, an unreadable ledger is refused too: there is no empty history to serve in its place.
   */
  @Override
  public WorkPackageHistory workPackageHistory(String missionId, String wpId) {
    if (missionId == null || !EVENT_ID.matcher(missionId).matches() || wpId == null || wpId.length() > MAX_WP_ID_LENGTH || !WP_ID.matcher(wpId).matches()) {
      throw new WorkPackageHistoryNotFound();
    }
    Resolved resolved;
    try {
      resolved = locate(new MissionId(missionId));
    } catch (StreamRefused unknown) {
      throw new WorkPackageHistoryNotFound();
    }
    List<LedgerLine> lines = wholeLedger(resolved, WorkPackageHistoryNotFound::new);
    WorkPackageHistory history;
    try {
      history = cache.history(lines, wpId);
    } catch (UnreducibleLedgerException malformed) {
      throw refuse(codeOf(malformed.reason()), resolved.mid8(), lineOf(malformed.reason(), malformed.lineNumber()));
    }
    if (history.isEmpty()) {
      throw new WorkPackageHistoryNotFound();
    }
    try {
      return new RecordProjection(new Projector(leaks)).history(history);
    } catch (ProjectionError refused) {
      throw refuse(DiagnosticCode.PROJECTION_REFUSED, resolved.mid8(), null);
    }
  }

  // ---- the Mission-level rows of one Mission ---------------------------------------------------------------------------------------

  /**
   * The Mission history route: the Mission-level rows of the log in file order, as recorded, each text value projected on its own. The log is read whole and refused exactly as the
   * work package history refuses it (a malformed line, an unreadable log; a torn tail is not yet written, and reported when it persists); a log with no Mission-level row, an absent one
   * included, is an empty history. No row is folded, deduplicated or interpreted.
   */
  @Override
  public List<MissionEvent> missionHistory(String missionId) {
    if (missionId == null || !EVENT_ID.matcher(missionId).matches()) {
      throw new MissionHistoryNotFound();
    }
    Resolved resolved;
    try {
      resolved = locate(new MissionId(missionId));
    } catch (StreamRefused unknown) {
      throw new MissionHistoryNotFound();
    }
    List<MissionEvent> events = new ArrayList<>();
    List<LedgerLine> lines = wholeLedger(resolved, MissionHistoryNotFound::new);
    StatusReducer.refusal(lines).ifPresent(refused -> {
      throw refuse(codeOf(refused.reason()), resolved.mid8(), lineOf(refused.reason(), refused.lineNumber()));
    });
    for (LedgerLine line : lines) {
      if (line.kind() instanceof LineKind.Mission mission) {
        events.add(mission.event());
      }
    }
    events.addAll(missionLedgerRows(resolved));
    // Each value is redacted on its own (a secret-shaped text is served as null): one such value does not refuse the whole history.
    RecordProjection projection = new RecordProjection(new Projector(leaks));
    return events.stream().map(projection::missionEvent).toList();
  }

  /**
   * The rows of the Mission's own ledger (spec-kitty-events#402), as recorded and in ledger order. Each line is judged by the rule the write
   * service applies to the same ledger ({@link MissionLedgerLine}): a line that is no Mission-level row of the Mission refuses the read
   * ({@code ledger_unparseable}, as the write service refuses to append to it), a row naming another Mission makes the Mission's history not
   * found ({@code mission_id_mismatch}, as the write service answers {@code MISSION_NOT_FOUND}), and a ledger that cannot be read is refused;
   * an unterminated last line is not yet written and is not served. A Mission with no own ledger has none.
   */
  private List<MissionEvent> missionLedgerRows(Resolved resolved) {
    LedgerRead read;
    try {
      read = source.readMissionLedger(resolved.ref());
    } catch (SourceFault fault) {
      throw switch (fault.kind()) {
        case VANISHED -> new MissionHistoryNotFound();
        case DIR_UNREADABLE -> refuse(DiagnosticCode.MISSION_DIR_UNREADABLE, resolved.mid8(), null);
        case PATH_REFUSED, LEDGER_UNREADABLE -> refuse(DiagnosticCode.LEDGER_UNREADABLE, resolved.mid8(), null);
      };
    }
    List<MissionEvent> rows = new ArrayList<>();
    for (LedgerLine line : read.lines()) {
      if (line.kind() instanceof LineKind.Blank) {
        continue;
      }
      switch (verdict(line, resolved.missionId())) {
        case ROW -> rows.add(((LineKind.Mission) line.kind()).event());
        case OTHER_MISSION -> {
          note(DiagnosticCode.MISSION_ID_MISMATCH, resolved.mid8());
          throw new MissionHistoryNotFound();
        }
        case NOT_A_ROW -> throw refuse(DiagnosticCode.LEDGER_UNPARSEABLE, resolved.mid8(), (int) Math.min(line.lineNumber(), Integer.MAX_VALUE));
      }
    }
    return rows;
  }

  /**
   * A complete, non-blank line of the Mission's own ledger judged by the rule both services apply to it ({@link MissionLedgerLine}): only a
   * stored Mission-level row (#436) can be a row; a flat row of an earlier release is none.
   */
  private static MissionLedgerLine.Verdict verdict(LedgerLine line, MissionId missionId) {
    return line.kind() instanceof LineKind.Mission mission && mission.event().canonical() != null
        ? MissionLedgerLine.ofDocument(mission.event().row(), missionId.value())
        : MissionLedgerLine.Verdict.NOT_A_ROW;
  }

  /** The stored row of a line {@link #verdict} found a row, as the ledger fold reads it. */
  @SuppressWarnings("unchecked")
  private static MissionLedgerLine.Stored stored(LedgerLine line) {
    MissionEvent event = ((LineKind.Mission) line.kind()).event();
    return new MissionLedgerLine.Stored(event.eventId(), (Map<String, Object>) event.row().get("row"),
        event.canonical().getBytes(java.nio.charset.StandardCharsets.UTF_8));
  }

  /**
   * The whole log of a resolved Mission for a route that serves its rows: read on every call (the cache keeps snapshots, not rows). Unlike the
   * overview, an unreadable log is refused: there are no rows to serve in its place. A vanished Mission is {@code notFound}. Its complete
   * lines only: an unterminated last line is not yet written, and one that a read under the same stamp already saw is reported with
   * {@code ledger_torn_tail} (Operator ruling of 25 December 2026).
   */
  private List<LedgerLine> wholeLedger(Resolved resolved, java.util.function.Supplier<RuntimeException> notFound) {
    try {
      // an unterminated last line is not yet written (an append may be in flight in the write service): it is not a line, so the rows
      // before it are served and it is neither served nor refused (#404); one that persists under an unchanged stamp is reported
      LedgerStamp stamp = source.stampLedger(resolved.ref());
      LedgerRead read = source.readLedger(resolved.ref(), stamp);
      if (cache.tornAgain(resolved.ref(), stamp, read.tail() == TailClassification.NON_WHITESPACE)) {
        note(DiagnosticCode.LEDGER_TORN_TAIL, resolved.mid8());
      }
      return read.lines();
    } catch (SourceFault fault) {
      throw switch (fault.kind()) {
        case VANISHED -> notFound.get();
        case DIR_UNREADABLE -> refuse(DiagnosticCode.MISSION_DIR_UNREADABLE, resolved.mid8(), null);
        case PATH_REFUSED, LEDGER_UNREADABLE -> refuse(DiagnosticCode.LEDGER_UNREADABLE, resolved.mid8(), null);
      };
    }
  }

  // ---- changes and streams ---------------------------------------------------------------------------------------------------

  @Override
  public ChangeBatch changesSince(StreamScope scope, Optional<StreamCursor> cursor) {
    switch (scope) {
      case StreamScope.All all -> {
        if (cursor.isPresent()) {
          throw new StreamRefused(StreamRefused.Kind.CURSOR_WITHOUT_MISSION);
        }
        return new ChangeBatch(List.of(), StreamCursor.start());
      }
      case StreamScope.OneMission one -> {
        Resolved resolved = locate(one.missionId());
        return changes(resolved, cursor);
      }
    }
  }

  private ChangeBatch changes(Resolved resolved, Optional<StreamCursor> cursor) {
    try {
      List<LedgerLine> whole = source.readLedgerFrom(resolved.ref(), 0).lines();
      Optional<UnreducibleLedgerException> refused = StatusReducer.refusal(whole);
      if (refused.isPresent() && refused.get().reason() == MalformedReason.EVENTS_12) {
        throw refuse(DiagnosticCode.EVENTS_12_LOG, resolved.mid8(), lineOf(refused.get().reason(), refused.get().lineNumber()));
      }
      if (cursor.isEmpty()) {
        return new ChangeBatch(List.of(), ProjectionCache.cursorOf(whole));
      }
      Resume.Result resumed = Resume.from(source, resolved.ref(), resolved.missionId(), cursor.get());
      if (resumed.unparseable()) {
        throw refuse(DiagnosticCode.LEDGER_UNPARSEABLE, resolved.mid8(), null);
      }
      return new ChangeBatch(resumed.changes(), resumed.end());
    } catch (SourceFault fault) {
      throw ledgerFault(fault, resolved.mid8());
    }
  }

  @Override
  public Subscription subscribe(StreamScope scope, Optional<StreamCursor> cursor) {
    switch (scope) {
      case StreamScope.All all -> {
        if (cursor.isPresent()) {
          throw new StreamRefused(StreamRefused.Kind.CURSOR_WITHOUT_MISSION);
        }
        return subscribeAll();
      }
      case StreamScope.OneMission one -> {
        return subscribeOne(one.missionId(), cursor);
      }
    }
  }

  /** Rows S1 and S2 of the unscoped column: a Mission that cannot be read is left out with one diagnostic; an unlistable directory refuses. */
  private Subscription subscribeAll() {
    ChangeFeed.UnscopedConnect connected = feed.connectUnscoped(list());
    connected.skipped().forEach(diagnostics);
    return connected.subscriber();
  }

  private Subscription subscribeOne(MissionId id, Optional<StreamCursor> cursor) {
    Resolved resolved = locate(id);
    boolean events12;
    try {
      events12 = events12(resolved.ref());
    } catch (SourceFault fault) {
      throw ledgerFault(fault, resolved.mid8());
    }
    if (events12) {
      throw refuse(DiagnosticCode.EVENTS_12_LOG, resolved.mid8(), null);
    }
    try {
      ChangeFeed.ScopedConnect connected = feed.connectScoped(resolved.ref(), id, cursor);
      if (connected.unparseable()) {
        note(DiagnosticCode.LEDGER_UNPARSEABLE, resolved.mid8());
      }
      return connected.subscriber();
    } catch (ChangeFeed.Skipped notWatched) {
      throw refuse(notWatched.diagnostic().code(), notWatched.diagnostic().mid8(), null);
    }
  }

  private record Resolved(MissionRef ref, MissionId missionId, String mid8) {}

  /**
   * Why the change feed does not watch a Mission, if it does not: an Events 12 log ({@link #events12}), or a Mission's own ledger holding a
   * row of another Mission (spec-kitty-events#402, Operator ruling of 26 December 2026, 4b), which every route takes for an unknown Mission.
   * A fault of the Mission's own ledger does not keep its status log from being watched.
   *
   * @throws SourceFault when the status log cannot be stamped or read
   */
  private Optional<DiagnosticCode> unwatched(MissionRef ref) {
    if (events12(ref)) {
      return Optional.of(DiagnosticCode.EVENTS_12_LOG);
    }
    MissionId id = new MissionId(ref.missionId());
    if (missionLedger(new Resolved(ref, id, id.mid8()), source.stampLedger(ref)).foreign()) {
      return Optional.of(DiagnosticCode.MISSION_ID_MISMATCH);
    }
    return Optional.empty();
  }

  /**
   * Whether the Mission's log is an Events 12 log, the one verdict the overview, the scoped connect and a new stream watch share: a
   * Mission-scoped stream of one is refused before it opens, and no stream watches one (the log is not served, not even as a feed of its
   * later rows). The verdict is the cache's when the log is unchanged since it was judged; otherwise the log is read once, judged as the
   * overview judges it ({@link StatusReducer#refusal}: a malformed line that is not an Events 12 row outranks one that is), and the verdict is
   * kept under the stamp. Any other refusal is left to the stream, which skips or ends on a malformed row as before.
   *
   * @throws SourceFault when the log cannot be stamped or read
   */
  private boolean events12(MissionRef ref) {
    LedgerStamp stamp = source.stampLedger(ref);
    Optional<Boolean> known = cache.events12(ref, stamp);
    if (known.isPresent()) {
      return known.get();
    }
    Optional<UnreducibleLedgerException> refused = StatusReducer.refusal(source.readLedger(ref, stamp).lines());
    return cache.judged(ref, stamp, refused.isPresent() && refused.get().reason() == MalformedReason.EVENTS_12);
  }

  /**
   * The Mission a per-Mission request names, by its id alone (spec-kitty-events#418): its ledger is the one the storage holds for that id.
   * The Mission's folder must be there, inside the storage directory and no link, and its ledger present and openable; the log's rows then
   * confirm whose it is (spec-kitty-events#404, "From the rows"): a row whose {@code mission_id} is another Mission's makes it an unknown
   * Mission. No {@code meta.json} is read and no other folder is looked at. The rows' Missions are kept under the log's stamp, so an
   * unchanged log is read once for it, and the Events 12 verdict is judged from the same read.
   */
  private Resolved locate(MissionId id) {
    MissionRef ref = new MissionRef(id.value());
    String mid8 = id.mid8();
    Resolved resolved = new Resolved(ref, id, mid8);
    LedgerStamp stamp;
    try {
      stamp = source.stampLedger(ref);
    } catch (SourceFault fault) {
      switch (fault.kind()) {
        case VANISHED -> throw new StreamRefused(StreamRefused.Kind.UNKNOWN_MISSION);
        case PATH_REFUSED -> {
          // a Mission folder that is a link, or that leaves the storage directory, is no Mission of this storage
          note(DiagnosticCode.PATH_REFUSED, mid8);
          throw new StreamRefused(StreamRefused.Kind.UNKNOWN_MISSION);
        }
        case DIR_UNREADABLE -> throw refuse(DiagnosticCode.MISSION_DIR_UNREADABLE, mid8, null);
        case LEDGER_UNREADABLE -> {
          requireOwnMissionLedger(resolved, null);
          throw refuse(DiagnosticCode.LEDGER_UNREADABLE, mid8, null);
        }
      }
      throw fault;
    }
    Set<String> named;
    Optional<Set<String>> known = cache.missionIds(ref, stamp);
    if (known.isPresent()) {
      named = known.get();
    } else {
      List<LedgerLine> lines;
      try {
        lines = source.readLedger(ref, stamp).lines();
      } catch (SourceFault fault) {
        if (fault.kind() == SourceFault.Kind.LEDGER_UNREADABLE) {
          requireOwnMissionLedger(resolved, stamp);
        }
        throw ledgerFault(fault, mid8);
      }
      named = cache.named(ref, stamp, lines);
      if (cache.events12(ref, stamp).isEmpty()) {
        Optional<UnreducibleLedgerException> refused = StatusReducer.refusal(lines);
        cache.judged(ref, stamp, refused.isPresent() && refused.get().reason() == MalformedReason.EVENTS_12);
      }
    }
    for (String recorded : named) {
      if (!recorded.equals(id.value())) {
        note(DiagnosticCode.MISSION_ID_MISMATCH, mid8);
        throw new StreamRefused(StreamRefused.Kind.UNKNOWN_MISSION);
      }
    }
    // the Mission's own ledger names its Mission too (Operator ruling of 26 December 2026, 4b); a fault of it is reported by its own routes
    requireOwnMissionLedger(resolved, stamp);
    return resolved;
  }

  /**
   * A row of another Mission in the Mission's own ledger makes the Mission unknown (Operator ruling of 26 December 2026, 4b). It is checked
   * before an unreadable status log is reported too, so that the Mission is unknown on every route, as the overview finds it (review of
   * #428): an unreadable status log does not turn a foreign Mission into a 500. {@code stamp} is null when it could not be taken.
   */
  private void requireOwnMissionLedger(Resolved resolved, LedgerStamp stamp) {
    if (missionLedger(resolved, stamp).foreign()) {
      note(DiagnosticCode.MISSION_ID_MISMATCH, resolved.mid8());
      throw new StreamRefused(StreamRefused.Kind.UNKNOWN_MISSION);
    }
  }

  /** The code of a log the reducer cannot read: an Events 12 log has its own. */
  private static DiagnosticCode codeOf(MalformedReason reason) {
    return reason == MalformedReason.EVENTS_12 ? DiagnosticCode.EVENTS_12_LOG : DiagnosticCode.LEDGER_UNPARSEABLE;
  }

  /** A fault of the ledger at connect time: a vanished Mission is plainly unknown, the rest is a 500 with the row's code. */
  private RuntimeException ledgerFault(SourceFault fault, String mid8) {
    return switch (fault.kind()) {
      case VANISHED -> new StreamRefused(StreamRefused.Kind.UNKNOWN_MISSION);
      case DIR_UNREADABLE -> refuse(DiagnosticCode.MISSION_DIR_UNREADABLE, mid8, null);
      case PATH_REFUSED, LEDGER_UNREADABLE -> refuse(DiagnosticCode.LEDGER_UNREADABLE, mid8, null);
    };
  }

  private List<MissionRef> list() {
    try {
      return source.listMissions();
    } catch (SourceFault fault) {
      throw refuse(DiagnosticCode.MISSION_DIR_UNREADABLE, Diagnostic.NONE, null);
    }
  }

  /**
   * One overview per listed Mission that can be read; the count and the items come from this one enumeration. The storage holds one folder
   * per Mission id, so no two items share an id. A Mission whose ledger holds a row of another Mission is left out with one
   * {@code mission_id_mismatch} diagnostic (spec-kitty-events#418).
   */
  private List<MissionOverview> listing() {
    List<MissionRef> refs = list();
    List<MissionOverview> entries = new ArrayList<>();
    for (MissionRef ref : refs) {
      overview(ref).ifPresent(entries::add);
    }
    cache.retainOnly(Set.copyOf(refs));
    return entries;
  }

  private Optional<MissionOverview> overview(MissionRef ref) {
    MissionId id = new MissionId(ref.missionId());
    try {
      return Optional.of(overviewOf(new Resolved(ref, id, id.mid8())));
    } catch (SourceFault fault) {
      return omitted(fault, id.mid8());
    } catch (Mismatch foreign) {
      return Optional.empty();
    }
  }

  /**
   * The overview of a Mission, its identity checked against the rows both its ledgers name: a row of another Mission in either makes it
   * unknown (spec-kitty-events#418 for the status log; for the Mission's own ledger, the Operator's ruling of 26 December 2026, 4b).
   */
  private MissionOverview overviewOf(Resolved resolved) {
    Stamped stamped = ledger(resolved.ref(), resolved.missionId(), resolved.mid8());
    ProjectionCache.MissionLedgerReading reading = missionLedger(resolved, stamped.stamp());
    if (reading.foreign()) {
      note(DiagnosticCode.MISSION_ID_MISMATCH, resolved.mid8());
      throw new Mismatch();
    }
    return OverviewDeriver.derive(resolved.missionId(), stamped.entry().ledger(), stamped.entry().view(), reading.state(), reading.position());
  }

  /** The overview's entry for the status log, and the stamp it was read under (null when the stamp could not be taken). */
  private record Stamped(LedgerStamp stamp, ProjectionCache.Entry entry) {}

  /**
   * What the Mission's own ledger gives (spec-kitty-events#402): whether it was read, the position its last position-moving row records,
   * projected for serving, and whether a row of it names another Mission. Kept under the Mission's stamp (which changes with either ledger),
   * so an unchanged Mission is not read again for it; nothing of the work packages is read for it. Its faults are its own: a ledger that
   * cannot be read is {@link MissionLedgerState#UNREADABLE} and one holding a line that is no row {@link MissionLedgerState#UNPARSEABLE}, each
   * with one diagnostic and no position (never a position from part of it), and neither stops the status log's members being served. A row of
   * another Mission anywhere in it outranks a line that is no row.
   */
  private ProjectionCache.MissionLedgerReading missionLedger(Resolved resolved, LedgerStamp stamp) {
    if (stamp != null) {
      Optional<ProjectionCache.MissionLedgerReading> kept = cache.missionLedger(resolved.ref(), stamp);
      if (kept.isPresent()) {
        return kept.get();
      }
    }
    List<LedgerLine> lines;
    try {
      lines = source.readMissionLedger(resolved.ref()).lines();
    } catch (SourceFault fault) {
      note(DiagnosticCode.LEDGER_UNREADABLE, resolved.mid8());
      return new ProjectionCache.MissionLedgerReading(MissionLedgerState.UNREADABLE, null, false);
    }
    List<MissionLedgerLine.Stored> rows = new ArrayList<>();
    boolean unparseable = false;
    for (LedgerLine line : lines) {
      if (line.kind() instanceof LineKind.Blank) {
        continue;
      }
      switch (verdict(line, resolved.missionId())) {
        case ROW -> rows.add(stored(line));
        case OTHER_MISSION -> {
          return kept(resolved, stamp, new ProjectionCache.MissionLedgerReading(MissionLedgerState.READ, null, true));
        }
        case NOT_A_ROW -> unparseable = true;
      }
    }
    if (unparseable) {
      note(DiagnosticCode.LEDGER_UNPARSEABLE, resolved.mid8());
      return kept(resolved, stamp, new ProjectionCache.MissionLedgerReading(MissionLedgerState.UNPARSEABLE, null, false));
    }
    return kept(resolved, stamp, new ProjectionCache.MissionLedgerReading(MissionLedgerState.READ, projectedPosition(MissionLedgerLine.held(rows).orElse(null), resolved.mid8()),
        false));
  }

  private ProjectionCache.MissionLedgerReading kept(Resolved resolved, LedgerStamp stamp, ProjectionCache.MissionLedgerReading reading) {
    return stamp == null ? reading : cache.missionLedgerRead(resolved.ref(), stamp, reading);
  }

  /** The position's text, each value served clean or as null (a value shaped like a host path, an address or a secret is not served). */
  private MissionPosition projectedPosition(MissionPosition position, String mid8) {
    if (position == null) {
      return null;
    }
    Projector projector = new Projector(leaks);
    String eventId = projector.strict(position.eventId(), "missionPosition.eventId", true, EVENT_ID);
    return new MissionPosition(position.state(), projector.strict(position.step(), "missionPosition.step", true),
        projector.strict(position.event(), "missionPosition.event", true), eventId, projector.strict(position.at(), "missionPosition.at", true));
  }

  /** The ledger of a listed Mission holds a row of another Mission: it is left out (one diagnostic is written). */
  private static final class Mismatch extends RuntimeException {
    private static final long serialVersionUID = 1L;

    Mismatch() {
      super(null, null, false, false);
    }
  }

  /** The rows that leave a Mission out (L6, L9) and the rows that refuse the whole read (L11). */
  private Optional<MissionOverview> omitted(SourceFault fault, String mid8) {
    switch (fault.kind()) {
      case VANISHED -> note(DiagnosticCode.MISSION_VANISHED, mid8);
      case PATH_REFUSED -> note(DiagnosticCode.PATH_REFUSED, mid8);
      case DIR_UNREADABLE, LEDGER_UNREADABLE -> throw refuse(DiagnosticCode.MISSION_DIR_UNREADABLE, mid8, null);
    }
    return Optional.empty();
  }

  /**
   * What the Mission's ledger gives the overview: from the cache when the stamp is unchanged, from the source otherwise (rows L1 to L4). A
   * read log is reduced and its record members projected once per stamp; an Events 12 log is judged once per stamp, and its diagnostic is
   * written once, when it is judged. An unreadable log is answered as such and never kept, so it is tried again on the next call.
   */
  private Stamped ledger(MissionRef ref, MissionId id, String mid8) {
    LedgerStamp stamp = null;
    LedgerRead read;
    try {
      stamp = source.stampLedger(ref);
      Optional<ProjectionCache.Entry> hit = cache.lookup(ref, stamp);
      if (hit.isPresent()) {
        requireOwnRows(cache.missionIds(ref, stamp).orElse(Set.of()), id, mid8);
        if (cache.tornBefore(ref, stamp)) {
          note(DiagnosticCode.LEDGER_TORN_TAIL, mid8);
        }
        return new Stamped(stamp, hit.get());
      }
      read = source.readLedger(ref, stamp);
      // the Missions its rows name, so that a scoped route on the unchanged log does not read it again (#404); they must be this one (#418)
      requireOwnRows(cache.named(ref, stamp, read.lines()), id, mid8);
      if (cache.tornAgain(ref, stamp, read.tail() == TailClassification.NON_WHITESPACE)) {
        note(DiagnosticCode.LEDGER_TORN_TAIL, mid8);
      }
    } catch (SourceFault fault) {
      // a ledger that cannot be read is served as unreadable; a Mission folder that is a link or leaves the storage is no Mission of it
      // (PATH_REFUSED, left out by the listing)
      if (fault.kind() == SourceFault.Kind.LEDGER_UNREADABLE) {
        note(DiagnosticCode.LEDGER_UNREADABLE, mid8);
        return new Stamped(null, new ProjectionCache.Entry(LedgerState.UNREADABLE, null));
      }
      throw fault;
    }
    Optional<UnreducibleLedgerException> refused = StatusReducer.refusal(read.lines());
    if (refused.isPresent()) {
      UnreducibleLedgerException malformed = refused.get();
      if (malformed.reason() == MalformedReason.EVENTS_12) {
        // the Mission is listed by its identity and says why nothing of its log is served; the listing stays whole
        diagnostics.accept(new Diagnostic(DiagnosticCode.EVENTS_12_LOG, mid8, lineOf(malformed.reason(), malformed.lineNumber())));
        return new Stamped(stamp, cache.put(ref, stamp, new ProjectionCache.Entry(LedgerState.EVENTS_12, null)));
      }
      throw refuse(DiagnosticCode.LEDGER_UNPARSEABLE, mid8, lineOf(malformed.reason(), malformed.lineNumber()));
    }
    // an unterminated last line is not yet written (an append may be in flight): the overview is of the complete lines (#404); a torn
    // tail that persists under an unchanged stamp was reported above
    StatusSnapshot snapshot = cache.reduce(read.lines());
    RecordView view = projected(OverviewDeriver.view(snapshot, ProjectionCache.cursorOf(read.lines())), mid8);
    return new Stamped(stamp, cache.put(ref, stamp, new ProjectionCache.Entry(LedgerState.READ, view)));
  }

  /** A ledger whose rows name another Mission than the folder's id is no ledger of this Mission: one diagnostic, then {@link Mismatch}. */
  private void requireOwnRows(Set<String> named, MissionId id, String mid8) {
    for (String recorded : named) {
      if (!recorded.equals(id.value())) {
        note(DiagnosticCode.MISSION_ID_MISMATCH, mid8);
        throw new Mismatch();
      }
    }
  }

  /** The 1-based line number of a bad line; none for a line that is not valid UTF-8 (Python gives a byte position, not a line). */
  private static Integer lineOf(MalformedReason reason, long lineNumber) {
    return reason == MalformedReason.NOT_UTF8 ? null : (int) Math.min(lineNumber, Integer.MAX_VALUE);
  }

  /**
   * The record members the projector serves, once per state of the log. What the record holds is strict: a state name or a definition member
   * that is not clean refuses the read (nulling one would change what the record says), and an id or a time that is not clean is served as
   * null (both are nullable). A refusal is not kept: the next call reads and refuses again.
   */
  private RecordView projected(RecordView view, String mid8) {
    Projector projector = new Projector(leaks);
    try {
      // Ledger ids are not shaped by the writer: a value that is not the contract's shape is nulled (AC-9g, nullable strict fields).
      String lastTransitionEventId = projector.strict(view.lastTransitionEventId(), "lastTransitionEventId", true, EVENT_ID);
      List<WorkPackageState> workPackages = new ArrayList<>();
      for (WorkPackageState wp : view.workPackages()) {
        workPackages.add(workPackage(projector, wp));
      }
      return new RecordView(workPackages, stateCounts(projector, view.stateCounts()), view.wpTotal(), lastTransitionEventId, view.transitionCount(), view.streamCursor());
    } catch (ProjectionError refused) {
      throw refuse(DiagnosticCode.PROJECTION_REFUSED, mid8, null);
    }
  }

  /** One work package's recorded state: the id, the state name and the definition are strict; the row's id and {@code at} are nullable. */
  private static WorkPackageState workPackage(Projector projector, WorkPackageState wp) {
    RecordProjection records = new RecordProjection(projector);
    String lastEventId = projector.strict(wp.lastEventId(), "lastEventId", true);
    return new WorkPackageState(
        records.wpId(wp.wpId()),
        records.name(wp.state(), "state"),
        records.definition(wp.definition()),
        lastEventId != null && lastEventId.length() > MAX_ID_LENGTH ? null : lastEventId,
        projector.strict(wp.lastTransitionAt(), "lastTransitionAt", true));
  }

  /** The state names are strict: a name that is not clean refuses the read, because nulling a key is not possible. */
  private static Map<String, Integer> stateCounts(Projector projector, Map<String, Integer> counts) {
    Map<String, Integer> out = new java.util.TreeMap<>(org.speckitty.missionstatus.domain.model.CodePoints::compare);
    counts.forEach((state, count) -> out.put(projector.strict(state, "stateCounts", false), count));
    return java.util.Collections.unmodifiableMap(out);
  }

  // ---- diagnostics -----------------------------------------------------------------------------------------------------------

  private void note(DiagnosticCode code, String mid8) {
    diagnostics.accept(new Diagnostic(code, mid8, null));
  }

  private MissionStatusUnavailable refuse(DiagnosticCode code, String mid8, Integer line) {
    Diagnostic diagnostic = new Diagnostic(code, mid8, line);
    diagnostics.accept(diagnostic);
    return new MissionStatusUnavailable(diagnostic);
  }
}
