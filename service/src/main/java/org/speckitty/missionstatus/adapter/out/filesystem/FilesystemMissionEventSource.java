package org.speckitty.missionstatus.adapter.out.filesystem;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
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
 * it; nothing else decides where it is read, and nothing of Core's layout is read ({@code kitty-specs/}, {@code meta.json}, a checkout).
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

  @Override
  public LedgerStamp stampLedger(MissionRef ref) {
    return ledger.stamp(ledgerPath(ref));
  }

  @Override
  public LedgerEnd ledgerEnd(MissionRef ref) {
    return ledger.end(ledgerPath(ref));
  }

  @Override
  public LedgerRead readLedger(MissionRef ref, LedgerStamp stamp) {
    return ledger.read(ledgerPath(ref));
  }

  @Override
  public LedgerWindow readLedgerFrom(MissionRef ref, long offset) {
    return ledger.window(ledgerPath(ref), offset);
  }

  /** The status log in the folder of the Mission the reference names. */
  private Path ledgerPath(MissionRef ref) {
    return listing.missionDir(ref.missionId()).resolve(FilesystemMissionEventSourceLedger.FILE);
  }
}
