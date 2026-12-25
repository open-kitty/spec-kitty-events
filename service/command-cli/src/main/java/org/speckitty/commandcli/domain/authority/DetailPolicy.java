package org.speckitty.commandcli.domain.authority;

import org.speckitty.commandcli.domain.service.RefusalReason;

/** FR-025: a refusal never echoes a request value. The ledger's refusal messages are fixed text, so the client detail is the message. */
public final class DetailPolicy {
  private DetailPolicy() {}

  public static String detail(RefusalReason reason, String message) {
    return message;
  }
}
