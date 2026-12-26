package org.speckitty.commandcli.application.write;

import java.util.List;
import org.speckitty.commandcli.domain.service.RefusalCode;
import org.speckitty.commandcli.domain.service.RefusalReason;

/** The result of one complete write transaction; no session remains open when this is returned. */
public sealed interface WriteOutcome permits WriteOutcome.Acked, WriteOutcome.Refused {
  /**
   * The acknowledgement: each unit's ids. {@code appendedLines} is how many lines this request appended (0 for a retry of a complete write);
   * it is not answered (FR-037: the first answer, a completing answer and a replay are byte-identical), and tells the service whether the
   * ledger must be synced as it stands before it answers.
   */
  record Acked(List<UnitAck> units, boolean batch, int appendedLines) implements WriteOutcome {
    public Acked {
      units = List.copyOf(units);
    }
  }

  record UnitAck(List<String> eventIds) {
    public UnitAck {
      eventIds = List.copyOf(eventIds);
    }
  }

  record Refused(RefusalCode code, RefusalReason reason, String detail, Integer unitIndex) implements WriteOutcome {}
}
