package org.speckitty.missionstatus.adapter.out.filesystem.codec;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.speckitty.missionstatus.domain.model.DefinitionRef;
import org.speckitty.missionstatus.domain.model.HistoryAnomaly;
import org.speckitty.missionstatus.domain.model.LineKind;
import org.speckitty.missionstatus.domain.model.MalformedReason;
import org.speckitty.missionstatus.domain.model.OperationalFact;
import org.speckitty.missionstatus.domain.model.ReferencedEvent;

/**
 * The two row shapes spec-kitty-events 13.0.0 adds, read as the package reads them: a lane row with a {@code definition} (#377, open state
 * names, {@code from_lane: null}) and an operational fact (#379, read tolerantly as {@code operational_fact.read_fact} reads it). A row the
 * package refuses is an unusable row here, so it makes the ledger unreadable; a lane row without a definition was written for Events 12;
 * a fact of a later producer (an unknown member, {@code fact_type} or closed text) is read and reported. The expected keys and reports
 * were computed with the package (b6f55e58).
 */
class ReferencedAndFactRowsTest {

  private static final LineKind.Malformed UNUSABLE = new LineKind.Malformed(MalformedReason.UNUSABLE_ROW);
  private static final String DEFINITION = "{\"lifecycle_id\":\"research-inquiry\",\"definition_ref\":\"kitty-specs/044/mission-type/\",\"revision\":\"sha256:ab\"}";
  private static final String ULID = "01JQPFT0000000000000000F01";

  /**
   * The kind of a row as the ledger stores it since #436 (FR-006): a test writes the row flat, as before, and it is stored nested under its
   * {@code event_id} (a ULID of the test's when the row's own is not of the form), a lane row with a definition as {@code kind: transition},
   * a fact's {@code fact_type} and {@code definition} inside its payload (FR-032). A lane row without a definition stays flat, as the
   * Events 12 row it is.
   */
  @SuppressWarnings("unchecked")
  private static LineKind kindOf(String line) {
    Map<String, Object> row = new java.util.LinkedHashMap<>((Map<String, Object>) org.speckitty.missionstatus.domain.wire.WireValues.value(
        org.speckitty.missionstatus.domain.wire.WireJson.parse(line)));
    if (row.get("kind") == null && row.get("definition") == null && !row.containsKey("event_type")) {
      return LedgerLineDecoder.decodeLine(1, (line + "\n").getBytes(StandardCharsets.UTF_8)).kind();
    }
    Object id = row.remove("event_id");
    if (row.get("kind") == null) row.put("kind", "transition");
    if ("operational_fact".equals(row.get("kind")) && row.get("payload") instanceof Map<?, ?> payload) {
      Map<String, Object> nested = new java.util.LinkedHashMap<>();
      if (row.containsKey("fact_type")) nested.put("fact_type", row.remove("fact_type"));
      nested.putAll((Map<String, Object>) payload);
      if (row.containsKey("definition")) nested.put("definition", row.remove("definition"));
      row.put("payload", nested);
    }
    Map<String, Object> stored = new java.util.LinkedHashMap<>();
    stored.put("event_id", id instanceof String text && org.speckitty.missionstatus.domain.wire.EventIds.valid(text) ? text : ULID);
    stored.put("row", row);
    return LedgerLineDecoder.decodeLine(1, org.speckitty.missionstatus.domain.wire.WireValues.line(stored)).kind();
  }

  private static String lane(String from, String to, String definition) {
    return "{\"actor\":\"claude\",\"at\":\"2026-12-24T10:00:00+00:00\",\"event_id\":\"E1\",\"execution_mode\":\"worktree\",\"force\":false,"
        + "\"from_lane\":" + from + ",\"to_lane\":" + to + ",\"wp_id\":\"WP01\",\"reason\":null,\"definition\":" + definition + "}";
  }

  private static String fact(String factType, String payload, String extra) {
    return "{\"kind\":\"operational_fact\",\"event_id\":\"" + ULID + "\",\"mission_id\":\"m\",\"wp_id\":\"WP01\","
        + "\"at\":\"2026-12-24T10:01:01+00:00\",\"actor\":\"claude\",\"fact_type\":\"" + factType + "\",\"payload\":" + payload + extra + "}";
  }

  // ---- referenced lane rows -----------------------------------------------------------------------------------------------

  @Test
  void aRowWithADefinitionCarriesItsOpenStateNamesAsWritten() {
    LineKind kind = kindOf(lane("null", "\"proposed\"", DEFINITION));

    assertThat(kind).isInstanceOf(LineKind.Referenced.class);
    ReferencedEvent event = ((LineKind.Referenced) kind).event();
    assertThat(event.fromState()).isNull();
    assertThat(event.toState()).isEqualTo("proposed");
    assertThat(event.definition()).isEqualTo(new DefinitionRef("research-inquiry", "kitty-specs/044/mission-type/", "sha256:ab"));
    assertThat(event.detail().canonicalKey()).as("the JCS form of the stored line (FR-025)")
        .contains("\"definition\":{\"definition_ref\":\"kitty-specs/044/mission-type/\"");
  }

  @Test
  void aLaneNameOnARowWithADefinitionIsStillAnOpenNameNeverALane() {
    LineKind kind = kindOf(lane("\"in_review\"", "\"done\"", DEFINITION));

    assertThat(((LineKind.Referenced) kind).event().fromState()).isEqualTo("in_review");
  }

  @Test
  void aLaneRowWithoutADefinitionWasWrittenForEvents12WhateverItsLanes() {
    // Operator ruling of 25 December 2026: 13.0.0 reads no 12.x row; a lane row without a definition is refused as written for Events 12.
    LineKind.Malformed events12 = new LineKind.Malformed(MalformedReason.EVENTS_12);
    assertThat(kindOf(lane("null", "\"proposed\"", "null"))).isEqualTo(events12);
    assertThat(kindOf(lane("\"planned\"", "\"proposed\"", "null"))).isEqualTo(events12);
    assertThat(kindOf(lane("\"planned\"", "\"claimed\"", "null"))).isEqualTo(events12);
    assertThat(kindOf(lane("\"planned\"", "\"claimed\"", "null").replace(",\"definition\":null", ""))).isEqualTo(events12);
    // a row missing a lane-row member is one too: parse_diary sets a row aside on its definition alone, before it reads the rest (#387)
    assertThat(kindOf(lane("\"planned\"", "\"claimed\"", "null").replace("\"force\":", "\"forced\":"))).isEqualTo(events12);
    assertThat(kindOf("{\"event_id\":\"01JBARE0000000000000000002\",\"wp_id\":\"WP01\"}")).isEqualTo(events12);
    assertThat(kindOf("{}")).isEqualTo(events12);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "\"\"",
        "\"in review\"",
        "\"in\\u0000review\"",
        "\"tab\\there\"",
        "\"zero\\u200bwidth\"",
        "\"nbsp\\u00a0x\"",
        "3",
        "true"
      })
  void aStateNameThatIsNotAnOpenNameIsRefused(String name) {
    assertThat(kindOf(lane("null", name, DEFINITION))).isEqualTo(UNUSABLE);
    assertThat(kindOf(lane(name, "\"proposed\"", DEFINITION))).isEqualTo(UNUSABLE);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{}",
        "\"research-inquiry\"",
        "{\"lifecycle_id\":\"a\",\"definition_ref\":\"b\"}",
        "{\"lifecycle_id\":\"a\",\"definition_ref\":\"b\",\"revision\":\"c\",\"extra\":\"d\"}",
        "{\"lifecycle_id\":\"a\",\"definition_ref\":null,\"revision\":\"c\"}",
        "{\"lifecycle_id\":\"\",\"definition_ref\":\"b\",\"revision\":\"c\"}",
        "{\"lifecycle_id\":\" a\",\"definition_ref\":\"b\",\"revision\":\"c\"}",
        "{\"lifecycle_id\":\"a\",\"definition_ref\":\"b\\n\",\"revision\":\"c\"}",
        "{\"lifecycle_id\":\"a\",\"definition_ref\":\"b\",\"revision\":\"c\\u0007d\"}"
      })
  void aDefinitionThePackageRefusesMakesTheRowUnusable(String definition) {
    assertThat(kindOf(lane("null", "\"proposed\"", definition))).isEqualTo(UNUSABLE);
  }

  @Test
  void aDefinitionMemberMayHoldAnInnerSpaceAsPythonsIsprintableAllows() {
    assertThat(kindOf(lane("null", "\"proposed\"", "{\"lifecycle_id\":\"a b\",\"definition_ref\":\"b\",\"revision\":\"c\"}"))).isInstanceOf(LineKind.Referenced.class);
  }

  @Test
  void aReferencedRowNeedsANonEmptyTextAtAndItsMembers() {
    assertThat(kindOf(lane("null", "\"proposed\"", DEFINITION).replace("\"at\":\"2026-12-24T10:00:00+00:00\"", "\"at\":\"\""))).isEqualTo(UNUSABLE);
    assertThat(kindOf(lane("null", "\"proposed\"", DEFINITION).replace("\"wp_id\":\"WP01\"", "\"wp_id\":1"))).isEqualTo(UNUSABLE);
    assertThat(kindOf(lane("null", "\"proposed\"", DEFINITION).replace("\"execution_mode\":\"worktree\",", "")))
        .as("execution_mode is optional since #436").isInstanceOf(LineKind.Referenced.class);
    assertThat(kindOf(lane("null", "\"proposed\"", DEFINITION).replace("\"force\":false,", ""))).isEqualTo(UNUSABLE);
  }

  // ---- operational facts --------------------------------------------------------------------------------------------------

  private static final String PROGRESSION = "{\"occurrence\":\"o\",\"transition\":{\"to\":\"x\",\"event\":\"e\"},\"result\":\"taken\"}";

  @Test
  void theFourFactTypesDecodeAndTheirPayloadIsWrittenAsThePackageWritesTheRow() {
    OperationalFact admission =
        decoded(fact("admission", "{\"decision\":\"admit\",\"content_revision\":\"abc\",\"basis\":{\"kind\":\"none\",\"ref\":null},\"lane_event_id\":null}", ""));
    assertThat(admission.payload()).isEqualTo(Map.of("decision", "admit", "content_revision", "abc", "basis", Map.of("kind", "none")));
    assertThat(admission.definition()).isNull();
    assertThat(admission.laneEventId()).isNull();

    assertThat(decoded(fact("contribution_boundary", "{\"contribution_id\":\"WP01-c2\"}", "")).payload()).isEqualTo(Map.of("contribution_id", "WP01-c2"));
    assertThat(decoded(fact("landing", "{\"consolidation_id\":\"c\",\"content_revision\":\"a\",\"target\":\"manuscript\",\"target_revision\":null}", "")).payload())
        .as("target_revision and strategy are optional")
        .isEqualTo(Map.of("consolidation_id", "c", "content_revision", "a", "target", "manuscript"));

    OperationalFact progression =
        decoded(fact("progression_outcome", "{\"occurrence\":\"requested\",\"from_state\":null,\"transition\":{\"to\":\"proposed\",\"event\":\"propose\"},\"result\":\"taken\",\"lane_event_id\":\"E1\"}", ",\"definition\":" + DEFINITION));
    assertThat(progression.payload()).containsEntry("guard_outcomes", List.of()).doesNotContainKey("from_state");
    assertThat(progression.laneEventId()).isEqualTo("E1");
    assertThat(progression.definition().lifecycleId()).isEqualTo("research-inquiry");
    assertThat(progression.canonicalKey()).startsWith("{\"actor\": \"claude\", \"at\": ").contains("\"guard_outcomes\": []");
  }

  @Test
  void anAdmissionBasisKindIsCoresOpaqueName() {
    assertThat(decoded(fact("admission", "{\"decision\":\"admit\",\"content_revision\":\"a\",\"basis\":{\"kind\":\"editor_approval\"}}", "")).payload())
        .containsEntry("basis", Map.of("kind", "editor_approval"));
    assertThat(read(fact("admission", "{\"decision\":\"admit\",\"content_revision\":\"a\",\"basis\":{\"kind\":\"editor_approval\"}}", "")).reports()).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        // a missing required member, an empty opaque text, a text where a value is typed otherwise
        "admission|{\"decision\":\"admit\",\"basis\":{\"kind\":\"none\"}}|",
        "admission|{\"decision\":\"admit\",\"content_revision\":\"\",\"basis\":{\"kind\":\"none\"}}|",
        "admission|{\"decision\":\"admit\",\"content_revision\":7,\"basis\":{\"kind\":\"none\"}}|",
        "admission|{\"decision\":\"admit\",\"content_revision\":\"a\",\"basis\":{\"kind\":\"\"}}|",
        "admission|{\"decision\":\"admit\",\"content_revision\":\"a\"}|",
        "landing|{\"consolidation_id\":\"c\",\"content_revision\":\"a\"}|",
        "landing|{\"consolidation_id\":\"c\",\"content_revision\":\"a\",\"target\":\"t\",\"strategy\":\"\"}|",
        // the old member names are unknown members, so the renamed required ones are missing
        "admission|{\"decision\":\"admit\",\"content_sha\":\"a\",\"basis\":{\"kind\":\"none\"}}|",
        "landing|{\"consolidation_id\":\"c\",\"content_sha\":\"a\",\"target_ref\":\"r\",\"target_sha\":\"s\",\"strategy\":\"squash\"}|",
        // a closed member that is not a non-empty text is a malformed known member, not an unknown value
        "admission|{\"decision\":5,\"content_revision\":\"a\",\"basis\":{\"kind\":\"none\"}}|",
        "admission|{\"decision\":null,\"content_revision\":\"a\",\"basis\":{\"kind\":\"none\"}}|",
        "admission|{\"decision\":\"\",\"content_revision\":\"a\",\"basis\":{\"kind\":\"none\"}}|",
        "admission|{\"decision\":[\"admit\"],\"content_revision\":\"a\",\"basis\":{\"kind\":\"none\"}}|",
        "admission|{\"content_revision\":\"a\",\"basis\":{\"kind\":\"none\"}}|",
        "progression_outcome|{\"occurrence\":\"o\",\"transition\":{\"to\":\"x\",\"event\":\"e\"},\"result\":\"taken\",\"guard_outcomes\":[{\"guard\":\"g\",\"result\":true}]}|,\"definition\":" + DEFINITION,
        // a progression outcome must carry a definition the package reads
        "progression_outcome|" + PROGRESSION + "|",
        "progression_outcome|" + PROGRESSION + "|,\"definition\":null",
        "progression_outcome|" + PROGRESSION + "|,\"definition\":{\"lifecycle_id\":\"a\",\"definition_ref\":\"b\"}",
        "progression_outcome|" + PROGRESSION + "|,\"definition\":{\"lifecycle_id\":\" a\",\"definition_ref\":\"b\",\"revision\":\"c\"}",
        // an open name, a strict boolean, a list that must be a list, a finding without its message
        "progression_outcome|{\"occurrence\":\"o\",\"transition\":{\"to\":\"x y\",\"event\":\"e\"},\"result\":\"taken\"}|,\"definition\":" + DEFINITION,
        "progression_outcome|{\"occurrence\":\"o\",\"transition\":{\"to\":\"x\",\"event\":\"e\"},\"result\":\"taken\",\"guard_outcomes\":[{\"guard\":\"g\",\"result\":\"pass\",\"blocking\":1}]}|,\"definition\":" + DEFINITION,
        "progression_outcome|{\"occurrence\":\"o\",\"transition\":{\"to\":\"x\",\"event\":\"e\"},\"result\":\"taken\",\"guard_outcomes\":null}|,\"definition\":" + DEFINITION,
        "progression_outcome|{\"occurrence\":\"o\",\"transition\":{\"to\":\"x\",\"event\":\"e\"},\"result\":\"taken\",\"guard_outcomes\":[{\"guard\":\"g\",\"result\":\"pass\",\"findings\":[{\"path\":\"p\"}]}]}|,\"definition\":" + DEFINITION,
        // lane_event_id is an identifier
        "progression_outcome|{\"occurrence\":\"o\",\"transition\":{\"to\":\"x\",\"event\":\"e\"},\"result\":\"taken\",\"lane_event_id\":\"E\\u200b1\"}|,\"definition\":" + DEFINITION,
        "admission|{\"decision\":\"admit\",\"content_revision\":\"a\",\"basis\":{\"kind\":\"none\"},\"lane_event_id\":\" \"}|",
        // a fact_type that is not a non-empty text
        "|{}|"
      })
  void aMalformedMemberTheReaderKnowsMakesTheRowUnusable(String spec) {
    String[] parts = spec.split("\\|", -1);
    assertThat(kindOf(fact(parts[0], parts[1], parts[2]))).isEqualTo(UNUSABLE);
  }

  @Test
  void membersTheReaderDoesNotKnowAreIgnoredWhereverTheyAre() {
    String plain = fact("progression_outcome", "{\"occurrence\":\"o\",\"transition\":{\"to\":\"x\",\"event\":\"e\"},\"result\":\"taken\",\"guard_outcomes\":[{\"guard\":\"g\",\"result\":\"pass\"}]}", ",\"definition\":" + DEFINITION);
    String later =
        fact(
            "progression_outcome",
            "{\"occurrence\":\"o\",\"added\":[1,2.5],\"transition\":{\"to\":\"x\",\"event\":\"e\",\"via\":\"y\"},\"result\":\"taken\",\"guard_outcomes\":[{\"guard\":\"g\",\"result\":\"pass\",\"weight\":3}]}",
            ",\"definition\":" + DEFINITION.replace("}", ",\"extra\":\"d\"}") + ",\"recorded_by\":\"later\"");

    LineKind.Fact read = read(later);
    assertThat(read.reports()).isEmpty();
    assertThat(read.fact()).isEqualTo(decoded(plain));
    // a definition on another fact type is an unknown member there
    assertThat(decoded(fact("contribution_boundary", "{\"contribution_id\":\"c\"}", ",\"definition\":{\"anything\":1}")).definition()).isNull();
  }

  @Test
  void anUnknownClosedTextIsReportedAndTheFactKeepsItAsWritten() {
    LineKind.Fact read =
        read(fact("progression_outcome", "{\"occurrence\":\"o\",\"transition\":{\"to\":\"x\",\"event\":\"e\"},\"result\":\"taken\",\"guard_outcomes\":[{\"guard\":\"g\",\"result\":\"pass\"},{\"guard\":\"h\",\"result\":\"skipped\",\"later\":1}]}", ",\"definition\":" + DEFINITION.replace("}", ",\"extra\":\"d\"}")));

    assertThat(read.fact().payload().get("guard_outcomes")).isEqualTo(List.of(Map.of("guard", "g", "result", "pass"), Map.of("guard", "h", "result", "skipped")));
    // json.dumps(sort_keys=True) of read_fact's fact and report, as the package computes them
    assertThat(read.fact().canonicalKey())
        .isEqualTo(
            "{\"actor\": \"claude\", \"at\": \"2026-12-24T10:01:01+00:00\", \"definition\": {\"definition_ref\": \"kitty-specs/044/mission-type/\", \"lifecycle_id\": \"research-inquiry\", \"revision\": \"sha256:ab\"}, \"event_id\": \"01JQPFT0000000000000000F01\", \"fact_type\": \"progression_outcome\", \"kind\": \"operational_fact\", \"mission_id\": \"m\", \"payload\": {\"guard_outcomes\": [{\"guard\": \"g\", \"result\": \"pass\"}, {\"guard\": \"h\", \"result\": \"skipped\"}], \"occurrence\": \"o\", \"result\": \"taken\", \"transition\": {\"event\": \"e\", \"to\": \"x\"}}, \"wp_id\": \"WP01\"}");
    assertThat(read.reports()).singleElement().satisfies(report -> {
      assertThat(report.reason()).isEqualTo(HistoryAnomaly.Reason.VALUE_UNKNOWN);
      assertThat(report.path()).isEqualTo("payload.guard_outcomes.1.result");
      assertThat(report.value()).isEqualTo("skipped");
      assertThat(report.row()).isNull();
      assertThat(report.canonicalKey())
          .isEqualTo("{\"event_id\": \"01JQPFT0000000000000000F01\", \"fact_type\": \"progression_outcome\", \"path\": \"payload.guard_outcomes.1.result\", \"reason\": \"value_unknown\", \"value\": \"skipped\", \"wp_id\": \"WP01\"}");
    });

    LineKind.Fact deferred = read(fact("admission", "{\"decision\":\"defer\",\"content_revision\":\"a\",\"basis\":{\"kind\":\"none\"}}", ""));
    assertThat(deferred.fact().payload()).containsEntry("decision", "defer");
    assertThat(deferred.reports()).extracting(HistoryAnomaly.FactReading::path).containsExactly("payload.decision");
  }

  @Test
  void anUnknownFactTypeIsReportedWithItsRowAndNotRecordedWhateverItsPayload() {
    LineKind.Fact read = read(fact("override", "{\"scope\":{\"step\":\"accept\"}}", ",\"later\":\"\\u00e9\""));

    assertThat(read.fact()).isNull();
    assertThat(read.reports()).singleElement().satisfies(report -> {
      assertThat(report.reason()).isEqualTo(HistoryAnomaly.Reason.FACT_TYPE_UNKNOWN);
      assertThat(report.factType()).isEqualTo("override");
      assertThat(report.path()).isNull();
      assertThat(report.row()).containsEntry("later", "\u00e9").containsKey("payload");
      assertThat(report.canonicalKey())
          .isEqualTo(
              "{\"event_id\": \"01JQPFT0000000000000000F01\", \"fact_type\": \"override\", \"reason\": \"fact_type_unknown\", \"row\": {\"actor\": \"claude\", \"at\": \"2026-12-24T10:01:01+00:00\", \"event_id\": \"01JQPFT0000000000000000F01\", \"kind\": \"operational_fact\", \"later\": \"\\u00e9\", \"mission_id\": \"m\", \"payload\": {\"fact_type\": \"override\", \"scope\": {\"step\": \"accept\"}}, \"wp_id\": \"WP01\"}, \"wp_id\": \"WP01\"}");
    });
    assertThat(read(fact("override", "3", "")).fact()).isNull();
    // its common members are still the reader's to check
    assertThat(kindOf(fact("override", "{}", "").replace("2026-12-24T10:01:01+00:00", "2026-12-24T10:01:61+00:00"))).isEqualTo(UNUSABLE);
  }

  @Test
  void theRowMembersAreTypedAsTheModelTypesThem() {
    String ok = fact("contribution_boundary", "{\"contribution_id\":\"c\"}", "");
    assertThat(kindOf(ok)).isInstanceOf(LineKind.Fact.class);
    assertThat(kindOf(ok.replace("2026-12-24T10:01:01+00:00", "2026-12-24T10:01:01"))).as("an at without an offset").isEqualTo(UNUSABLE);
    assertThat(kindOf(ok.replace("\"actor\":\"claude\"", "\"actor\":\"  \""))).as("a blank actor").isEqualTo(UNUSABLE);
    assertThat(kindOf(ok.replace("\"actor\":\"claude\"", "\"actor\":42"))).as("a number actor is not coerced").isEqualTo(UNUSABLE);
    assertThat(kindOf(ok.replace("\"mission_id\":\"m\",", ""))).as("a missing member").isEqualTo(UNUSABLE);
    assertThat(kindOf(ok.replace("\"actor\":\"claude\"", "\"actor\":{\"role\":null,\"profile\":null,\"tool\":\"claude\",\"model\":null}"))).isInstanceOf(LineKind.Fact.class);
    assertThat(kindOf(ok.replace("\"actor\":\"claude\"", "\"actor\":{\"tool\":\"claude\"}"))).as("a structured actor of another key set").isEqualTo(UNUSABLE);
    assertThat(kindOf(ok.replace("\"actor\":\"claude\"", "\"actor\":{\"role\":null,\"profile\":\"p\",\"tool\":\"claude\",\"model\":null,\"profile_source\":null}")))
        .as("profile_source and its pairing with profile are the writer's (FR-002)")
        .isInstanceOf(LineKind.Fact.class);
  }

  @ParameterizedTest
  @ValueSource(strings = {"2026-13-24T10:01:01+00:00", "2026-12-32T10:01:01+00:00", "2026-12-24T24:01:01+00:00", "2026-12-24T10:60:01+00:00", "2026-12-24T10:01:60+00:00", "2026-12-24T10:01:01+24:00", "2026-12-24T10:01:01+00:00\\n"})
  void anAtOutOfRangeIsRefused(String at) {
    assertThat(kindOf(fact("contribution_boundary", "{\"contribution_id\":\"c\"}", "").replace("2026-12-24T10:01:01+00:00", at))).isEqualTo(UNUSABLE);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", " ", "WP 01", "WP\\u00a001", "WP\\u200b01", "WP\\u2066", "WP\\ufeff", "WP\\u0085", "WP\\u3000"})
  void aWpIdThatIsNotAnIdentifierIsRefused(String wpId) {
    assertThat(kindOf(fact("contribution_boundary", "{\"contribution_id\":\"c\"}", "").replace("\"wp_id\":\"WP01\"", "\"wp_id\":\"" + wpId + "\""))).isEqualTo(UNUSABLE);
  }

  @Test
  void aWpIdKeepsWhatThePatternAllowsAsThePackageDoes() {
    // the pattern, not open_state_name's printable rule: a soft hyphen and a tag character pass (#386)
    for (String wpId : List.of("WP\\u00ad01", "WP\\udb40\\udc01")) {
      assertThat(kindOf(fact("contribution_boundary", "{\"contribution_id\":\"c\"}", "").replace("\"wp_id\":\"WP01\"", "\"wp_id\":\"" + wpId + "\""))).as(wpId).isInstanceOf(LineKind.Fact.class);
    }
  }

  @Test
  void anUnknownKindIsStillUnusable() {
    assertThat(kindOf("{\"kind\":\"verdict\",\"event_id\":\"E1\"}")).isEqualTo(UNUSABLE);
  }

  private static LineKind.Fact read(String line) {
    LineKind kind = kindOf(line);
    assertThat(kind).as(line).isInstanceOf(LineKind.Fact.class);
    return (LineKind.Fact) kind;
  }

  private static OperationalFact decoded(String line) {
    LineKind.Fact read = read(line);
    assertThat(read.reports()).as(line).isEmpty();
    return read.fact();
  }
}
