package org.speckitty.missionstatus.application.query;

import org.speckitty.missionstatus.testsupport.Directories;
import static org.assertj.core.api.Assertions.assertThat;
import static org.speckitty.missionstatus.application.query.StreamFx.ALPHA;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.speckitty.missionstatus.application.query.port.in.dto.ChangeBatch;
import org.speckitty.missionstatus.application.query.port.in.dto.PageRequest;
import org.speckitty.missionstatus.application.query.port.in.dto.StreamScope;
import org.speckitty.missionstatus.application.query.port.in.dto.StreamSignal;
import org.speckitty.missionstatus.application.query.port.in.Subscription;
import org.speckitty.missionstatus.domain.readmodel.cursor.StreamCursor;
import org.speckitty.missionstatus.domain.readmodel.overview.MissionOverview;
import org.speckitty.missionstatus.testsupport.FixtureSpec;
import org.speckitty.missionstatus.testsupport.Rows;

/**
 * A ledger whose last terminated line is blank. The served cursor is an {@code event_id} (Q-6), so it is the last row's; a blank line has
 * none. The internal position after the ledger's terminated lines still ends with the blank line: its invariant is the digest of THAT
 * line (a bare newline), as the tail reader of the CLI computes it ({@code {"a":1}\n\n}, 9 bytes):
 *
 * <pre>
 * sha256('{"a":1}\n') = e346432021b04179518d9614f3560ccd71354a4ee101ddcb893d6959a9d6301c
 * sha256('\n')        = 01ba4719c80b6fe911b091a7c05124b64eeece964e09c058ef8f9805daca546b
 * </pre>
 */
class BlankFinalLineCursorTest {

  private static final String BLANK_LINE_DIGEST = "01ba4719c80b6fe911b091a7c05124b64eeece964e09c058ef8f9805daca546b";

  private static final String ROW_THEN_BLANK = "{\"a\":1}\n\n";
  private static final String ROW_DIGEST = "e346432021b04179518d9614f3560ccd71354a4ee101ddcb893d6959a9d6301c";

  private static Fx fx() {
    return new Fx(FixtureSpec.of(Fx.mission("alpha", Rows.ALPHA_ID, StreamFx.CREATED, ledger())));
  }

  private static String ledger() {
    return StreamFx.alphaHistory() + "\n";
  }

  private static long size() {
    return ledger().getBytes(StandardCharsets.UTF_8).length;
  }

  @Test
  void theOraclesDigestsAreTheDigestsOfTheTwoLinesOfTheOracleLedger() {
    assertThat(org.speckitty.missionstatus.testsupport.Sha256.hex("{\"a\":1}\n".getBytes(StandardCharsets.UTF_8))).isEqualTo(ROW_DIGEST);
    assertThat(org.speckitty.missionstatus.testsupport.Sha256.hex("\n".getBytes(StandardCharsets.UTF_8))).isEqualTo(BLANK_LINE_DIGEST);
    assertThat(ROW_THEN_BLANK.getBytes(StandardCharsets.UTF_8)).hasSize(9);
  }

  @Test
  void theOverviewCursorOfALedgerEndingInABlankLineIsTheEventIdOfTheLastRow() {
    Fx fx = fx();

    MissionOverview alpha = fx.service.missions(new PageRequest(null, null)).items().getFirst();

    assertThat(alpha.streamCursor()).as("Q-6: a blank line has no event_id").isEqualTo(Rows.id(3));
    assertThat(alpha.transitionCount()).as("a blank line is not an event").isEqualTo(2);
  }

  @Test
  void aResumeFromTheOverviewCursorReplaysNothingAndGoesOnFromTheEndOfTheLedger() {
    Fx fx = fx();
    String cursor = fx.service.missions(new PageRequest(null, null)).items().getFirst().streamCursor();

    ChangeBatch accepted = fx.service.changesSince(Directories.scope(ALPHA), Optional.of(cursor));

    assertThat(accepted.changes()).isEmpty();
    assertThat(accepted.reset()).isFalse();
    assertThat(accepted.cursor()).as("the internal position is past the blank line").isEqualTo(new StreamCursor(size(), BLANK_LINE_DIGEST));
  }

  @Test
  void aStreamOpenedOverALedgerEndingInABlankLineSeesTheNextRowAndNoTruncation() {
    Fx fx = fx();
    String row = Rows.status(Rows.id(4), Fx.T2, "WP01", "in_progress", "for_review");
    try (Subscription scoped = fx.service.subscribe(Directories.scope(ALPHA), Optional.empty());
        Subscription unscoped = fx.service.subscribe(StreamScope.all(), Optional.empty());
        Subscription resumed = fx.service.subscribe(Directories.scope(ALPHA), Optional.of(Rows.id(3)))) {
      fx.source.appendLedger("alpha", row);
      fx.executor.tick();

      for (Subscription subscription : java.util.List.of(scoped, unscoped, resumed)) {
        var signals = StreamFx.drain(subscription);
        assertThat(signals).noneMatch(signal -> signal instanceof StreamSignal.Truncated);
        var changes = StreamFx.changes(signals);
        assertThat(StreamFx.eventIds(changes)).containsExactly(Rows.id(4));
        assertThat(changes.getFirst().cursor()).isEqualTo(StreamFx.cursorAfter(ledger() + row, 5));
      }
      fx.clock.advance(Duration.ofSeconds(2));
      fx.executor.tick();
      assertThat(StreamFx.drain(scoped)).isEmpty();
    }
    assertThat(fx.handles.diagnostics()).isEmpty();
  }
}
