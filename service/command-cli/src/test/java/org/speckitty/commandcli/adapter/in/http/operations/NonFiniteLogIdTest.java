package org.speckitty.commandcli.adapter.in.http.operations;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.speckitty.commandcli.adapter.in.http.edge.RawClient;
import tools.jackson.databind.json.JsonMapper;

/**
 * A prior transition whose {@code event_id} is a non-finite number (#231 item 4.17). The log decoder reads {@code NaN}, {@code Infinity}
 * and {@code 1e400} as doubles, which have no exact decimal key, so the fold cannot read the log: the write is refused 409 LEDGER_UNPARSEABLE
 * (spec-kitty-events#431: a complete line the reader refuses is corrected by hand) and nothing is written. A finite numeric id is no more
 * readable in an Events 13 log.
 */
class NonFiniteLogIdTest {
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String NEW_ID = "01J6XW9KQT7M0YB3N4R5CQZ2EY";

  private static String planned(String eventIdJson) {
    return WriteRig.priorPlannedLine().replace("\"event_id\": \"" + WriteRig.PRIOR_ID + "\"", "\"event_id\": " + eventIdJson);
  }

  @Test
  void aNonFiniteLogEventIdIsACodedRefusalAndTheLogIsUnchanged() throws Exception {
    for (String id : List.of("NaN", "Infinity", "1e400")) {
      try (WriteRig rig = WriteRig.start()) {
        String seeded = planned(id);
        rig.seedLog(seeded);
        RawClient.Reply reply = rig.post("unit", WriteRig.unit(WriteRig.claimRow(NEW_ID)));
        assertThat(reply.status()).as(id + ": " + reply.text()).isEqualTo(409);
        assertThat(JSON.readTree(reply.body()).get("code").asString()).as(id).isEqualTo("LEDGER_UNPARSEABLE");
        assertThat(rig.logText()).as(id).isEqualTo(seeded);
      }
    }
  }

  @Test
  void aFiniteNumericLogEventIdIsUnreadableInAnEvents13Log() throws Exception {
    // a transition row carries a string event_id (StatusEvent.from_dict for a row with a definition); 12.x numeric ids are not read
    try (WriteRig rig = WriteRig.start()) {
      String seeded = planned("5");
      rig.seedLog(seeded);
      RawClient.Reply reply = rig.post("unit", WriteRig.unit(WriteRig.claimRow(NEW_ID)));
      assertThat(reply.status()).as(reply.text()).isEqualTo(409);
      assertThat(JSON.readTree(reply.body()).get("code").asString()).isEqualTo("LEDGER_UNPARSEABLE");
      assertThat(rig.logText()).isEqualTo(seeded);
    }
  }
}
