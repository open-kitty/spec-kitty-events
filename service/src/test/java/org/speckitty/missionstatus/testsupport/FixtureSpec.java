package org.speckitty.missionstatus.testsupport;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * The source-neutral description of a fixture: per Mission the {@code meta.json} text, the raw ledger bytes and the optional
 * {@code lanes.json} text. It names no source: the in-memory factory realises it in memory and the filesystem factory as a temporary tree.
 */
public record FixtureSpec(List<Mission> missions) {

  /** One Mission directory. {@code ledger} is null when the ledger file is absent. */
  public record Mission(String name, byte[] metaJson, byte[] ledger, String lanesJson) {

    public static Mission of(String name, String metaJson, String ledgerText) {
      return new Mission(name, metaJson.getBytes(StandardCharsets.UTF_8), ledgerText == null ? null : ledgerText.getBytes(StandardCharsets.UTF_8), null);
    }

    public static Mission ofBytes(String name, byte[] metaJson, byte[] ledger) {
      return new Mission(name, metaJson, ledger, null);
    }
  }

  public FixtureSpec {
    missions = List.copyOf(missions);
  }

  public static FixtureSpec of(Mission... missions) {
    return new FixtureSpec(List.of(missions));
  }
}
