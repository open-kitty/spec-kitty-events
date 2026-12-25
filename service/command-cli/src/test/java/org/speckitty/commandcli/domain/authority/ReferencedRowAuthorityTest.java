package org.speckitty.commandcli.domain.authority;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.speckitty.commandcli.domain.service.RefusalCode;
import org.speckitty.commandcli.domain.service.RefusalReason;

/**
 * The write authority as a recorder of referenced rows (spec-kitty-events#377; Operator rulings "Recorder only", 24 December 2026, and
 * "Ledger checks only", 25 December 2026): a row that carries a definition is checked for its form, its {@code at} and record continuity,
 * and nothing else. {@link LedgerAuthorityTest} holds the same checks for 12.x rows.
 */
class ReferencedRowAuthorityTest {
  private static final Map<String, Object> DEFINITION = Map.of("lifecycle_id", "research-inquiry",
      "definition_ref", "kitty-specs/044-crossroads/mission-type/", "revision", "sha256:1f0c6e0d");

  private final Authority authority = new Authority();
  private final List<LogLine> log = new ArrayList<>();
  private int sequence;

  @Test
  void aReferencedResearchInquiryJourneyIsRecordedRowByRow() {
    String[][] journey = {{null, "proposed"}, {"proposed", "investigating"}, {"investigating", "challenged"},
        {"challenged", "investigating"}, {"investigating", "accepted"}};
    for (String[] move : journey) {
      assertThat(judgeAndAppend(unit(referenced(move[0], move[1])))).as(move[0] + " -> " + move[1])
          .isInstanceOf(Judgement.Accepted.class);
    }
    WpWriteState state = WriteFold.fold(log).of("WP01");
    assertThat(state.heldState()).isEqualTo("accepted");
  }

  @Test
  void aReferencedRowThatDoesNotContinueTheHeldStateIsStale() {
    append(referenced(null, "proposed"));
    append(referenced("proposed", "investigating"));

    assertStale(referenced("proposed", "challenged"));
    assertStale(referenced(null, "proposed"));
    assertStale(referenced("accepted", "investigating"));
  }

  @Test
  void aWorkPackageWithNoStateTakesOnlyANullFromLane() {
    assertStale(referenced("proposed", "investigating"));
    assertStale(referenced("genesis", "proposed"));
    assertThat(judge(referenced(null, "proposed"))).isInstanceOf(Judgement.Accepted.class);
  }

  @Test
  void neitherForceNorAMigrationActorIsExemptFromContinuity() {
    append(referenced(null, "proposed"));
    Map<String, Object> forced = referenced("investigating", "accepted");
    forced.put("force", true);
    forced.put("reason", "operator override");
    assertStale(forced);
    Map<String, Object> seed = referenced("investigating", "accepted");
    seed.put("actor", "migration:backfill");
    assertStale(seed);
  }

  @Test
  void aReferencedRowThatWouldSortBeforeTheWorkPackagesLastRowIsStale() {
    append(referenced(null, "proposed"));
    Map<String, Object> earlier = referenced("proposed", "investigating");
    earlier.put("at", "2026-12-24T09:00:00+00:00");
    assertStale(earlier);
  }

  @Test
  void noLaneMachineGuardOrClaimGateRunsOnAReferencedRow() {
    append(referenced(null, "planned"));
    // planned -> done without evidence: illegal under the 12.x lane machine, which the service no longer runs on any row
    Map<String, Object> done = referenced("planned", "done");
    assertThat(judgeAndAppend(unit(done))).isInstanceOf(Judgement.Accepted.class);
    append(referenced("done", "in_review"));
    // a forced exit from in_review without a note: FORCE_NOTE_REQUIRED for a 12.x row
    Map<String, Object> forcedExit = referenced("in_review", "planned");
    forcedExit.put("force", true);
    assertThat(judge(forcedExit)).isInstanceOf(Judgement.Accepted.class);
  }

  @Test
  void aReferencedRowThatLostItsDuplicateGroupLeavesTheLogWritable() {
    // The package keeps the canonical minimum of a duplicate event_id, here the 12.x planned -> claimed: WP01 is claimed, with one
    // duplicate_event_id_disagrees anomaly. The referenced row left out of the fold must not reach the 12.x projections.
    String[][] lanes = {{null, "planned"}, {"planned", "claimed"}};
    for (String[] move : lanes) append(referenced(move[0], move[1]));
    Map<String, Object> loser = referenced("planned", "zzz-proposed");
    loser.put("event_id", log.getLast() instanceof LogLine.Value value ? value.row().get("event_id") : null);
    append(loser);

    WpWriteState state = WriteFold.fold(log).of("WP01");
    assertThat(state.heldState()).isEqualTo("claimed");
    assertThat(judge(referenced("claimed", "in_progress"))).isInstanceOf(Judgement.Accepted.class);
  }

  @Test
  void aReferencedRowWithoutAnAtIsMalformedAtTheEdge() {
    Map<String, Object> row = referenced(null, "proposed");
    row.remove("at");
    assertThat(StatusRowShape.transition(row, StatusRowShape.Scope.EDGE)).contains("at");
    row.put("at", 7);
    assertThat(StatusRowShape.transition(row, StatusRowShape.Scope.EDGE)).contains("at");
  }

  @Test
  void aReferencedRowsAtMustBeTheCanonicalUtcSpellingAtTheEdgeButIsReadAsText() {
    // rows are ordered by at as text: an accepted "zzz" would sort after every later well-formed row and block the work package, and a
    // Z, a lower-case t or z or another offset would sort against the +00:00 rows Core writes by its spelling, not its instant
    Map<String, Object> row = referenced(null, "proposed");
    for (String at : List.of("zzz", "9999-99-99T99:99:99Z", "2026-12-24 10:00:00+00:00", "2026-12-24T10:00:00", "2026-13-01T10:00:00+00:00",
        "2026-12-24T24:00:00+00:00", "2026-12-24T10:00:00+24:00", "2026-12-24T10:00:00Z", "2026-12-24t10:00:00+00:00",
        "2026-12-24T10:00:00z", "2026-12-24T10:00:00.123456789+05:30", "2026-12-24T10:00:00-00:00", "2026-12-24T10:00:00.+00:00")) {
      row.put("at", at);
      assertThat(StatusRowShape.transition(row, StatusRowShape.Scope.EDGE)).as(at).contains("at");
      assertThat(StatusRowShape.transition(row, StatusRowShape.Scope.READ_BACK)).as("read back: " + at).isEmpty();
    }
    for (String at : List.of("2026-12-24T10:00:00+00:00", "2026-12-24T10:00:00.123456789+00:00", "2026-12-24T10:00:00.5+00:00")) {
      row.put("at", at);
      assertThat(StatusRowShape.transition(row, StatusRowShape.Scope.EDGE)).as(at).isEmpty();
    }
  }

  @Test
  void anAtFarAheadOfTheServiceClockIsRefusedOnAWorkPackageHeldByContinuity() {
    // a row dated in the far future would sort after every later row and refuse each later write to the work package as out of order
    // the write's instant is the application's to read (the authority reads no clock), and is passed in
    Instant now = Instant.parse("2026-12-24T10:30:00Z");
    Map<String, Object> ahead = referenced(null, "proposed");
    for (String at : List.of("9999-12-31T23:59:59+00:00", "2026-12-24T10:35:00.000001+00:00", "2026-02-30T10:00:00+00:00")) {
      ahead.put("at", at);
      assertMalformedAt(authority.judge(log, List.of(unit(ahead)), false, now), at);
    }
    ahead.put("at", "2026-12-24T10:35:00+00:00");
    assertThat(authority.judge(log, List.of(unit(ahead)), false, now)).as("within the tolerance").isInstanceOf(Judgement.Accepted.class);
  }

  @Test
  void aStateSpeltLikeALaneIsNeverReadAsThatLane() {
    // StatusLane stays the closed 12.x vocabulary; an authored state named done is not the lane done (Operator decision of 24 Dec 2026)
    assertThat(judgeAndAppend(unit(referenced(null, "done")))).isInstanceOf(Judgement.Accepted.class);
    WpWriteState state = WriteFold.fold(log).of("WP01");
    assertThat(state.heldState()).isEqualTo("done");
  }

  @Test
  void aBatchOfReferencedUnitsIsJudgedAgainstEachEarlierUnit() {
    List<UnitInput> units = List.of(unit(referenced(null, "proposed")), unit(referenced("proposed", "investigating")),
        unit(referenced("proposed", "accepted")));
    Judgement judgement = authority.judge(log, units, true);
    assertThat(judgement).isInstanceOf(Judgement.Refused.class);
    Refusal refusal = ((Judgement.Refused) judgement).refusal();
    assertThat(refusal.reason()).isEqualTo(RefusalReason.STALE_FROM_LANE);
    assertThat(refusal.unitIndex()).isEqualTo(2);
  }

  private Judgement judge(Map<String, Object> row) {
    return authority.judge(log, List.of(unit(row)), false);
  }

  private Judgement judgeAndAppend(UnitInput unit) {
    Judgement judgement = authority.judge(log, List.of(unit), false);
    if (judgement instanceof Judgement.Accepted) unit.rows().forEach(this::append);
    return judgement;
  }

  private void append(Map<String, Object> row) {
    log.add(new LogLine.Value(row));
  }

  private static void assertMalformedAt(Judgement judgement, String at) {
    assertThat(judgement).as(at).isInstanceOf(Judgement.Refused.class);
    Refusal refusal = ((Judgement.Refused) judgement).refusal();
    assertThat(refusal.code()).as(at).isEqualTo(RefusalCode.REQUEST_MALFORMED);
    assertThat(refusal.reason()).as(at).isNull();
    assertThat(refusal.detail()).as(at).contains("+00:00");
  }

  private void assertStale(Map<String, Object> row) {
    assertRefused(row, RefusalReason.STALE_FROM_LANE);
  }

  private void assertRefused(Map<String, Object> row, RefusalReason reason) {
    Judgement judgement = judge(row);
    assertThat(judgement).as(row.get("from_lane") + " -> " + row.get("to_lane")).isInstanceOf(Judgement.Refused.class);
    assertThat(((Judgement.Refused) judgement).refusal().reason()).isEqualTo(reason);
  }

  private Map<String, Object> referenced(String from, String to) {
    Map<String, Object> row = unreferenced(from, to);
    row.put("definition", DEFINITION);
    return row;
  }

  @Test
  void anEvents12LogIsRefusedWholeAndNoRowIsJudgedAgainstIt() {
    Map<String, Object> events12 = unreferenced("genesis", "planned");
    events12.remove("definition");
    events12.put("wp_id", "WP02");
    append(referenced(null, "proposed"));
    append(events12);
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> judge(referenced("proposed", "investigating")))
        .isInstanceOf(Events12Log.class);
  }

  /** A row of WP01, each later than the one before. */
  private Map<String, Object> unreferenced(String from, String to) {
    sequence++;
    Map<String, Object> row = new LinkedHashMap<>(AuthorityFixtures.row(from, to));
    row.put("event_id", String.format("01JRSRCH%018d", sequence));
    row.put("at", String.format("2026-12-24T10:%02d:00+00:00", sequence));
    return row;
  }

  private static UnitInput unit(Map<String, Object> row) {
    return new UnitInput("WP01", List.of(row));
  }
}
