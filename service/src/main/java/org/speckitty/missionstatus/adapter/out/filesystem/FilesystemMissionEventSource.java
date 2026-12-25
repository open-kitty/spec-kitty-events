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
import org.speckitty.missionstatus.application.query.port.out.exceptions.SourceFault;
import org.speckitty.missionstatus.domain.model.MissionMeta;

/**
 * The production {@link MissionEventSource}: a project root on disk, read through the primitives of the filesystem adapter
 * ({@link SafeFiles}, {@link Listing}) and decoded by the codec. It reads only what {@link Allowlist} lists, opens nothing for writing,
 * takes no lock, starts no process and reads no git state. Every fault crosses the port as a {@link SourceFault} that names its kind and
 * never a path.
 *
 * <p>A Mission's status log is {@code status.events.jsonl} in the Mission directory the {@link MissionRef} names, beside its
 * {@code meta.json}; nothing else decides where it is read. The service resolves nothing of Core's layout (no stored topology, no
 * coordination branch, no {@code lanes.json}, no coordination worktree): the caller names the directory (Operator ruling of 25 December
 * 2026, "The caller passes the ledger path"). The cost of a {@link #stampLedger stamp} is the directory check plus one stat and a backward
 * scan of the final physical lines (bounded by the length of the last line, not by the size of the ledger; a ledger that is one enormous
 * line is scanned whole).
 *
 * <p>The stamp handed to {@link #readLedger} is not consulted: the read is of whatever the file holds now, and the application
 * derives the cursor facts from the lines it gets (a file that changed after the stamp shows as a tail or as a new prefix).
 */
public final class FilesystemMissionEventSource implements MissionEventSource {

  private final SafeFiles files;
  private final Listing listing;
  private final FilesystemMissionEventSourceLedger ledger;

  /** The recording seam is settable so that a test can observe every access; production wiring uses {@link #FilesystemMissionEventSource(Path)}. */
  public FilesystemMissionEventSource(Path root, AllowlistAccess access) {
    this(root, access, FilesystemMissionEventSourceLedger.MAX_BYTES);
  }

  /** As above with the ledger cap given, so a test can show the over-cap row without writing 64 MiB. */
  FilesystemMissionEventSource(Path root, AllowlistAccess access, long ledgerMaxBytes) {
    Objects.requireNonNull(root, "root");
    Objects.requireNonNull(access, "access");
    this.files = new SafeFiles(root, access);
    this.listing = new Listing(files, access);
    this.ledger = new FilesystemMissionEventSourceLedger(access, ledgerMaxBytes);
  }

  /** The production source: every file operation passes straight through. */
  public FilesystemMissionEventSource(Path root) {
    this(root, AllowlistAccess.passThrough());
  }

  /**
   * The production source over a project root given as text, so that {@code config} (which may not name a file API, ArchUnit rule 7)
   * can construct it from the configured {@code mission-status.project-root}.
   */
  public static FilesystemMissionEventSource forRoot(String root) {
    return new FilesystemMissionEventSource(Path.of(root));
  }

  @Override
  public List<MissionRef> listMissions() {
    return listing.missionDirectories().stream().map(MissionRef::new).toList();
  }

  @Override
  public MissionMeta readMeta(MissionRef ref) {
    Path dir = listing.missionDir(ref.directory());
    byte[] bytes = FilesystemMissionEventSourceMeta.read(files, dir.resolve(Listing.META));
    return FilesystemMissionEventSourceMeta.decode(bytes, Listing.nameOf(ref.directory()));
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

  /** The status log in the Mission directory the reference names. */
  private Path ledgerPath(MissionRef ref) {
    return listing.missionDir(ref.directory()).resolve(FilesystemMissionEventSourceLedger.FILE);
  }
}
