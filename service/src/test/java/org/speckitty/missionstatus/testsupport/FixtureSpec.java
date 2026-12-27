package org.speckitty.missionstatus.testsupport;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * The source-neutral description of a fixture: per Mission its id and the raw ledger bytes (spec-kitty-events#418: a Mission of the storage
 * is its id and its ledger, nothing else). It names no source: the in-memory factory realises it in memory and the filesystem factory as a
 * temporary storage directory, {@code <storage>/<missionId>/status.events.jsonl}.
 */
public record FixtureSpec(List<Mission> missions) {

  /**
   * One Mission. {@code name} is the test's handle of it (the in-memory source's mutations take it); {@code missionId} is the id its ledger
   * is kept under. A {@code ledger} of null is an empty ledger: a Mission the write service created with no row left is not possible, but
   * an empty ledger reads like one with no row.
   */
  public record Mission(String name, String missionId, byte[] ledger) {

    public static Mission of(String name, String missionId, String ledgerText) {
      String text = Rows.forMission(missionId, ledgerText);
      return new Mission(name, missionId, text == null ? null : text.getBytes(StandardCharsets.UTF_8));
    }

    public static Mission ofBytes(String name, String missionId, byte[] ledger) {
      return new Mission(name, missionId, ledger);
    }
  }

  public FixtureSpec {
    missions = List.copyOf(missions);
  }

  public static FixtureSpec of(Mission... missions) {
    return new FixtureSpec(List.of(missions));
  }
}
