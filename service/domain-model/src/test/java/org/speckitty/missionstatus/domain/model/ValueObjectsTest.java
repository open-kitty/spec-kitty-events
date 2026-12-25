package org.speckitty.missionstatus.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Plain unit tests of the domain vocabulary; no Spring context is started. */
class ValueObjectsTest {

  private static final String ULID = "01J01000000000000000000001";

  @Test
  void missionIdIsAUlidAndMid8IsItsFirstEightCharacters() {
    assertThat(new MissionId(ULID).mid8()).isEqualTo("01J01000");
    assertThat(new MissionId(ULID).value()).isEqualTo(ULID);
    assertThatThrownBy(() -> new MissionId("short")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new MissionId("01J0100000000000000000000I")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new MissionId(null)).isInstanceOf(NullPointerException.class);
  }

  @Test
  void aReferencedEventCarriesNoLogicalClockAndRequiresItsCoreMembers() {
    DefinitionRef definition = new DefinitionRef("l", "d", "r");
    ReferencedEvent event = new ReferencedEvent("E1", "2026-09-01T10:00:00Z", "WP01", null, "claimed", definition, false, null, Actor.NONE, TransitionDetail.NONE);
    assertThat(event.fromState()).isNull();
    assertThat(event.toState()).isEqualTo("claimed");
    assertThat(ReferencedEvent.class.getRecordComponents()).extracting(c -> c.getName()).noneMatch(n -> n.toLowerCase().contains("clock") || n.toLowerCase().contains("lamport"));
    assertThatThrownBy(() -> new ReferencedEvent(null, "t", "WP01", null, "claimed", definition, false, null, Actor.NONE, TransitionDetail.NONE)).isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> new ReferencedEvent("E1", "t", "WP01", null, "claimed", null, false, null, Actor.NONE, TransitionDetail.NONE)).isInstanceOf(NullPointerException.class);
  }

  @Test
  void aMissionLevelRowKeepsItsRowWholeAndItsAddressingMembersNullable() {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("event_type", "PlanStarted");
    MissionEvent event = new MissionEvent("L1", "PlanStarted", "2026-09-01T10:00:00Z", row);
    assertThat(event.eventId()).isEqualTo("L1");
    assertThat(event.eventType()).isEqualTo("PlanStarted");
    assertThat(event.at()).isEqualTo("2026-09-01T10:00:00Z");
    assertThat(event.row()).isEqualTo(row);
    assertThatThrownBy(() -> event.row().put("x", 1)).isInstanceOf(UnsupportedOperationException.class);
    assertThat(new MissionEvent(null, null, null, Map.of()).eventId()).isNull();
    assertThatThrownBy(() -> new MissionEvent("L1", "t", "a", null)).isInstanceOf(NullPointerException.class);
  }

  @Test
  void missionMetaHoldsTheIdentityAsCreated() {
    MissionMeta meta = new MissionMeta(new MissionId(ULID), "slug", "Friendly", 7, "software-dev", "main", "2026-09-01T10:00:00Z");
    assertThat(meta.missionId().value()).isEqualTo(ULID);
    assertThat(meta.slug()).isEqualTo("slug");
    assertThat(meta.friendlyName()).isEqualTo("Friendly");
    assertThat(meta.displayNumber()).isEqualTo(7);
    assertThat(meta.missionType()).isEqualTo("software-dev");
    assertThat(meta.targetBranch()).isEqualTo("main");
    assertThat(meta.createdAt()).isEqualTo("2026-09-01T10:00:00Z");
    assertThatThrownBy(() -> new MissionMeta(null, "s", null, null, null, "main", "t")).isInstanceOf(NullPointerException.class);
  }

  @Test
  void diagnosticsUseTheClosedCodeSetAndNeverCarryAPathOrText() {
    assertThat(java.util.Arrays.stream(DiagnosticCode.values()).map(DiagnosticCode::wire))
        .containsExactly(
            "ledger_unreadable", "ledger_unparseable", "ledger_torn_tail", "meta_unparseable", "mission_vanished", "path_refused", "mission_dir_unreadable", "projection_refused", "mission_id_duplicate", "EVENTS_12_LOG");
    Diagnostic withLine = new Diagnostic(DiagnosticCode.LEDGER_UNPARSEABLE, "01J01000", 12);
    assertThat(withLine.code()).isEqualTo(DiagnosticCode.LEDGER_UNPARSEABLE);
    assertThat(withLine.mid8()).isEqualTo("01J01000");
    assertThat(withLine.line()).isEqualTo(12);
    assertThat(new Diagnostic(DiagnosticCode.MISSION_DIR_UNREADABLE, Diagnostic.NONE, null).mid8()).isEqualTo("none");
    assertThatThrownBy(() -> new Diagnostic(null, "none", null)).isInstanceOf(NullPointerException.class);
  }

  @Test
  void ledgerLinesCarryTheirDecodedKind() {
    ReferencedEvent event = new ReferencedEvent("E1", "2026-09-01T10:00:00Z", "WP01", null, "claimed", new DefinitionRef("l", "d", "r"), false, null, Actor.NONE, TransitionDetail.NONE);
    MissionEvent mission = new MissionEvent("L1", "PlanStarted", "2026-09-01T10:00:00Z", Map.of());
    LineKind.Annotation annotation = new LineKind.Annotation("01J00000000000000000000009", "WP09", "2026-09-01T10:00:00Z", Actor.NONE, Map.of("note", "n"));
    List<LineKind> kinds =
        List.of(new LineKind.Referenced(event), new LineKind.Mission(mission), annotation, new LineKind.Blank(), new LineKind.Malformed(MalformedReason.NOT_JSON));
    String digest = "0".repeat(64);
    for (LineKind kind : kinds) {
      LedgerLine line = new LedgerLine(3, digest, 120, kind);
      assertThat(line.lineNumber()).isEqualTo(3);
      assertThat(line.rawLineSha256()).isEqualTo(digest);
      assertThat(line.byteLength()).isEqualTo(120);
      assertThat(line.kind()).isSameAs(kind);
    }
    assertThat(((LineKind.Referenced) kinds.get(0)).event()).isSameAs(event);
    assertThat(((LineKind.Mission) kinds.get(1)).event()).isSameAs(mission);
    assertThat(annotation.wpId()).isEqualTo("WP09");
    assertThat(annotation.eventId()).isEqualTo("01J00000000000000000000009");
    assertThat(annotation.at()).isEqualTo("2026-09-01T10:00:00Z");
    assertThat(annotation.delta()).containsEntry("note", "n");
    assertThat(((LineKind.Malformed) kinds.get(4)).reason()).isEqualTo(MalformedReason.NOT_JSON);
    assertThatThrownBy(() -> new LineKind.Annotation("e", null, null, Actor.NONE, Map.of())).isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> new LineKind.Annotation("e", "WP01", null, Actor.NONE, null)).isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> new LineKind.Mission(null)).isInstanceOf(NullPointerException.class);
    assertThat(MalformedReason.values()).containsExactly(MalformedReason.NOT_JSON, MalformedReason.NOT_OBJECT, MalformedReason.NOT_UTF8, MalformedReason.UNUSABLE_ROW, MalformedReason.EVENTS_12);
    assertThat(TailClassification.values()).containsExactly(TailClassification.NONE, TailClassification.WHITESPACE, TailClassification.NON_WHITESPACE);
    assertThatThrownBy(() -> new LedgerLine(1, digest, 1, null)).isInstanceOf(NullPointerException.class);
  }

  @Test
  void pythonTextHelpersMatchStrStripAndEmptyChecks() {
    assertThat(PyText.isBlank(null)).isTrue();
    assertThat(PyText.isBlank("")).isTrue();
    assertThat(PyText.isBlank(" \t\n \u0085 ")).isTrue();
    assertThat(PyText.isBlank(" x ")).isFalse();
    assertThat(PyText.strip("   name  ")).isEqualTo("name");
    assertThat(PyText.strip("name")).isEqualTo("name");
    assertThat(PyText.nullIfEmpty("")).isNull();
    assertThat(PyText.nullIfEmpty(null)).isNull();
    assertThat(PyText.nullIfEmpty(" ")).isEqualTo(" ");
    assertThat(PyText.nullIfEmpty("a")).isEqualTo("a");
  }

  @Test
  void codePointComparisonOrdersEqualTextAndAPrefixBeforeItsExtension() {
    assertThat(CodePoints.compare("a", "a")).isZero();
    assertThat(CodePoints.compare("a", "ab")).isLessThan(0);
    assertThat(CodePoints.compare("ab", "a")).isGreaterThan(0);
    assertThat(CodePoints.compare("a", "b")).isLessThan(0);
  }
}
