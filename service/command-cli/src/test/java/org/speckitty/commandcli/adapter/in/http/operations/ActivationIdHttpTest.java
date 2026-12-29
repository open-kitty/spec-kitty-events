package org.speckitty.commandcli.adapter.in.http.operations;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.speckitty.commandcli.adapter.in.http.edge.RawClient;
import tools.jackson.databind.json.JsonMapper;

/**
 * spec-kitty-events#461: a write may carry the writer's {@code Activation-Id}, which identifies its project. It is stored as sent, as the
 * {@code activation_id} of every line the write appends to either of the Mission's ledgers, and compared with nothing.
 */
class ActivationIdHttpTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String UNIT = WriteRig.unitWithAnnotation(WriteRig.claimRow("01J6XW9KQT7M0YB3N4R5CQZ2F1"), "{\"agent\":\"claude\"}");
  private static final String MISSION_ROWS = MissionRows.body(MissionRows.issued(null, "assess"));

  /** One activation, a later one (a project established anew) and none: each line says what its own write said. */
  @Test
  void everyLineOfAWriteOnEitherLedgerCarriesTheIdTheWriteSentAndNoneWhenItSentNone() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      assertThat(rig.postMission(WriteRig.MISSION, "unit", UNIT, "Activation-Id: checkout-7").status()).isEqualTo(201);
      assertThat(rig.postMission(WriteRig.MISSION, "mission-rows", MISSION_ROWS, "Activation-Id: checkout-7").status()).isEqualTo(201);
      assertThat(rig.postMission(WriteRig.MISSION, "mission-rows", MissionRows.body(MissionRows.issued("assess", "report")),
          "Activation-Id: 0193d2f0-6a4e-7c11-9a77-2f1f5f0d9a10").status()).isEqualTo(201);
      assertThat(rig.postMission(WriteRig.MISSION, "mission-rows", MissionRows.body(MissionRows.issued("report", "assess"))).status()).isEqualTo(201);

      assertThat(activations(rig.log())).as("the seeded line, then the transition and its annotation").containsExactly(null, "checkout-7", "checkout-7");
      assertThat(activations(rig.missionLedger())).containsExactly("checkout-7", "0193d2f0-6a4e-7c11-9a77-2f1f5f0d9a10", null);
    }
  }

  /** Each route binds the header by itself, so each is written to: the batch, the annotation and the fact too. */
  @Test
  void everyOtherWorkPackageRouteStoresTheIdToo() throws Exception {
    String fact = WriteRig.factRow("x", "WP01", "contribution_boundary", "{\"contribution_id\":\"c-1\"}", null);
    try (WriteRig rig = WriteRig.start()) {
      assertThat(rig.postMission(WriteRig.MISSION, "batch", WriteRig.batch(UNIT), "Activation-Id: by-batch").status()).isEqualTo(201);
      assertThat(rig.postMission(WriteRig.MISSION, "annotation", WriteRig.annotationRow("x", "WP01", "later"), "Activation-Id: by-annotation").status())
          .isEqualTo(201);
      assertThat(rig.postMission(WriteRig.MISSION, "fact", fact, "Activation-Id: by-fact").status()).isEqualTo(201);

      assertThat(activations(rig.log())).containsExactly(null, "by-batch", "by-batch", "by-annotation", "by-fact");
    }
  }

  @Test
  void aRetryUnderTheKeyIsRecognisedWhateverItsOwnIdAndTheStoredLinesKeepTheFirst() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      RawClient.Reply first = rig.postMission(WriteRig.MISSION, "unit", UNIT, "Idempotency-Key: k-1", "Activation-Id: first");
      assertThat(first.status()).isEqualTo(201);
      String ledger = Files.readString(rig.log());
      for (String[] retry : List.of(new String[] {"Idempotency-Key: k-1", "Activation-Id: second"}, new String[] {"Idempotency-Key: k-1"})) {
        RawClient.Reply again = rig.postMission(WriteRig.MISSION, "unit", UNIT, retry);
        assertThat(again.status()).isEqualTo(201);
        assertThat(again.body()).isEqualTo(first.body());
      }
      assertThat(Files.readString(rig.log())).isEqualTo(ledger);
    }
  }

  @Test
  void anIdNotOfItsFormIsRefusedAndWritesNothing() throws Exception {
    try (WriteRig rig = WriteRig.start()) {
      String before = Files.readString(rig.log());
      for (List<String> headers : List.of(List.of("Activation-Id: two words"), List.of("Activation-Id: " + "a".repeat(129)), List.of("Activation-Id: "),
          List.of("Activation-Id: a", "Activation-Id: b"))) {
        for (String[] write : List.of(new String[] {"unit", UNIT}, new String[] {"mission-rows", MISSION_ROWS})) {
          RawClient.Reply reply = rig.postMission(WriteRig.MISSION, write[0], write[1], headers.toArray(String[]::new));
          assertThat(reply.status()).as(write[0] + " " + headers).isEqualTo(400);
          assertThat(JSON.readTree(reply.body()).get("code").asString()).isEqualTo("REQUEST_MALFORMED");
        }
      }
      assertThat(Files.readString(rig.log())).isEqualTo(before);
      assertThat(rig.missionLedger()).doesNotExist();
    }
  }

  /** The {@code activation_id} of each line of {@code ledger}, null where the line has none. */
  private static List<String> activations(Path ledger) throws Exception {
    List<String> ids = new java.util.ArrayList<>();
    for (String line : Files.readAllLines(ledger)) {
      var id = JSON.readTree(line).get("activation_id");
      ids.add(id == null ? null : id.asString());
    }
    return ids;
  }
}
