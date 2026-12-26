package org.speckitty.missionstatus.application.query.port.out;

import java.util.List;
import org.speckitty.missionstatus.application.query.port.out.dto.LedgerEnd;
import org.speckitty.missionstatus.application.query.port.out.dto.LedgerRead;
import org.speckitty.missionstatus.application.query.port.out.dto.LedgerStamp;
import org.speckitty.missionstatus.application.query.port.out.dto.LedgerWindow;
import org.speckitty.missionstatus.application.query.port.out.dto.MissionRef;
import org.speckitty.missionstatus.application.query.port.out.exceptions.SourceFault;

/**
 * The outbound seam: everything the application cannot compute. Where a Mission's ledger is stored (the storage the service is configured
 * with, addressed by the Mission's id), path resolution, symbolic-link and containment checks, listing and
 * operating-system faults stay behind it; so does the decoding of ledger lines. A fault is a {@link SourceFault}, never an
 * {@code IOException}.
 */
public interface MissionEventSource {

  /**
   * Every Mission whose ledger the configured storage holds (spec-kitty-events#418): each folder named by a Mission id that holds a status
   * ledger or the Mission's own ledger of Mission-level rows (spec-kitty-events#402), sorted by the source in id order. No {@code meta.json}
   * is read and no {@code kitty-specs/} is listed. A Mission that holds only its own ledger has a status log with no row: the operations
   * below read it as empty, and its stamp changes when either ledger does.
   */
  List<MissionRef> listMissions();

  /** A cheap identity of the ledger (a stat and a bounded read of the last line); an absent ledger has a stamp too. */
  LedgerStamp stampLedger(MissionRef ref);

  /**
   * The ledger's end position now (its terminated length, the digest of the last terminated line and the stamp), read from the end
   * without materialising the ledger's history. An absent ledger ends at offset 0 with the digest of nothing.
   */
  LedgerEnd ledgerEnd(MissionRef ref);

  /** The whole ledger, decoded. Called only on a cache miss, with the stamp that missed. */
  LedgerRead readLedger(MissionRef ref, LedgerStamp stamp);

  /** The ledger from a byte offset on. */
  LedgerWindow readLedgerFrom(MissionRef ref, long offset);

  /**
   * The Mission's own ledger of Mission-level rows (spec-kitty-events#402), whole and decoded, with what follows its last newline; empty
   * when the Mission has none. A source without Mission ledgers keeps this default.
   */
  default LedgerRead readMissionLedger(MissionRef ref) {
    return new LedgerRead(java.util.List.of(), org.speckitty.missionstatus.domain.model.TailClassification.NONE);
  }
}
