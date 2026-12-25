package org.speckitty.missionstatus.spike.lockinterop;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/**
 * The lock-interop spike's log check ({@link AppendedLog}) on logs built here, so that every guarantee it reports is shown to catch the
 * failure it names. It needs no Python peer and runs in every {@code ./gradlew check}; the spike itself runs only in the
 * {@code lock-interop} job.
 */
class AppendedLogTest {
  private static final int JAVA = 9;

  /** A Python-shaped row: the peer's own shape, which the check never compares. */
  private static String pythonRow(int writer, int index) {
    return "{\"actor\": \"lock-interop-" + writer + "\", \"event_id\": \"" + SpikeRows.eventId(writer, index) + "\", \"to_lane\": \"claimed\"}";
  }

  private static final List<String> JAVA_ROWS = List.of(SpikeRows.render(JAVA, 0), SpikeRows.render(JAVA, 1));
  private static final List<String> INTERLEAVED =
      List.of(pythonRow(1, 0), JAVA_ROWS.get(0), pythonRow(2, 0), pythonRow(1, 1), JAVA_ROWS.get(1), pythonRow(2, 1));

  private static Map<Integer, List<String>> appended() {
    Map<Integer, List<String>> appended = new TreeMap<>();
    for (int writer : new int[] {1, 2, JAVA}) {
      appended.put(writer, List.of(SpikeRows.eventId(writer, 0), SpikeRows.eventId(writer, 1)));
    }
    return appended;
  }

  private static AppendedLog.Check check(String log) {
    return AppendedLog.check(log.getBytes(StandardCharsets.UTF_8), appended(), JAVA, JAVA_ROWS);
  }

  private static String log(List<String> lines) {
    return String.join("\n", lines) + "\n";
  }

  @Test
  void anInterleavedLogOfWholeLinesHolds() {
    AppendedLog.Check check = check(log(INTERLEAVED));
    assertThat(check.holds()).as(check.toString()).isTrue();
    assertThat(check.lines()).isEqualTo(6);
  }

  @Test
  void aTornOrMergedLineIsNotWhole() {
    String torn = log(INTERLEAVED).replace(pythonRow(2, 0) + "\n", pythonRow(2, 0).substring(0, 20) + "\n");
    assertThat(check(torn).wholeLines()).isFalse();
    String merged = log(INTERLEAVED).replace(pythonRow(2, 0) + "\n", pythonRow(2, 0));
    assertThat(check(merged).wholeLines()).as("two rows on one line").isFalse();
    String interleaved = log(INTERLEAVED).replace(pythonRow(2, 0), pythonRow(2, 0).substring(0, 30) + JAVA_ROWS.get(0).substring(30));
    assertThat(check(interleaved).holds()).as("bytes of two writers mixed in one line").isFalse();
  }

  @Test
  void aMissingFinalLineFeedOrACarriageReturnIsNotWhole() {
    String log = log(INTERLEAVED);
    assertThat(check(log.substring(0, log.length() - 1)).wholeLines()).isFalse();
    assertThat(check(log.replace("\n", "\r\n")).wholeLines()).isFalse();
  }

  @Test
  void aLostADuplicatedOrAnUnexpectedRowFailsEveryAppendOnce() {
    List<String> lost = new ArrayList<>(INTERLEAVED);
    lost.remove(pythonRow(1, 1));
    assertThat(check(log(lost)).everyAppendOnce()).as("lost").isFalse();
    List<String> duplicated = new ArrayList<>(INTERLEAVED);
    duplicated.add(pythonRow(2, 1));
    assertThat(check(log(duplicated)).everyAppendOnce()).as("duplicated").isFalse();
    List<String> unexpected = new ArrayList<>(INTERLEAVED);
    unexpected.add(pythonRow(3, 0));
    assertThat(check(log(unexpected)).everyAppendOnce()).as("unexpected").isFalse();
  }

  @Test
  void aWritersRowsOutOfItsAppendOrderFailWriterOrder() {
    List<String> swapped = new ArrayList<>(INTERLEAVED);
    swapped.set(0, pythonRow(1, 1));
    swapped.set(3, pythonRow(1, 0));
    AppendedLog.Check check = check(log(swapped));
    assertThat(check.writerOrderKept()).isFalse();
    assertThat(check.everyAppendOnce()).as("the same rows, once each").isTrue();
  }

  @Test
  void aJavaRowWhoseBytesChangedIsNotIntact() {
    String altered = log(INTERLEAVED).replace(JAVA_ROWS.get(1), JAVA_ROWS.get(1).replace("\"force\": false", "\"force\":false"));
    AppendedLog.Check check = check(altered);
    assertThat(check.javaRowsIntact()).isFalse();
    assertThat(check.wholeLines() && check.everyAppendOnce()).as("still a whole row with its id").isTrue();
  }
}
