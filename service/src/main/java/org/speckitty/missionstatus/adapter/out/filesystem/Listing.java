package org.speckitty.missionstatus.adapter.out.filesystem;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.speckitty.missionstatus.adapter.out.statuslog.LedgerLayout;
import org.speckitty.missionstatus.application.query.port.out.exceptions.SourceFault;
import org.speckitty.missionstatus.application.query.port.out.exceptions.SourceFault.Kind;
import org.speckitty.missionstatus.domain.model.CodePoints;

/**
 * The Missions of the configured storage directory, the ones the listing and the unscoped stream follow (spec-kitty-events#418, Operator
 * ruling of 25 December 2026, "The service's own storage"), sorted by id and never by the order the file system gives them (NFR-005). An
 * entry is a Mission when its name is a Mission id ({@link LedgerLayout#isMissionId}) and it holds a status ledger
 * ({@code <id>/status.events.jsonl} exists, whatever it is: a ledger that is a link is listed, so that its refusal is reported). Any other
 * entry is not a Mission and nothing says so. No {@code meta.json} is read and no {@code kitty-specs/} is listed.
 *
 * <p>Faults: an unlistable storage directory is {@code DIR_UNREADABLE} (the whole read is refused); an absent one lists nothing; a Mission
 * folder that cannot be searched is listed, so that its read reports it unreadable (#384); one that is gone by the time it is read is
 * {@code VANISHED}; one that is a link or leaves the storage directory is {@code PATH_REFUSED}.
 */
public final class Listing {

  private final SafeFiles files;
  private final AllowlistAccess access;

  /** @param files rooted at the storage directory */
  public Listing(SafeFiles files, AllowlistAccess access) {
    this.files = files;
    this.access = access;
  }

  /** The ids of the Missions whose ledger the storage holds, in code point order. An absent storage directory lists nothing. */
  public List<String> missionIds() {
    Path storage = files.root();
    Optional<BasicFileAttributes> attributes = files.statFollow(storage);
    if (attributes.isEmpty() || !attributes.get().isDirectory()) {
      return List.of();
    }
    List<String> entries;
    try {
      entries = access.listNames(storage);
    } catch (IOException failure) {
      throw new SourceFault(Kind.DIR_UNREADABLE);
    }
    List<String> missions = new ArrayList<>();
    for (String entry : entries) {
      if (LedgerLayout.isMissionId(entry) && holdsALedger(storage, entry)) {
        missions.add(entry);
      }
    }
    missions.sort(CodePoints::compare);
    return missions;
  }

  /**
   * Whether the folder named by a Mission id holds either of its ledgers: a Mission without work packages has only its own (#402). A folder
   * the service cannot search (the stat of a ledger fails with anything but "nothing there", {@code EACCES} for one) counts as a Mission: it
   * is listed, the read of it then fails, and the listing reports it unreadable and serves the others (#384, Q-19).
   */
  private boolean holdsALedger(Path storage, String entry) {
    try {
      return files.statNoFollow(LedgerLayout.statusLedger(storage, entry)).isPresent()
          || files.statNoFollow(LedgerLayout.missionLedger(storage, entry)).isPresent();
    } catch (SourceFault unsearchable) {
      return true;
    }
  }

  /**
   * A Mission's folder, by its id: the id must be a Mission id, and the folder must still be there, be no link, and be inside the storage
   * directory.
   */
  public Path missionDir(String missionId) {
    if (!LedgerLayout.isMissionId(missionId)) {
      throw new SourceFault(Kind.PATH_REFUSED);
    }
    return files.requireContainedDir(LedgerLayout.missionFolder(files.root(), missionId));
  }
}
