package org.speckitty.commandcli.adapter.in.http.operations;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.speckitty.commandcli.application.write.WriteOutcome;
import tools.jackson.databind.json.JsonMapper;

/**
 * Contract-valid, reflection-free acknowledgements (FR-037): the ids only, so the first answer, a completing answer and a replay are
 * byte-identical whatever this request appended.
 */
class AckBodyTest {
  private static final String ID = "01J6XW9KQT7M0YB3N4R5CQZ2EY";
  private static final String NEXT = "01J6XW9KQT7M0YB3N4R5CQZ2EZ";
  private final JsonMapper mapper = JsonMapper.builder().build();

  @Test
  void aUnitIsAcknowledgedWithItsIdsAlone() {
    String first = text(new WriteOutcome.Acked(List.of(new WriteOutcome.UnitAck(List.of(ID, NEXT))), false, 2));
    String completing = text(new WriteOutcome.Acked(List.of(new WriteOutcome.UnitAck(List.of(ID, NEXT))), false, 1));
    String replay = text(new WriteOutcome.Acked(List.of(new WriteOutcome.UnitAck(List.of(ID, NEXT))), false, 0));

    assertThat(ContractSchemas.violations("DurabilityAck", first)).isEmpty();
    assertThat(first).isEqualTo("{\"eventIds\":[\"" + ID + "\",\"" + NEXT + "\"]}\n").isEqualTo(completing).isEqualTo(replay);
  }

  @Test
  void aBatchIsAcknowledgedUnitByUnit() {
    String json = text(new WriteOutcome.Acked(List.of(new WriteOutcome.UnitAck(List.of(ID)), new WriteOutcome.UnitAck(List.of(NEXT))), true, 2));

    assertThat(ContractSchemas.violations("BatchDurabilityAck", json)).isEmpty();
    assertThat(json).isEqualTo("{\"units\":[{\"eventIds\":[\"" + ID + "\"]},{\"eventIds\":[\"" + NEXT + "\"]}]}\n");
  }

  private String text(WriteOutcome.Acked ack) {
    return new String(AckBody.bytes(ack, mapper), StandardCharsets.UTF_8);
  }
}
