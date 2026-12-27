package org.speckitty.missionstatus.application.query;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ScheduledExecutorService;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import org.speckitty.missionstatus.application.query.port.in.MissionStatusQuery;
import org.speckitty.missionstatus.application.query.port.in.Subscription;
import org.speckitty.missionstatus.application.query.port.in.dto.ChangeBatch;
import org.speckitty.missionstatus.application.query.port.in.dto.HistoryRequest;
import org.speckitty.missionstatus.application.query.port.in.dto.PageRequest;
import org.speckitty.missionstatus.application.query.port.in.dto.StreamScope;
import org.speckitty.missionstatus.application.query.port.in.exceptions.MissionHistoryNotFound;
import org.speckitty.missionstatus.application.query.port.in.exceptions.MissionStatusUnavailable;
import org.speckitty.missionstatus.application.query.port.in.exceptions.StreamRefused;
import org.speckitty.missionstatus.application.query.port.in.exceptions.WorkPackageHistoryNotFound;
import org.speckitty.missionstatus.application.query.port.out.MissionEventSource;
import org.speckitty.missionstatus.application.query.port.out.dto.LedgerRead;
import org.speckitty.missionstatus.application.query.port.out.dto.LedgerStamp;
import org.speckitty.missionstatus.application.query.port.out.dto.MissionRef;
import org.speckitty.missionstatus.application.query.port.out.exceptions.SourceFault;
import org.speckitty.missionstatus.application.query.stream.ChangeFeed;
import org.speckitty.missionstatus.application.query.stream.Resume;
import org.speckitty.missionstatus.application.query.stream.StreamSettings;
import org.speckitty.missionstatus.domain.fold.FoldedLedger;
import org.speckitty.missionstatus.domain.fold.LedgerFold;
import org.speckitty.missionstatus.domain.fold.LedgerLine;
import org.speckitty.missionstatus.domain.fold.WorkPackageProjection;
import org.speckitty.missionstatus.domain.model.Diagnostic;
import org.speckitty.missionstatus.domain.model.DiagnosticCode;
import org.speckitty.missionstatus.domain.model.MissionId;
import org.speckitty.missionstatus.domain.model.TailClassification;
import org.speckitty.missionstatus.domain.readmodel.cursor.StreamCursor;
import org.speckitty.missionstatus.domain.readmodel.overview.LedgerState;
import org.speckitty.missionstatus.domain.readmodel.overview.MissionLedgerState;
import org.speckitty.missionstatus.domain.readmodel.overview.MissionOverview;
import org.speckitty.missionstatus.domain.readmodel.overview.MissionPage;
import org.speckitty.missionstatus.domain.readmodel.paging.HistoryPage;
import org.speckitty.missionstatus.domain.readmodel.paging.Pager;

/**
 * The application service behind {@link MissionStatusQuery}. It lists the Missions whose ledgers the storage holds (spec-kitty-events#418:
 * identity from the folder's id and the ledgers' rows, never {@code meta.json}), stamps each ledger, folds it with the one fold
 * ({@code LedgerFold}, F0 to F14) once per stamp ({@link ProjectionCache}), and serves the projections and the history pages from that fold:
 * rows as stored, unredacted (FR-027), in record order. Every fault is decided here: a fault that omits a Mission from the listing, one that
 * serves its members as null, or one that refuses the read with {@link MissionStatusUnavailable} (a ledger the fold cannot read is 409
 * {@code ledger_unparseable}, F0). Each occurrence is reported once through the injected diagnostics consumer; a diagnostic never carries a
 * path, a line text or an operating-system message.
 */
public final class MissionStatusQueryService implements MissionStatusQuery {

  /** The shape of a Mission id. */
  private static final Pattern EVENT_ID = Pattern.compile("^[0-9A-HJKMNP-TV-Z]{26}$");

  /** The contract's {@code WpId}, matched whole. */
  private static final Pattern WP_ID = Pattern.compile("WP[0-9]{2,}");

  private static final int MAX_WP_ID_LENGTH = 64;

  private final MissionEventSource source;
  private final Consumer<Diagnostic> diagnostics;
  private final ProjectionCache cache;
  private final ChangeFeed feed;

  /**
   * @param source the outbound port
   * @param clock the clock the feed uses to decide when a re-list is due
   * @param diagnostics called once per occurrence of a fault
   * @param executor runs the feed's poll tick; the application creates no thread
   * @param settings poll and re-list intervals and the subscriber queue capacity
   */
  public MissionStatusQueryService(
      MissionEventSource source, Clock clock, Consumer<Diagnostic> diagnostics, ScheduledExecutorService executor, StreamSettings settings) {
    this(source, clock, diagnostics, executor, settings, new ProjectionCache());
  }

  MissionStatusQueryService(
      MissionEventSource source,
      Clock clock,
      Consumer<Diagnostic> diagnostics,
      ScheduledExecutorService executor,
      StreamSettings settings,
      ProjectionCache cache) {
    this.source = java.util.Objects.requireNonNull(source, "source");
    this.diagnostics = java.util.Objects.requireNonNull(diagnostics, "diagnostics");
    this.cache = java.util.Objects.requireNonNull(cache, "cache");
    this.feed =
        new ChangeFeed(
            source,
            java.util.Objects.requireNonNull(clock, "clock"),
            diagnostics,
            java.util.Objects.requireNonNull(executor, "executor"),
            java.util.Objects.requireNonNull(settings, "settings"),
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

  // ---- one Mission, one work package ---------------------------------------------------------------------------------------------

  /**
   * The overview of one Mission, as its item of the listing: an unknown Mission, or one whose ledger holds a row of another Mission, is not
   * found; a work-package ledger that cannot be read or holds a line the fold cannot read is served as the listing serves it.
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
   * What the record holds for one work package. Unlike the overview, a ledger that was not read is refused (there is nothing to serve in
   * its place): one holding a line the fold cannot read with 409 {@code ledger_unparseable}, one that cannot be read with 500.
   */
  @Override
  public WorkPackageProjection workPackage(String missionId, String wpId) {
    requireWorkPackageIds(missionId, wpId);
    return readFold(missionId, WorkPackageHistoryNotFound::new).workPackage(wpId).orElseThrow(WorkPackageHistoryNotFound::new);
  }

  /**
   * A page of work-package history (FR-021), served from the fold of a fresh read of the ledger (its items are the ledger's lines as
   * stored, in record order); the overview's checks (404, 409, 500) come from the cached fold first.
   */
  @Override
  public HistoryPage workPackageHistory(String missionId, String wpId, HistoryRequest request) {
    if (wpId != null) {
      requireWorkPackageIds(missionId, wpId);
    } else if (missionId == null || !EVENT_ID.matcher(missionId).matches()) {
      throw new WorkPackageHistoryNotFound();
    }
    FoldedLedger fold = readFold(missionId, WorkPackageHistoryNotFound::new);
    if (wpId != null && fold.workPackage(wpId).isEmpty()) {
      throw new WorkPackageHistoryNotFound();
    }
    FoldedLedger history = historyFold(missionId);
    Set<String> wanted = wpId != null ? Set.of(wpId) : Set.copyOf(request.filter());
    return HistoryPage.of(history.items(), item -> wanted.isEmpty() || wanted.contains((String) item.row().get("wp_id")), false,
        request.after(), request.limit(), history.lastSeq(), history.anomalies());
  }

  /**
   * The fold of a fresh read of the work-package ledger, with its history items (the cache keeps the projections only, so a cached
   * ledger does not hold every stored row). A ledger that changed since the overview was read is served as it is now: one that became
   * unparseable is refused 409, one that cannot be read 500, one that vanished is not found.
   */
  private FoldedLedger historyFold(String missionId) {
    MissionId id = new MissionId(missionId);
    MissionRef ref = new MissionRef(missionId);
    List<LedgerLine> lines;
    try {
      lines = source.readLedger(ref, source.stampLedger(ref)).lines();
    } catch (SourceFault fault) {
      if (fault.kind() == SourceFault.Kind.LEDGER_UNREADABLE) {
        throw refuse(DiagnosticCode.LEDGER_UNREADABLE, id.mid8(), null);
      }
      throw new WorkPackageHistoryNotFound();
    }
    return switch (LedgerFold.workPackages(lines.stream().map(LedgerLine::line).toList())) {
      case LedgerFold.Read folded -> folded.ledger();
      case LedgerFold.Unparseable unparseable ->
          throw refuse(DiagnosticCode.LEDGER_UNPARSEABLE, id.mid8(), (int) Math.min(unparseable.seq(), Integer.MAX_VALUE));
      case LedgerFold.MissionRead impossible -> throw new IllegalStateException("a work-package ledger folds as one");
      case LedgerFold.OtherMission impossible -> throw new IllegalStateException("a work-package ledger folds as one");
    };
  }

  /**
   * A page of the Mission's own ledger (FR-022): the ledger is read and folded by the rule the write service reads it by
   * ({@code LedgerFold.mission}); a line of it the fold cannot read refuses the read (409 {@code ledger_unparseable}, as the write service
   * refuses to append to it), and a ledger that cannot be read refuses it (500). A Mission with no own ledger has an empty one.
   */
  @Override
  public HistoryPage missionHistory(String missionId, HistoryRequest request) {
    if (missionId == null || !EVENT_ID.matcher(missionId).matches()) {
      throw new MissionHistoryNotFound();
    }
    MissionOverview overview = mission(missionId);
    ProjectionCache.MissionLedgerReading reading = missionLedgerOf(overview);
    switch (reading.state()) {
      case UNREADABLE -> throw refuse(DiagnosticCode.LEDGER_UNREADABLE, overview.mid8(), null);
      case UNPARSEABLE -> throw refuse(DiagnosticCode.LEDGER_UNPARSEABLE, overview.mid8(), null);
      case READ -> { }
    }
    LedgerFold.MissionLedger ledger = missionHistoryFold(overview);
    Set<String> wanted = Set.copyOf(request.filter());
    return HistoryPage.of(ledger.items(), item -> wanted.isEmpty() || wanted.contains((String) item.row().get("event_type")),
        request.descending(), request.after(), request.limit(), ledger.lastSeq(), ledger.anomalies());
  }

  /** The fold of a fresh read of the Mission's own ledger, with its history items (see {@link #historyFold}). */
  private LedgerFold.MissionLedger missionHistoryFold(MissionOverview overview) {
    List<LedgerLine> lines;
    try {
      lines = source.readMissionLedger(new MissionRef(overview.missionId().value())).lines();
    } catch (SourceFault fault) {
      throw refuse(DiagnosticCode.LEDGER_UNREADABLE, overview.mid8(), null);
    }
    return switch (LedgerFold.mission(lines.stream().map(LedgerLine::line).toList(), overview.missionId().value())) {
      case LedgerFold.MissionRead read -> read.ledger();
      case LedgerFold.OtherMission other -> throw new MissionHistoryNotFound();
      case LedgerFold.Unparseable unparseable -> throw refuse(DiagnosticCode.LEDGER_UNPARSEABLE, overview.mid8(), null);
      case LedgerFold.Read impossible -> throw new IllegalStateException("a Mission ledger folds as a Mission ledger");
    };
  }

  /** The reading of the Mission's own ledger the overview was derived from: the cache holds it under the Mission's stamp. */
  private ProjectionCache.MissionLedgerReading missionLedgerOf(MissionOverview overview) {
    Resolved resolved = new Resolved(new MissionRef(overview.missionId().value()), overview.missionId(), overview.mid8());
    LedgerStamp stamp;
    try {
      stamp = source.stampLedger(resolved.ref());
    } catch (SourceFault fault) {
      stamp = null;
    }
    return missionLedger(resolved, stamp);
  }

  private static void requireWorkPackageIds(String missionId, String wpId) {
    if (missionId == null || !EVENT_ID.matcher(missionId).matches() || wpId == null || wpId.length() > MAX_WP_ID_LENGTH
        || !WP_ID.matcher(wpId).matches()) {
      throw new WorkPackageHistoryNotFound();
    }
  }

  /** The fold of the Mission's work-package ledger, or the refusal of a ledger that was not read: 409 for unparseable, 500 for unreadable. */
  private FoldedLedger readFold(String missionId, java.util.function.Supplier<RuntimeException> notFound) {
    MissionOverview overview;
    try {
      overview = mission(missionId);
    } catch (MissionHistoryNotFound unknown) {
      throw notFound.get();
    }
    return switch (overview.ledger()) {
      // the read that found the line wrote its diagnostic, with the line (F0); the refusal adds none
      case UNPARSEABLE -> throw new MissionStatusUnavailable(new Diagnostic(DiagnosticCode.LEDGER_UNPARSEABLE, overview.mid8(), null));
      case UNREADABLE -> throw refuse(DiagnosticCode.LEDGER_UNREADABLE, overview.mid8(), null);
      case READ -> overview.ledgerFold();
    };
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
   * Why the change feed does not watch a Mission, if it does not: its own ledger holds a row of another Mission (spec-kitty-events#402,
   * Operator ruling of 26 December 2026, 4b), which every route takes for an unknown Mission. A fault of the Mission's own ledger does not
   * keep its work-package ledger from being watched.
   *
   * @throws SourceFault when the work-package ledger cannot be stamped
   */
  private Optional<DiagnosticCode> unwatched(MissionRef ref) {
    MissionId id = new MissionId(ref.missionId());
    if (missionLedger(new Resolved(ref, id, id.mid8()), source.stampLedger(ref)).foreign()) {
      return Optional.of(DiagnosticCode.MISSION_ID_MISMATCH);
    }
    return Optional.empty();
  }

  /**
   * The Mission a per-Mission request names, by its id alone (spec-kitty-events#418): its ledger is the one the storage holds for that id.
   * The Mission's folder must be there, inside the storage directory and no link, and its ledger present and openable; the log's rows then
   * confirm whose it is (spec-kitty-events#404, "From the rows"): a row whose {@code mission_id} is another Mission's makes it an unknown
   * Mission. No {@code meta.json} is read and no other folder is looked at. The rows' Missions are kept under the log's stamp, so an
   * unchanged log is read once for it.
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
    boolean ownRead = reading.state() == MissionLedgerState.READ;
    return new MissionOverview(resolved.missionId(), stamped.entry().ledger(), stamped.entry().fold(), stamped.entry().cursor(), reading.state(),
        ownRead ? reading.ledger().position() : null, ownRead ? reading.ledger().conflicts() : null);
  }

  /** The overview's entry for the status log, and the stamp it was read under (null when the stamp could not be taken). */
  private record Stamped(LedgerStamp stamp, ProjectionCache.Entry entry) {}

  /**
   * What the Mission's own ledger gives (spec-kitty-events#402), folded by the one fold ({@code LedgerFold.mission}): whether it was read,
   * its fold (items, position, conflicting identities), and whether a row of it names another Mission. Kept under the Mission's stamp (which
   * changes with either ledger), so an unchanged Mission is not read again for it. Its faults are its own: a ledger that cannot be read is
   * {@link MissionLedgerState#UNREADABLE} and one holding a line the fold cannot read {@link MissionLedgerState#UNPARSEABLE}, each with one
   * diagnostic and no position, and neither stops the work-package ledger's members being served. A row of another Mission anywhere in it
   * outranks a line the fold cannot read.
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
    return switch (LedgerFold.mission(lines.stream().map(LedgerLine::line).toList(), resolved.missionId().value())) {
      case LedgerFold.OtherMission other -> kept(resolved, stamp, new ProjectionCache.MissionLedgerReading(MissionLedgerState.READ, null, true));
      case LedgerFold.Unparseable unparseable -> {
        note(DiagnosticCode.LEDGER_UNPARSEABLE, resolved.mid8());
        yield kept(resolved, stamp, new ProjectionCache.MissionLedgerReading(MissionLedgerState.UNPARSEABLE, null, false));
      }
      case LedgerFold.MissionRead read -> kept(resolved, stamp, new ProjectionCache.MissionLedgerReading(MissionLedgerState.READ, read.ledger().withoutItems(), false));
      case LedgerFold.Read impossible -> throw new IllegalStateException("a Mission ledger folds as a Mission ledger");
    };
  }

  private ProjectionCache.MissionLedgerReading kept(Resolved resolved, LedgerStamp stamp, ProjectionCache.MissionLedgerReading reading) {
    return stamp == null ? reading : cache.missionLedgerRead(resolved.ref(), stamp, reading);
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
   * What the Mission's work-package ledger gives the overview: from the cache when the stamp is unchanged, from the source otherwise (rows L1
   * to L4). The ledger is folded once per stamp; one holding a line the fold cannot read is judged once per stamp, and its diagnostic is
   * written once, when it is judged. An unreadable ledger is answered as such and never kept, so it is tried again on the next call.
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
        return new Stamped(null, new ProjectionCache.Entry(LedgerState.UNREADABLE, null, null));
      }
      throw fault;
    }
    // an unterminated last line is not yet written (an append may be in flight): the fold is of the terminated lines (#404); a torn tail
    // that persists under an unchanged stamp was reported above
    return switch (cache.fold(read.lines())) {
      case LedgerFold.Read folded ->
          new Stamped(stamp, cache.put(ref, stamp, new ProjectionCache.Entry(LedgerState.READ, folded.ledger().withoutItems(), ProjectionCache.cursorOf(read.lines()))));
      case LedgerFold.Unparseable unparseable -> {
        // the Mission is listed by its identity and says why nothing of its ledger is served; the listing stays whole (F0)
        diagnostics.accept(new Diagnostic(DiagnosticCode.LEDGER_UNPARSEABLE, mid8, (int) Math.min(unparseable.seq(), Integer.MAX_VALUE)));
        yield new Stamped(stamp, cache.put(ref, stamp, new ProjectionCache.Entry(LedgerState.UNPARSEABLE, null, null)));
      }
      case LedgerFold.MissionRead impossible -> throw new IllegalStateException("a work-package ledger folds as one");
      case LedgerFold.OtherMission impossible -> throw new IllegalStateException("a work-package ledger folds as one");
    };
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
