package org.speckitty.commandcli.adapter.in.http.operations;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.speckitty.commandcli.adapter.in.http.edge.RawClient;
import tools.jackson.databind.json.JsonMapper;

/**
 * Q-5: every write carries the client's {@code Sent-At}, stored as the {@code sent_at} of each line it appends and compared with nothing. A
 * missing or malformed value is 400 REQUEST_MALFORMED and nothing is written; a retry under a key is recognised whatever its own
 * {@code Sent-At}, and the lines it finds stored keep the first attempt's.
 */
class SentAtHttpTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  @Test
  void aWriteWithoutASentAtOrWithOneNotOfItsFormIsRefusedOnEveryRouteAndWritesNothing() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      byte[] before = Files.exists(rig.log()) ? Files.readAllBytes(rig.log()) : null;
      String unit = WriteRig.unit(WriteRig.claimRow("01J6XW9KQT7M0YB3N4R5CQZ2F1"));
      List<String[]> cases = List.of(new String[] {"unit", unit}, new String[] {"batch", WriteRig.batch(unit)},
          new String[] {"mission-rows", MissionRows.body(MissionRows.issued(null, "assess"))});
      for (String[] write : cases) {
        for (String sentAt : List.of("Sent-At:", "Sent-At: 2026-12-26T10:00:01Z", "Sent-At: yesterday")) {
          RawClient.Reply reply = rig.postMission(WriteRig.MISSION, write[0], write[1], sentAt);
          assertThat(reply.status()).as(write[0] + " " + sentAt).isEqualTo(400);
          assertThat(JSON.readTree(reply.body()).get("code").asString()).isEqualTo("REQUEST_MALFORMED");
        }
      }
      assertThat(Files.exists(rig.log()) ? Files.readAllBytes(rig.log()) : null).as("nothing is written").isEqualTo(before);
    }
  }

  @Test
  void theSentAtIsStoredAsSentAndARetryUnderTheKeyIsRecognisedWhateverItsOwn() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      String unit = WriteRig.unit(WriteRig.claimRow("01J6XW9KQT7M0YB3N4R5CQZ2F1"));
      RawClient.Reply first = rig.postMission(WriteRig.MISSION, "unit", unit, "Idempotency-Key: k-1", "Sent-At: 2026-12-26T10:00:01.5+00:00");
      assertThat(first.status()).isEqualTo(201);
      String ledger = Files.readString(rig.log());
      assertThat(ledger).contains("\"sent_at\":\"2026-12-26T10:00:01.5+00:00\"");

      RawClient.Reply retry = rig.postMission(WriteRig.MISSION, "unit", unit, "Idempotency-Key: k-1", "Sent-At: 2026-12-27T08:00:00+00:00");
      assertThat(retry.status()).isEqualTo(201);
      assertThat(retry.body()).as("the retry is answered as the first write").isEqualTo(first.body());
      assertThat(Files.readString(rig.log())).as("nothing appended; the stored lines keep the first Sent-At").isEqualTo(ledger);
    }
  }
}
