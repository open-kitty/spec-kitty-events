package org.speckitty.missionstatus.conformance.port;

import org.speckitty.missionstatus.testsupport.Directories;
import static org.assertj.core.api.Assertions.assertThat;
import static org.speckitty.missionstatus.testsupport.Rows.id;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import org.speckitty.missionstatus.application.query.port.in.dto.Change;
import org.speckitty.missionstatus.application.query.port.in.dto.ChangeBatch;
import org.speckitty.missionstatus.application.query.port.in.MissionStatusQuery;
import org.speckitty.missionstatus.application.query.port.in.dto.StreamScope;
import org.speckitty.missionstatus.domain.readmodel.cursor.StreamCursor;
import org.speckitty.missionstatus.domain.wire.StoredLine;
import org.speckitty.missionstatus.testsupport.FixtureSpec;
import org.speckitty.missionstatus.testsupport.PortFixtures;
import org.speckitty.missionstatus.testsupport.PortLevelTest;
import org.speckitty.missionstatus.testsupport.Rows;

/**
 * The port legs of AC-3g (an {@code event_id} resumes with exactly the forwarded rows after the line holding it, Q-6) and AC-3i (rows
 * appended in one write arrive as K changes in log order, each with the internal position after its own row). The position after row j
 * is computed here from the raw fixture text: the offset is the UTF-8 byte length of the first j rows and the invariant is the SHA-256 ({@link MessageDigest} directly) of the
 * last terminated row, so no expected cursor is read back from the code under test.
 */
public class Ac3ResumeAndBatchTest {

  private static final String T0 = "2026-09-01T10:00:00+00:00";
  private static final String T1 = "2026-09-01T10:05:00+00:00";

  /** Seven physical lines; line 5 (a blank line, no row and no fault, F0) is never forwarded, every stored row is. */
  private static List<String> rows() {
    return List.of(
        Rows.lifecycle(id(1), "MissionCreated", T0),
        Rows.status(id(2), T0, "WP01", "planned", "claimed"),
        Rows.annotation(id(3), T0, "WP01"),
        Rows.status(id(4), T1, "WP01", "claimed", "in_progress"),
        "\n",
        Rows.lifecycle(id(6), "SpecifyStarted", T1),
        Rows.status(id(7), T1, "WP01", "in_progress", "for_review"));
  }

  private static final List<Integer> FORWARDED = List.of(1, 2, 3, 4, 6, 7);

  private static String prefix(List<String> rows, int count) {
    return String.join("", rows.subList(0, count));
  }

  private static StreamCursor cursorAfterRow(List<String> rows, int count) {
    if (count == 0) {
      return StreamCursor.start();
    }
    try {
      byte[] last = rows.get(count - 1).getBytes(StandardCharsets.UTF_8);
      byte[] digest = MessageDigest.getInstance("SHA-256").digest(last);
      return new StreamCursor(prefix(rows, count).getBytes(StandardCharsets.UTF_8).length, HexFormat.of().formatHex(digest));
    } catch (NoSuchAlgorithmException impossible) {
      throw new AssertionError(impossible);
    }
  }

  private static String eventId(Change change) {
    return change.stored().eventId();
  }

  private static MissionStatusQuery over(String ledger) {
    return PortFixtures.open(FixtureSpec.of(PortFixtures.mission("resume", Rows.ALPHA_ID, PortFixtures.CREATED, ledger)));
  }

  @PortLevelTest("AC-3g/resume-after-k")
  public void anEventIdResumesWithTheForwardedRowsAfterTheLineHoldingIt() {
    List<String> rows = rows();
    MissionStatusQuery query = over(String.join("", rows));
    StreamScope scope = StreamScope.mission(PortFixtures.ALPHA);

    // After the row of id 3 and after the row of id 4 (the blank line 5 follows it): each resumes with the forwarded rows after it (Q-6).
    ChangeBatch afterThree = query.changesSince(scope, Optional.of(id(3)));
    assertThat(afterThree.changes()).extracting(Ac3ResumeAndBatchTest::eventId).containsExactly(id(4), id(6), id(7));
    assertThat(afterThree.changes()).extracting(Change::cursor).containsExactly(cursorAfterRow(rows, 4), cursorAfterRow(rows, 6), cursorAfterRow(rows, 7));
    assertThat(afterThree.cursor()).as("the internal position to resume from").isEqualTo(cursorAfterRow(rows, 7));
    ChangeBatch afterFour = query.changesSince(scope, Optional.of(id(4)));
    assertThat(afterFour.changes()).extracting(Ac3ResumeAndBatchTest::eventId).containsExactly(id(6), id(7));

    // After the first row: every forwarded row after it, none of the others, each with the position after its own physical row.
    ChangeBatch all = query.changesSince(scope, Optional.of(id(1)));
    List<StreamCursor> expected = new ArrayList<>();
    FORWARDED.subList(1, FORWARDED.size()).forEach(row -> expected.add(cursorAfterRow(rows, row)));
    assertThat(all.changes()).extracting(Ac3ResumeAndBatchTest::eventId).containsExactly(id(2), id(3), id(4), id(6), id(7));
    assertThat(all.changes()).extracting(Change::cursor).containsExactlyElementsOf(expected);

    // At the tip: nothing replayed.
    ChangeBatch tip = query.changesSince(scope, Optional.of(id(7)));
    assertThat(tip.changes()).isEmpty();
    assertThat(tip.reset()).isFalse();
  }

  @PortLevelTest("AC-3g/resume-unknown-id")
  public void anEventIdTheLedgerDoesNotHoldIsAReset() {
    MissionStatusQuery query = over(String.join("", rows()));

    ChangeBatch batch = query.changesSince(StreamScope.mission(PortFixtures.ALPHA), Optional.of(id(5)));

    assertThat(batch.reset()).as("line 5 is blank: the ledger holds no row of id 5 (Q-6)").isTrue();
    assertThat(batch.changes()).isEmpty();
  }

  @PortLevelTest("AC-3g/resume-after-duplicate")
  public void aResumeFromAnIdThatTwoLinesHoldResumesAfterTheLastOfThem() {
    List<String> rows = new ArrayList<>(rows());
    rows.add(rows.get(2)); // a JCS-equal duplicate of the row of id 3, as line 8
    rows.add(Rows.status(id(9), T1, "WP02", "planned", "claimed"));
    MissionStatusQuery query = over(String.join("", rows));

    ChangeBatch batch = query.changesSince(StreamScope.mission(PortFixtures.ALPHA), Optional.of(id(3)));

    assertThat(batch.changes()).extracting(Ac3ResumeAndBatchTest::eventId).containsExactly(id(9));
  }

  @PortLevelTest("AC-3g/resume-from-zero-ulid")
  public void theZeroUlidResumesWithEveryForwardedRowFromTheStart() {
    // Q-7: the all-zero ULID is the point before every row, never looked up; whatever the ledger holds, no reset
    List<String> rows = rows();
    MissionStatusQuery query = over(String.join("", rows));

    ChangeBatch batch = query.changesSince(StreamScope.mission(PortFixtures.ALPHA), Optional.of("00000000000000000000000000"));

    List<StreamCursor> expected = new ArrayList<>();
    FORWARDED.forEach(row -> expected.add(cursorAfterRow(rows, row)));
    assertThat(batch.reset()).isFalse();
    assertThat(batch.changes()).extracting(Ac3ResumeAndBatchTest::eventId).containsExactly(id(1), id(2), id(3), id(4), id(6), id(7));
    assertThat(batch.changes()).extracting(Change::cursor).containsExactlyElementsOf(expected);
    assertThat(batch.cursor()).isEqualTo(cursorAfterRow(rows, 7));

    ChangeBatch empty = over(null).changesSince(StreamScope.mission(PortFixtures.ALPHA), Optional.of("00000000000000000000000000"));
    assertThat(empty.reset()).as("an empty ledger: nothing yet, and no reset").isFalse();
    assertThat(empty.changes()).isEmpty();
  }

  @PortLevelTest("AC-3g/no-cursor-live-only")
  public void noCursorReceivesNoneOfTheExistingRows() {
    List<String> rows = rows();
    MissionStatusQuery query = over(String.join("", rows));

    ChangeBatch batch = query.changesSince(StreamScope.mission(PortFixtures.ALPHA), Optional.empty());

    assertThat(batch.changes()).as("a connection without a cursor is live only").isEmpty();
    assertThat(batch.cursor()).as("it starts at the current tip").isEqualTo(cursorAfterRow(rows, 7));
  }

  @PortLevelTest("AC-3i/batch-order")
  public void rowsAppendedInOneWriteArriveInLogOrderEachWithItsOwnCursor() {
    List<String> rows = rows();
    MissionStatusQuery query = over(String.join("", rows));

    // rows 1 to 3 are on disk when the burst of rows 4 to 7 is written in one write; the client resumes from the id of row 3
    ChangeBatch batch = query.changesSince(StreamScope.mission(PortFixtures.ALPHA), Optional.of(id(3)));

    assertThat(batch.changes()).extracting(Ac3ResumeAndBatchTest::eventId).as("K forwarded rows, in log order, none missing or repeated").containsExactly(id(4), id(6), id(7));
    assertThat(batch.changes()).extracting(Change::cursor).containsExactly(cursorAfterRow(rows, 4), cursorAfterRow(rows, 6), cursorAfterRow(rows, 7));
    assertThat(batch.changes()).extracting(Change::cursor).doesNotHaveDuplicates();
  }
}
