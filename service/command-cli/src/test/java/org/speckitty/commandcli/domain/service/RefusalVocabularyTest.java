package org.speckitty.commandcli.domain.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.speckitty.commandcli.adapter.in.http.edge.RefusalBody;
import org.speckitty.commandcli.adapter.in.http.operations.ContractSchemas;
import tools.jackson.databind.json.JsonMapper;

/** The refusal vocabulary and its contract bindings, read from the split mission-write schemas. */
class RefusalVocabularyTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  @Test
  void everyCodeIsAContractCodeWithTheStatusWriteRefusalBindsIt() {
    List<String> contractCodes = ContractSchemas.constants("WriteRefusalCode");
    assertThat(Arrays.stream(RefusalCode.values()).map(Enum::name)).allMatch(contractCodes::contains);
    for (RefusalCode code : RefusalCode.values()) {
      String valid = body(RefusalBody.of(code).bytes(JSON));
      assertThat(ContractSchemas.violations("WriteRefusal", valid)).as(code.name()).isEmpty();
      String wrongStatus = "{\"code\":\"" + code.name() + "\",\"status\":" + (code.status() == 500 ? 501 : 500) + ",\"title\":\"x\"}";
      assertThat(ContractSchemas.violations("WriteRefusal", wrongStatus)).as(code.name() + " with another status").isNotEmpty();
    }
  }

  @Test
  void everyReasonIsOneOfTheContractsReasonsBoundToTransitionRejected() {
    List<String> contractReasons = ContractSchemas.constants("WriteRefusalReason");
    assertThat(Arrays.stream(RefusalReason.values()).map(RefusalReason::value))
        .containsExactlyInAnyOrderElementsOf(contractReasons);
    for (RefusalReason reason : RefusalReason.values()) {
      RefusalCode expectedCode = RefusalCode.TRANSITION_REJECTED;
      assertThat(reason.code()).as(reason.value()).isEqualTo(expectedCode);
      RefusalBody refusal = RefusalBody.of(expectedCode, "A fixed detail.").withReason(reason.value());
      assertThat(ContractSchemas.violations("WriteRefusal", body(refusal.bytes(JSON)))).as(reason.value()).isEmpty();
      RefusalBody misplaced = RefusalBody.of(RefusalCode.REQUEST_MALFORMED, "A fixed detail.").withReason(reason.value());
      assertThat(ContractSchemas.violations("WriteRefusal", body(misplaced.bytes(JSON)))).as("a reason binds the code").isNotEmpty();
    }
  }

  private static String body(byte[] bytes) {
    return new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
  }
}
