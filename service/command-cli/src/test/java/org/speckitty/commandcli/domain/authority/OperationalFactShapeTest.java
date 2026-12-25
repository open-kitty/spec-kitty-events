package org.speckitty.commandcli.domain.authority;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.speckitty.missionstatus.adapter.out.filesystem.codec.StatusRowDecoder;

/**
 * The structure of an operational fact as the package's {@code OperationalFactRow} states it (spec-kitty-events#379). The accepted rows are
 * the four fact types of the package's golden {@code status_diary_referenced_operational_facts.jsonl}; each refused row breaks one member's
 * rule, and the refusal names that member, never its value. Record consistency is not judged. The check is the producer's gate, strict as
 * the package's models; what a reader reads of a later producer's fact is {@link OperationalFactShape#readable}.
 */
class OperationalFactShapeTest {
  private static final String DEFINITION = "\"definition\":{\"definition_ref\":\"kitty-specs/044-crossroads/mission-type/\","
      + "\"lifecycle_id\":\"research-inquiry\",\"revision\":\"sha256:1f0c\"}";
  private static final String COMMON = "\"actor\":\"claude\",\"at\":\"2026-12-24T10:01:01+00:00\",\"event_id\":\"01JQPFT0000000000000000F01\","
      + "\"kind\":\"operational_fact\",\"mission_id\":\"01J0000000000000000000MSN4\",\"mission_slug\":\"044-operational-facts\",\"wp_id\":\"WP01\"";
  static final String PROGRESSION = "{" + COMMON + "," + DEFINITION + ",\"fact_type\":\"progression_outcome\",\"payload\":{\"from_state\":null,"
      + "\"guard_outcomes\":[{\"blocking\":true,\"findings\":[{\"message\":\"no source cited\",\"path\":\"research.md\",\"severity\":\"error\"}],"
      + "\"guard\":\"evidence-cited\",\"result\":\"fail\"}],\"lane_event_id\":null,\"occurrence\":\"requested\",\"reason\":\"blocking guard failed\","
      + "\"result\":\"refused\",\"transition\":{\"event\":\"accept\",\"to\":\"accepted\"}}}";
  static final String ADMISSION = "{" + COMMON + ",\"fact_type\":\"admission\",\"payload\":{\"basis\":{\"kind\":\"review\",\"ref\":\"review-cycle://WP01/1\"},"
      + "\"content_revision\":\"4b825dc6\",\"decision\":\"admit\",\"lane_event_id\":\"01JQPFT0000000000000000W02\"}}";
  static final String BOUNDARY = "{" + COMMON + ",\"fact_type\":\"contribution_boundary\",\"payload\":{\"contribution_id\":\"WP01-c2\"}}";
  static final String LANDING = "{" + COMMON + ",\"fact_type\":\"landing\",\"payload\":{\"consolidation_id\":\"cons-1\",\"content_revision\":\"4b825dc6\","
      + "\"strategy\":\"squash\",\"target\":\"refs/heads/main\",\"target_revision\":\"9fceb02d\"}}";

  @Test
  void eachFactTypeIsAccepted() {
    for (String fact : List.of(PROGRESSION, ADMISSION, BOUNDARY, LANDING)) {
      assertThat(OperationalFactShape.check(row(fact))).as(fact).isEmpty();
    }
    assertThat(OperationalFactShape.check(edit(PROGRESSION, row -> payload(row).remove("guard_outcomes")))).as("guard_outcomes defaults to []").isEmpty();
    assertThat(OperationalFactShape.check(edit(ADMISSION, row -> ((Map<String, Object>) payload(row).get("basis")).remove("ref")))).isEmpty();
    assertThat(OperationalFactShape.check(edit(BOUNDARY, row -> row.put("actor", structuredActor())))).as("a structured actor").isEmpty();
    assertThat(OperationalFactShape.check(edit(LANDING, row -> {
      payload(row).remove("target_revision");
      payload(row).remove("strategy");
    }))).as("a landing without target_revision and strategy").isEmpty();
    assertThat(OperationalFactShape.check(edit(ADMISSION, row -> basis(row).put("kind", "editor_approval")))).as("basis.kind is opaque").isEmpty();
    assertThat(OperationalFactShape.check(edit(BOUNDARY, row -> row.put("wp_id", "WP\u00ad01")))).as("the pattern allows a soft hyphen (#386)").isEmpty();
  }

  @Test
  void aReaderReadsWhatTheProducerGateRefusesFromALaterProducer() {
    // the write fold reads the log tolerantly (operational_fact.read_fact); the edge holds a new fact to the strict model
    for (Map<String, Object> later : List.of(
        edit(BOUNDARY, row -> row.put("recorded_by", "later")),
        edit(BOUNDARY, row -> row.put("fact_type", "override")),
        edit(ADMISSION, row -> payload(row).put("decision", "defer")),
        edit(PROGRESSION, row -> outcome(row).put("result", "skipped")))) {
      assertThat(OperationalFactShape.check(later)).as(later.toString()).isPresent();
      assertThat(OperationalFactShape.readable(later)).as(later.toString()).isTrue();
    }
    assertThat(OperationalFactShape.readable(edit(ADMISSION, row -> payload(row).put("decision", 5)))).as("a non-text closed value").isFalse();
    assertThat(OperationalFactShape.readable(edit(ADMISSION, row -> payload(row).remove("content_revision")))).isFalse();
  }

  @Test
  void theIdempotencyKeyTheServiceStoresIsAMemberOfTheRow() {
    // the package's _FactRow has it (#418): a row the service wrote under a key keeps the producer's shape
    assertThat(OperationalFactShape.check(edit(BOUNDARY, row -> row.put("idempotency_key", "retry-7f3a.2026-12-25")))).isEmpty();
  }

  @Test
  void recordConsistencyIsNotJudged() {
    // a refused move naming a lane row, and a taken move naming none: the reader reports both, the shape refuses neither
    assertThat(OperationalFactShape.check(edit(PROGRESSION, row -> payload(row).put("lane_event_id", "01JQPFT0000000000000000W99")))).isEmpty();
    assertThat(OperationalFactShape.check(edit(PROGRESSION, row -> payload(row).put("result", "taken")))).isEmpty();
  }

  static Stream<Arguments> malformed() {
    return Stream.of(
        Arguments.of("another kind", edit(BOUNDARY, row -> row.put("kind", "annotation")), "kind"),
        Arguments.of("an unknown member", edit(BOUNDARY, row -> row.put("extra", 1)), "member"),
        Arguments.of("a definition on a fact type without one", edit(BOUNDARY, row -> row.put("definition", Map.of())), "member"),
        Arguments.of("an unknown fact type", edit(BOUNDARY, row -> row.put("fact_type", "override")), "fact_type"),
        Arguments.of("no fact type", edit(BOUNDARY, row -> row.remove("fact_type")), "fact_type"),
        Arguments.of("an event_id that is no ULID", edit(BOUNDARY, row -> row.put("event_id", "01JQPFT0000000000000000F0\n")), "event_id"),
        Arguments.of("an empty mission_slug", edit(BOUNDARY, row -> row.put("mission_slug", "")), "mission_slug"),
        Arguments.of("an idempotency_key not of its form", edit(BOUNDARY, row -> row.put("idempotency_key", "two words")), "idempotency_key"),
        Arguments.of("an idempotency_key that is not text", edit(BOUNDARY, row -> row.put("idempotency_key", 7)), "idempotency_key"),
        Arguments.of("a numeric wp_id", edit(BOUNDARY, row -> row.put("wp_id", 1)), "wp_id"),
        Arguments.of("a wp_id with a space", edit(BOUNDARY, row -> row.put("wp_id", "WP 01")), "wp_id"),
        Arguments.of("a zero-width wp_id", edit(BOUNDARY, row -> row.put("wp_id", "\u200b")), "wp_id"),
        Arguments.of("an at without offset", edit(BOUNDARY, row -> row.put("at", "2026-12-24T10:01:01")), "at"),
        Arguments.of("an at in month 13", edit(BOUNDARY, row -> row.put("at", "2026-13-24T10:01:01+00:00")), "at"),
        Arguments.of("an at at hour 24", edit(BOUNDARY, row -> row.put("at", "2026-12-24T24:01:01+00:00")), "at"),
        Arguments.of("an at with offset hour 24", edit(BOUNDARY, row -> row.put("at", "2026-12-24T10:01:01+24:00")), "at"),
        Arguments.of("a profile_source without a profile", edit(BOUNDARY, row -> row.put("actor", withSource(null, "flag"))), "actor"),
        Arguments.of("a profile without a profile_source", edit(BOUNDARY, row -> row.put("actor", withSource("p", null))), "actor"),
        Arguments.of("an unknown profile_source", edit(BOUNDARY, row -> row.put("actor", withSource("p", "guess"))), "actor"),
        Arguments.of("a blank actor", edit(BOUNDARY, row -> row.put("actor", "  ")), "actor"),
        Arguments.of("a numeric actor", edit(BOUNDARY, row -> row.put("actor", 7)), "actor"),
        Arguments.of("a structured actor with another key set", edit(BOUNDARY, row -> row.put("actor", Map.of("tool", "x"))), "actor"),
        Arguments.of("no payload", edit(BOUNDARY, row -> row.remove("payload")), "payload"),
        Arguments.of("an empty contribution_id", edit(BOUNDARY, row -> payload(row).put("contribution_id", "")), "payload.contribution_id"),
        Arguments.of("a payload member of another type", edit(BOUNDARY, row -> payload(row).put("content_revision", "x")), "payload.member"),
        Arguments.of("a landing without target", edit(LANDING, row -> payload(row).remove("target")), "payload.target"),
        Arguments.of("a landing with the former member names", edit(LANDING, row -> payload(row).put("target_ref", "refs/heads/main")), "payload.member"),
        Arguments.of("an empty strategy", edit(LANDING, row -> payload(row).put("strategy", "")), "payload.strategy"),
        Arguments.of("an unknown decision", edit(ADMISSION, row -> payload(row).put("decision", "approve")), "payload.decision"),
        Arguments.of("no content_revision", edit(ADMISSION, row -> payload(row).remove("content_revision")), "payload.content_revision"),
        Arguments.of("a numeric lane_event_id", edit(ADMISSION, row -> payload(row).put("lane_event_id", 3)), "payload.lane_event_id"),
        Arguments.of("a blank lane_event_id", edit(ADMISSION, row -> payload(row).put("lane_event_id", " ")), "payload.lane_event_id"),
        Arguments.of("a zero-width lane_event_id", edit(ADMISSION, row -> payload(row).put("lane_event_id", "W\u20601")), "payload.lane_event_id"),
        Arguments.of("no basis", edit(ADMISSION, row -> payload(row).remove("basis")), "payload.basis"),
        Arguments.of("an unknown basis member", edit(ADMISSION, row -> basis(row).put("why", "x")), "payload.basis.member"),
        Arguments.of("an empty basis kind", edit(ADMISSION, row -> basis(row).put("kind", "")), "payload.basis.kind"),
        Arguments.of("an empty basis ref", edit(ADMISSION, row -> basis(row).put("ref", "")), "payload.basis.ref"),
        Arguments.of("no definition", edit(PROGRESSION, row -> row.remove("definition")), "definition"),
        Arguments.of("a definition with a null ref", edit(PROGRESSION, row -> definition(row).put("definition_ref", null)), "definition"),
        Arguments.of("an unknown progression member", edit(PROGRESSION, row -> payload(row).put("override", true)), "payload.member"),
        Arguments.of("no occurrence", edit(PROGRESSION, row -> payload(row).remove("occurrence")), "payload.occurrence"),
        Arguments.of("a from_state with whitespace", edit(PROGRESSION, row -> payload(row).put("from_state", "under review")), "payload.from_state"),
        Arguments.of("no transition", edit(PROGRESSION, row -> payload(row).remove("transition")), "payload.transition"),
        Arguments.of("an unknown transition member", edit(PROGRESSION, row -> transition(row).put("from", "x")), "payload.transition.member"),
        Arguments.of("a transition.to with a control character", edit(PROGRESSION, row -> transition(row).put("to", "accepted\u0007")),
            "payload.transition.to"),
        Arguments.of("an empty transition.event", edit(PROGRESSION, row -> transition(row).put("event", "")), "payload.transition.event"),
        Arguments.of("an unknown result", edit(PROGRESSION, row -> payload(row).put("result", "deferred")), "payload.result"),
        Arguments.of("an empty reason", edit(PROGRESSION, row -> payload(row).put("reason", "")), "payload.reason"),
        Arguments.of("a numeric lane_event_id on a progression", edit(PROGRESSION, row -> payload(row).put("lane_event_id", 1)), "payload.lane_event_id"),
        Arguments.of("guard_outcomes that is no list", edit(PROGRESSION, row -> payload(row).put("guard_outcomes", Map.of())), "payload.guard_outcomes"),
        Arguments.of("a guard outcome that is no object", edit(PROGRESSION, row -> payload(row).put("guard_outcomes", List.of("pass"))),
            "payload.guard_outcomes"),
        Arguments.of("a blocking that is no boolean", edit(PROGRESSION, row -> outcome(row).put("blocking", 1)), "payload.guard_outcomes"),
        Arguments.of("an unknown guard result", edit(PROGRESSION, row -> outcome(row).put("result", "skip")), "payload.guard_outcomes"),
        Arguments.of("an unknown guard outcome member", edit(PROGRESSION, row -> outcome(row).put("weight", 1)), "payload.guard_outcomes"),
        Arguments.of("findings that are no list", edit(PROGRESSION, row -> outcome(row).put("findings", "none")), "payload.guard_outcomes"),
        Arguments.of("a finding without message", edit(PROGRESSION, row -> finding(row).remove("message")), "payload.guard_outcomes"),
        Arguments.of("a finding with an empty severity", edit(PROGRESSION, row -> finding(row).put("severity", "")), "payload.guard_outcomes"));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("malformed")
  void aMalformedFactNamesTheFirstMemberItBreaks(String name, Map<String, Object> row, String member) {
    assertThat(OperationalFactShape.check(row)).isEqualTo(Optional.of(member));
  }

  private static Map<String, Object> edit(String fact, Consumer<Map<String, Object>> change) {
    Map<String, Object> row = row(fact);
    change.accept(row);
    return row;
  }

  /** The row as the log codec decodes it, every container mutable. */
  @SuppressWarnings("unchecked")
  private static Map<String, Object> row(String fact) {
    return (Map<String, Object>) mutable(StatusRowDecoder.parse(fact));
  }

  private static Object mutable(Object value) {
    if (value instanceof Map<?, ?> map) {
      Map<String, Object> copy = new LinkedHashMap<>();
      map.forEach((key, item) -> copy.put(String.valueOf(key), mutable(item)));
      return copy;
    }
    if (value instanceof List<?> list) return new java.util.ArrayList<>(list.stream().map(OperationalFactShapeTest::mutable).toList());
    return value;
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> payload(Map<String, Object> row) {
    return (Map<String, Object>) row.get("payload");
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> basis(Map<String, Object> row) {
    return (Map<String, Object>) payload(row).get("basis");
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> definition(Map<String, Object> row) {
    return (Map<String, Object>) row.get("definition");
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> transition(Map<String, Object> row) {
    return (Map<String, Object>) payload(row).get("transition");
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> outcome(Map<String, Object> row) {
    return (Map<String, Object>) ((List<Object>) payload(row).get("guard_outcomes")).getFirst();
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> finding(Map<String, Object> row) {
    return (Map<String, Object>) ((List<Object>) outcome(row).get("findings")).getFirst();
  }

  private static Map<String, Object> withSource(String profile, String source) {
    Map<String, Object> actor = structuredActor();
    actor.put("profile", profile);
    actor.put("profile_source", source);
    return actor;
  }

  private static Map<String, Object> structuredActor() {
    Map<String, Object> actor = new LinkedHashMap<>();
    actor.put("role", "implementer");
    actor.put("profile", null);
    actor.put("tool", "claude");
    actor.put("model", null);
    return actor;
  }
}
