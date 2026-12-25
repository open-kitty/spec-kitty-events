package org.speckitty.missionstatus.architecture.fixture.statuslog;

import java.nio.file.Path;
import org.speckitty.missionstatus.adapter.out.ledger.LedgerLock;

/** Conforms: status-log mechanics may use themselves, ledger locks and the JDK. */
public final class ConformingAppender {

  private ConformingAppender() {}

  public static Path lockFile(Path ledger, LedgerLock lock) {
    return ledger.resolveSibling(ledger.getFileName() + ".lock");
  }
}
