package org.speckitty.commandcli.application.write;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.speckitty.commandcli.adapter.out.statuslog.EventLogRowCodec;
import org.speckitty.commandcli.application.write.port.RowCodec;

/** The read-back of Mission-level rows before they are appended: each must decode to one flat Mission-level row of the Mission. */
class AppendVerifierTest {
  private static final String MISSION = "01J6XW9KQT7M0YB3N4R5CQZ2EX";
  private static final RowCodec CODEC = new EventLogRowCodec();

  @Test
  void aLineThatIsNoFlatRowOrNoRowOfTheMissionCannotBeReadBack() {
    RowCodec.DecodedLog empty = CODEC.decode(new byte[0]);
    byte[] stored = "{\"event_id\":\"01J6XW9KQT7M0YB3N4R5CQZ2EY\",\"row\":{}}\n".getBytes(StandardCharsets.UTF_8);
    byte[] two = "{\"a\":1}\n{\"b\":2}\n".getBytes(StandardCharsets.UTF_8);
    byte[] foreign = "{\"event_type\":\"MissionRunStarted\",\"payload\":{\"mission_id\":\"01J6XW9KQT7M0YB3N4R5CQZ2EY\"}}\n"
        .getBytes(StandardCharsets.UTF_8);

    for (byte[] line : List.of(stored, two, foreign)) {
      LedgerAppend.Unit unit = new LedgerAppend.Unit(0, null, List.of(), List.of(), List.of(line));
      assertThat(AppendVerifier.firstUnreadableMissionRow(CODEC, empty, unit, MISSION)).isZero();
    }
  }
}
