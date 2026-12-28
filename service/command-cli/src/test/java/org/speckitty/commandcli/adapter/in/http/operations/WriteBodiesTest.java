package org.speckitty.commandcli.adapter.in.http.operations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.speckitty.commandcli.application.write.WriteRequest;

/**
 * The body check of the work-package routes (FR-001, FR-006, FR-023, FR-026, FR-038; T019): I-JSON, then the contract's schema for the
 * route, then the path's Mission and a calendar date. Valid bodies are the contract's own examples, and so are the bodies it lists as
 * invalid ({@code x-invalid-examples}), so the service and the contract refuse the same requests.
 */
class WriteBodiesTest {
  private static final String MISSION = "01M5Z6N54A59R5FVKJRAGZNTVK";
  private final WriteBodies bodies = new WriteBodies();

  @Test
  void aTransitionAndItsClaimBecomeTwoRowsTheAnnotationTakingTheTransitionsIdentity() {
    WriteRequest request = success(bodies.parseUnit(MISSION, example("TransitionUnitRequest.claim.yaml")));

    WriteRequest.UnitRequest unit = request.units().getFirst();
    assertThat(unit.wpId()).isEqualTo("WP01");
    assertThat(unit.rows()).hasSize(2);
    Map<String, Object> transition = value(unit.rows().get(0));
    Map<String, Object> annotation = value(unit.rows().get(1));
    assertThat(annotation).containsEntry("kind", "annotation").containsEntry("mission_id", MISSION).containsEntry("wp_id", "WP01")
        .containsEntry("at", transition.get("at")).containsEntry("actor", transition.get("actor"));
    assertThat(annotation.get("delta")).isInstanceOfSatisfying(Map.class, delta -> assertThat(delta).containsKey("agent"));
    assertThat(transition).doesNotContainKey("agent");
  }

  @Test
  void aTransitionAloneIsOneRow() {
    assertThat(success(bodies.parseUnit(MISSION, example("TransitionUnitRequest.move.yaml"))).units().getFirst().rows()).hasSize(1);
  }

  @ParameterizedTest
  @ValueSource(strings = {"TransitionUnitRequest.invalid-event-id.yaml", "TransitionUnitRequest.invalid-idempotency-key.yaml",
      "TransitionUnitRequest.invalid-claim-on-transition.yaml", "TransitionUnitRequest.invalid-state-name-too-long.yaml",
      "TransitionUnitRequest.invalid-state-name-trailing-newline.yaml", "TransitionUnitRequest.invalid-mission-id-trailing-newline.yaml"})
  void theUnitsTheContractRefusesAreRefused(String example) {
    assertThat(failure(bodies.parseUnit(MISSION, example(example))).detail()).isEqualTo(WriteBodies.NOT_OF_FORM);
  }

  @ParameterizedTest
  @ValueSource(strings = {"AnnotationRow.invalid-event-id.yaml", "AnnotationRow.invalid-authority-source.yaml"})
  void theAnnotationsTheContractRefusesAreRefused(String example) {
    assertThat(failure(bodies.parseAnnotation(MISSION, example(example))).detail()).isEqualTo(WriteBodies.NOT_OF_FORM);
  }

  @ParameterizedTest
  @ValueSource(strings = {"OperationalFactRow.invalid-event-id.yaml", "OperationalFactRow.invalid-payload-type.yaml",
      "OperationalFactRow.invalid-emission-joined-event.yaml", "OperationalFactRow.invalid-emission-data.yaml",
      "OperationalFactRow.invalid-emission-without-transition-row.yaml"})
  void theFactsTheContractRefusesAreRefused(String example) {
    assertThat(failure(bodies.parseFact(MISSION, example(example))).detail()).isEqualTo(WriteBodies.NOT_OF_FORM);
  }

  @Test
  void theRowsTheContractAcceptsAreAccepted() {
    for (String example : List.of("AnnotationRow.note.yaml", "AnnotationRow.attestation.yaml")) {
      assertThat(bodies.parseAnnotation(MISSION, example(example))).as(example).isInstanceOf(WriteBodies.Parsed.Success.class);
    }
    for (String example : List.of("OperationalFactRow.landing.yaml", "OperationalFactRow.progression-outcome.yaml",
        "OperationalFactRow.emission.yaml")) {
      assertThat(bodies.parseFact(MISSION, example(example))).as(example).isInstanceOf(WriteBodies.Parsed.Success.class);
    }
    WriteRequest batch = success(bodies.parseBatch(MISSION, example("TransitionBatch.two-units.yaml")));
    assertThat(batch.units()).extracting(WriteRequest.UnitRequest::wpId).containsExactly("WP01", "WP02");
  }

  @ParameterizedTest
  @ValueSource(strings = {"{\"transition\":{}, \"transition\":{}}", "{\"x\":NaN}", "{\"x\":1e400}", "{\"x\":\"\\ud800\"}",
      "{\"x\":9007199254740992}", "[]", "", "{} {}"})
  void aBodyThatIsNoIJsonObjectIsMalformed(String body) {
    assertThat(failure(bodies.parseUnit(MISSION, bytes(body))).detail()).isEqualTo(WriteBodies.NOT_I_JSON);
  }

  @Test
  void aRowNamingAnotherMissionIsMalformed() {
    assertThat(failure(bodies.parseUnit("01J6XW9KQT7M0YB3N4R5CQZ2EX", example("TransitionUnitRequest.claim.yaml"))).detail())
        .isEqualTo(RowSubject.OTHER_MISSION);
  }

  @Test
  void anAtTheCalendarDoesNotHaveIsMalformedAndNoAtIsComparedWithTheClock() {
    String body = new String(example("TransitionUnitRequest.move.yaml"), StandardCharsets.UTF_8);

    assertThat(failure(bodies.parseUnit(MISSION, bytes(body.replace("2026-12-26T10:00:00+00:00", "2026-02-30T10:00:00+00:00")))).detail())
        .isEqualTo(WriteBodies.AT_NOT_A_DATE);
    assertThat(bodies.parseUnit(MISSION, bytes(body.replace("2026-12-26T10:00:00+00:00", "9999-12-31T23:59:59.999999999+00:00"))))
        .isInstanceOf(WriteBodies.Parsed.Success.class);
    assertThat(failure(bodies.parseUnit(MISSION, bytes(body.replace("2026-12-26T10:00:00+00:00", "2026-12-26T10:00:00Z")))).detail())
        .isEqualTo(WriteBodies.NOT_OF_FORM);
  }

  /**
   * #386 item 2 (Q-10): a StateName is 1 to 64 code points, counted as JSON Schema counts them, so a name of 64 astral characters (128
   * UTF-16 units) is accepted and one of 65 code points refused, on to_lane and on from_lane alike.
   */
  @Test
  void aStateNameIsBoundedAt64CodePoints() {
    String body = new String(example("TransitionUnitRequest.move.yaml"), StandardCharsets.UTF_8);
    String astral64 = "\uD83D\uDE00".repeat(64);
    assertThat(bodies.parseUnit(MISSION, bytes(body.replace("\"in_progress\"", "\"" + astral64 + "\"")))).isInstanceOf(WriteBodies.Parsed.Success.class);
    assertThat(bodies.parseUnit(MISSION, bytes(body.replace("\"claimed\"", "\"" + "s".repeat(64) + "\"")))).isInstanceOf(WriteBodies.Parsed.Success.class);
    assertThat(failure(bodies.parseUnit(MISSION, bytes(body.replace("\"in_progress\"", "\"" + astral64 + "s\"")))).detail())
        .isEqualTo(WriteBodies.NOT_OF_FORM);
    assertThat(failure(bodies.parseUnit(MISSION, bytes(body.replace("\"claimed\"", "\"" + "s".repeat(65) + "\"")))).detail())
        .isEqualTo(WriteBodies.NOT_OF_FORM);
  }

  @Test
  void aBatchFailureNamesItsUnit() {
    String body = new String(example("TransitionBatch.two-units.yaml"), StandardCharsets.UTF_8);
    String broken = body.replaceFirst("\"wp_id\":\"WP02\"", "\"wp_id\":\"WP02\",\"agent\":\"claude\"");
    String otherMission = body.replace("\"mission_id\":\"" + MISSION + "\",\"wp_id\":\"WP02\"",
        "\"mission_id\":\"01J6XW9KQT7M0YB3N4R5CQZ2EX\",\"wp_id\":\"WP02\"");

    assertThat(failure(bodies.parseBatch(MISSION, bytes(broken))).instance()).isEqualTo("#/units/1");
    assertThat(failure(bodies.parseBatch(MISSION, bytes(otherMission))).instance()).isEqualTo("#/units/1");
  }

  @Test
  void theIdempotencyKeyHeaderTakesOneKeyOfThePublishedForm() {
    for (String accepted : new String[] {null, "a", "retry-7f3a.2026-12-25:WP01_x", "k".repeat(128)}) {
      assertThat(bodies.idempotencyKey(accepted)).as(String.valueOf(accepted)).isEmpty();
    }
    for (String refused : new String[] {"", "k".repeat(129), "two words", "a,b", "\"quoted\"", "\u00e9"}) {
      assertThat(bodies.idempotencyKey(refused)).as(refused).isPresent();
    }
  }

  @Test
  void aPathMissionIdOutsideTheStrictGrammarIsMalformed() {
    assertThat(bodies.missionId(MISSION)).isEmpty();
    for (String bad : List.of("01m5z6n54a59r5fvkjragzntvk", MISSION + "\n", "../" + MISSION.substring(3), MISSION.substring(1))) {
      assertThat(bodies.missionId(bad)).as(bad).isPresent();
    }
  }

  @Test
  @SuppressWarnings("unchecked")
  void theTypedRequestDefendsEveryMutableContainer() {
    WriteRequest request = success(bodies.parseUnit(MISSION, example("TransitionUnitRequest.claim.yaml")));
    WriteRequest.UnitRequest unit = request.units().getFirst();
    Map<String, Object> row = value(unit.rows().getFirst());

    assertThatThrownBy(() -> request.units().add(unit)).isInstanceOf(UnsupportedOperationException.class);
    assertThatThrownBy(() -> row.put("x", "y")).isInstanceOf(UnsupportedOperationException.class);
    assertThatThrownBy(() -> ((Map<String, Object>) row.get("actor")).put("x", "y")).isInstanceOf(UnsupportedOperationException.class);
  }

  @Test
  void aRepairNamesItsContextAndOptionallyItsLedger() {
    assertThat(bodies.parseRepair(bytes("{\"context\":{\"actor\":\"claude\"}}"))).isInstanceOf(WriteBodies.ParsedRepair.Success.class);
    assertThat(bodies.parseRepair(bytes("{\"context\":{\"actor\":\"claude\"},\"ledger\":\"mission\"}")))
        .isInstanceOf(WriteBodies.ParsedRepair.Success.class);
    assertThat(bodies.parseRepair(bytes("{\"context\":{\"actor\":\"claude\"},\"ledger\":\"other\"}")))
        .isInstanceOf(WriteBodies.ParsedRepair.Failure.class);
    assertThat(bodies.parseRepair(bytes("{\"context\":{\"actor\":\"\"}}"))).isInstanceOf(WriteBodies.ParsedRepair.Failure.class);
    assertThat(bodies.parseRepair(bytes("{\"a\":1,\"a\":1}"))).isInstanceOf(WriteBodies.ParsedRepair.Failure.class);
  }

  /**
   * #386 item (b) (Q-15): every contract pattern ends with the anchor guard {@code (?![\s\S])}, not a bare {@code $}, so no engine reads
   * a value with a trailing line break as of the form: here the write service's validator refuses a state name, a Mission id, a
   * work-package id and an occurrence time with one, each accepted without it. (networknt 3 rewrites a bare {@code $} before it searches,
   * so it refused these before the guard too; Python's {@code re}, which the generated client and example_check use, did not.)
   */
  @Test
  void noPatternAcceptsATrailingLineBreak() {
    String body = new String(example("TransitionUnitRequest.move.yaml"), StandardCharsets.UTF_8);
    for (String value : List.of("\"in_progress\"", "\"" + MISSION + "\"", "\"WP01\"", "\"2026-12-26T10:00:00+00:00\"")) {
      assertThat(body).contains(value);
      String broken = value.substring(0, value.length() - 1) + "\\n\"";
      assertThat(failure(bodies.parseUnit(MISSION, bytes(body.replace(value, broken)))).detail()).as(broken)
          .isEqualTo(WriteBodies.NOT_OF_FORM);
    }
    assertThat(bodies.parseUnit(MISSION, bytes(body))).isInstanceOf(WriteBodies.Parsed.Success.class);
  }

  private static byte[] example(String name) {
    Path file = ContractSchemas.root().resolve("examples").resolve(name);
    return OperationsTest.body(file, MISSION).getBytes(StandardCharsets.UTF_8);
  }

  private static byte[] bytes(String body) {
    return body.getBytes(StandardCharsets.UTF_8);
  }

  private static WriteRequest success(WriteBodies.Parsed parsed) {
    if (parsed instanceof WriteBodies.Parsed.Success success) return success.request();
    throw new AssertionError("expected success but was " + parsed);
  }

  private static WriteBodies.Malformed failure(WriteBodies.Parsed parsed) {
    if (parsed instanceof WriteBodies.Parsed.Failure failure) return failure.malformed();
    throw new AssertionError("expected failure but was " + parsed);
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> value(WriteRequest.Row row) {
    return (Map<String, Object>) row.value();
  }
}
