package org.speckitty.missionstatus.adapter.out.filesystem;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import org.speckitty.missionstatus.adapter.out.statuslog.LedgerLayout;
import org.speckitty.missionstatus.application.query.port.out.exceptions.SourceFault;
import org.speckitty.missionstatus.application.query.port.out.exceptions.SourceFault.Kind;
import org.speckitty.missionstatus.domain.model.TailClassification;
import org.speckitty.missionstatus.domain.readmodel.cursor.StreamCursor;
import org.speckitty.missionstatus.application.query.port.out.dto.LedgerEnd;
import org.speckitty.missionstatus.application.query.port.out.dto.LedgerRead;
import org.speckitty.missionstatus.application.query.port.out.dto.LedgerStamp;
import org.speckitty.missionstatus.application.query.port.out.dto.LedgerWindow;
import org.speckitty.missionstatus.application.query.port.out.MissionEventSource;
import org.speckitty.missionstatus.application.query.port.out.dto.MissionRef;

/**
 * The production {@link MissionEventSource}: the configured storage directory on disk (spec-kitty-events#418), read through the primitives
 * of the filesystem adapter ({@link SafeFiles}, {@link Listing}) and decoded by the codec. It reads only what {@link Allowlist} lists,
 * opens nothing for writing, takes no lock, starts no process and reads no git state. Every fault crosses the port as a
 * {@link SourceFault} that names its kind and never a path.
 *
 * <p>A Mission's status log is {@code <storage>/<missionId>/status.events.jsonl} ({@code LedgerLayout}), the place the write service keeps
 * it, and its own ledger of Mission-level rows {@code <storage>/<missionId>/mission.events.jsonl} beside it (spec-kitty-events#402): a
 * Mission is a folder that holds either, one without work packages having only the second, and its status log then reads as empty; nothing else decides where it is read, and nothing of Core's layout is read ({@code kitty-specs/}, {@code meta.json}, a checkout).
 * The cost of a {@link #stampLedger stamp} is the folder check plus one stat and a backward scan of the final physical lines (bounded by
 * the length of the last line, not by the size of the ledger; a ledger that is one enormous line is scanned whole).
 *
 * <p>The stamp handed to {@link #readLedger} is not consulted: the read is of whatever the file holds now, and the application
 * derives the cursor facts from the lines it gets (a file that changed after the stamp shows as a tail or as a new prefix).
 */
public final class FilesystemMissionEventSource implements MissionEventSource {

  private final SafeFiles files;
  private final Listing listing;
  private final FilesystemMissionEventSourceLedger ledger;

  /**
   * The recording seam is settable so that a test can observe every access; production wiring uses
   * {@link #FilesystemMissionEventSource(Path)}.
   *
   * @param storage the storage directory: the containment bound of every read
   */
  public FilesystemMissionEventSource(Path storage, AllowlistAccess access) {
    this(storage, access, FilesystemMissionEventSourceLedger.MAX_BYTES);
  }

  /** As above with the ledger cap given, so a test can show the over-cap row without writing 64 MiB. */
  FilesystemMissionEventSource(Path storage, AllowlistAccess access, long ledgerMaxBytes) {
    Objects.requireNonNull(storage, "storage");
    Objects.requireNonNull(access, "access");
    this.files = new SafeFiles(storage, access);
    this.listing = new Listing(files, access);
    this.ledger = new FilesystemMissionEventSourceLedger(access, ledgerMaxBytes);
  }

  /** The production source over a storage directory: every file operation passes straight through. */
  public FilesystemMissionEventSource(Path storage) {
    this(storage, AllowlistAccess.passThrough());
  }

  /**
   * The production source over the storage directory given as text, so that {@code config} (which may not name a file API, ArchUnit rule 7)
   * can construct it from the configured {@code mission-status.storage-dir}, or from {@code mission-status.project-root} when none is
   * configured ({@code <project root>/kitty-events}).
   */
  public static FilesystemMissionEventSource forStorage(String projectRoot, String storageDir) {
    return new FilesystemMissionEventSource(ProjectRootCheck.storage(projectRoot, storageDir));
  }

  @Override
  public List<MissionRef> listMissions() {
    return listing.missionIds().stream().map(MissionRef::new).toList();
  }

  /**
   * The stamp of the Mission: its status log's and its own ledger's (spec-kitty-events#402), so it changes when either changes. A fault of
   * the Mission's own ledger (a link, no regular file, a file that cannot be read or is over the cap) does not fail the stamp: it is a part of
   * it, so the status log's routes stay served and the Mission ledger's own routes report the fault when they read it.
   */
  @Override
  public LedgerStamp stampLedger(MissionRef ref) {
    return ledgerEnd(ref).stamp();
  }

  @Override
  public LedgerEnd ledgerEnd(MissionRef ref) {
    Path folder = listing.missionDir(ref.missionId());
    Object own = missionLedgerPart(folder);
    Optional<LedgerEnd> status = optional(() -> ledger.end(folder.resolve(FilesystemMissionEventSourceLedger.FILE)));
    if (status.isEmpty() && ABSENT.equals(own)) {
      throw new SourceFault(Kind.VANISHED);
    }
    // the status log's parts first, then the Mission ledger's: one flat identity that changes when either ledger does
    List<Object> parts = new java.util.ArrayList<>(status.map(end -> end.stamp().parts()).orElse(List.of(ABSENT)));
    parts.add(own);
    LedgerStamp stamp = new LedgerStamp(parts);
    return status.map(end -> new LedgerEnd(end.offset(), end.invariant(), stamp)).orElseGet(() -> new LedgerEnd(0, EMPTY.invariant(), stamp));
  }

  @Override
  public LedgerRead readLedger(MissionRef ref, LedgerStamp stamp) {
    Path folder = listing.missionDir(ref.missionId());
    return readOrEmpty(folder, () -> ledger.read(folder.resolve(FilesystemMissionEventSourceLedger.FILE)),
        () -> new LedgerRead(List.of(), TailClassification.NONE));
  }

  @Override
  public LedgerWindow readLedgerFrom(MissionRef ref, long offset) {
    Path folder = listing.missionDir(ref.missionId());
    return readOrEmpty(folder, () -> ledger.window(folder.resolve(FilesystemMissionEventSourceLedger.FILE), offset),
        () -> new LedgerWindow(0, offset == 0, EMPTY.invariant(), List.of(), TailClassification.NONE));
  }

  /** The Mission's own ledger (spec-kitty-events#402), read whole; empty when the Mission has none, its fault when it cannot be read. */
  @Override
  public LedgerRead readMissionLedger(MissionRef ref) {
    Path folder = listing.missionDir(ref.missionId());
    return optional(() -> ledger.read(folder.resolve(LedgerLayout.MISSION_LEDGER))).orElseGet(() -> new LedgerRead(List.of(),
        TailClassification.NONE));
  }

  /**
   * The Mission ledger's part of the stamp: its own stamp as one value, {@link #ABSENT} when there is none, or {@code unreadable:<kind>} when
   * it is there and cannot be stamped. A fault of the Mission's folder itself is not the Mission ledger's and is passed on.
   */
  private Object missionLedgerPart(Path folder) {
    try {
      return optional(() -> ledger.end(folder.resolve(LedgerLayout.MISSION_LEDGER))).<Object>map(end -> end.stamp().parts()).orElse(ABSENT);
    } catch (SourceFault fault) {
      return UNREADABLE + fault.kind().name();
    }
  }

  /**
   * The status log's read, or {@code empty} for a Mission that holds only its own ledger (readable or not: it is there); a Mission with
   * neither has vanished.
   */
  private <T> T readOrEmpty(Path folder, Supplier<T> read, Supplier<T> empty) {
    Optional<T> value = optional(read);
    if (value.isPresent()) {
      return value.get();
    }
    if (ABSENT.equals(missionLedgerPart(folder))) {
      throw new SourceFault(Kind.VANISHED);
    }
    return empty.get();
  }

  /** The value, or empty when the file it reads is absent ({@link Kind#VANISHED}); every other fault is passed on. */
  private static <T> Optional<T> optional(Supplier<T> read) {
    try {
      return Optional.of(read.get());
    } catch (SourceFault fault) {
      if (fault.kind() == Kind.VANISHED) {
        return Optional.empty();
      }
      throw fault;
    }
  }

  /** The stamp part of a Mission ledger that is there and cannot be stamped, before the fault's kind. */
  private static final String UNREADABLE = "unreadable:";

  /** The stamp part of a ledger the Mission does not hold. */
  private static final String ABSENT = "absent";

  private static final StreamCursor EMPTY = StreamCursor.start();
}
