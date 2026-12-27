package org.speckitty.missionstatus.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
  void diagnosticsUseTheClosedCodeSetAndNeverCarryAPathOrText() {
    assertThat(java.util.Arrays.stream(DiagnosticCode.values()).map(DiagnosticCode::wire))
        .containsExactly(
            "ledger_unreadable", "ledger_unparseable", "ledger_torn_tail", "mission_vanished", "path_refused", "mission_dir_unreadable", "mission_id_mismatch");
    Diagnostic withLine = new Diagnostic(DiagnosticCode.LEDGER_UNPARSEABLE, "01J01000", 12);
    assertThat(withLine.code()).isEqualTo(DiagnosticCode.LEDGER_UNPARSEABLE);
    assertThat(withLine.mid8()).isEqualTo("01J01000");
    assertThat(withLine.line()).isEqualTo(12);
    assertThat(new Diagnostic(DiagnosticCode.MISSION_DIR_UNREADABLE, Diagnostic.NONE, null).mid8()).isEqualTo("none");
    assertThatThrownBy(() -> new Diagnostic(null, "none", null)).isInstanceOf(NullPointerException.class);
  }

  @Test
  void codePointComparisonOrdersEqualTextAndAPrefixBeforeItsExtension() {
    assertThat(CodePoints.compare("a", "a")).isZero();
    assertThat(CodePoints.compare("a", "ab")).isLessThan(0);
    assertThat(CodePoints.compare("ab", "a")).isGreaterThan(0);
    assertThat(CodePoints.compare("a", "b")).isLessThan(0);
  }
}
