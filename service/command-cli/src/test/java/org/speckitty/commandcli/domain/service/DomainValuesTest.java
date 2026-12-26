package org.speckitty.commandcli.domain.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The vocabulary the write contract fixes: the protocol header and the refusal codes. The identity values of an instance (the instance id,
 * the root's identity, the token, the state) moved with the launcher to service-launcher (spec-kitty-events#434).
 */
@Tag("native")
class DomainValuesTest {

  @ParameterizedTest
  @ValueSource(strings = {"2"})
  void theProtocolHeaderAcceptsASupportedMajor(String header) {
    assertThat(ProtocolSupport.accepts(header)).isTrue();
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "0", "1", "3", "02", "+2", "-2", " 2", "2 ", "2.0", "two", "9999999999", "٢"})
  void theProtocolHeaderRefusesAnythingElse(String header) {
    assertThat(ProtocolSupport.accepts(header)).isFalse();
  }

  @Test
  void theProtocolDetailListsTheSupportedMajors() {
    assertThat(ProtocolSupport.accepts(null)).isFalse();
    assertThat(ProtocolSupport.supportedDetail()).isEqualTo("Supported protocol versions: 2.");
    assertThat(ProtocolSupport.SUPPORTED).containsExactly(2);
  }

  @Test
  void eachRefusalCodeCarriesTheStatusTheContractBindsIt() {
    assertThat(RefusalCode.REQUEST_REFUSED.status()).isEqualTo(403);
    assertThat(RefusalCode.WRITE_TOKEN_INVALID.status()).isEqualTo(401);
    assertThat(RefusalCode.PROTOCOL_VERSION_UNSUPPORTED.status()).isEqualTo(400);
    assertThat(RefusalCode.REQUEST_TOO_LARGE.status()).isEqualTo(413);
    assertThat(RefusalCode.REQUEST_MALFORMED.status()).isEqualTo(400);
    assertThat(RefusalCode.SERVICE_DRAINING.status()).isEqualTo(503);
    assertThat(RefusalCode.STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED.status()).isEqualTo(500);
    assertThat(RefusalCode.TRANSITION_REJECTED.status()).isEqualTo(409);
    assertThat(RefusalCode.MISSION_NOT_FOUND.status()).isEqualTo(404);
    assertThat(RefusalCode.STATUS_LOCK_HELD.status()).isEqualTo(409);
    assertThat(RefusalCode.IDEMPOTENCY_KEY_REUSED.status()).isEqualTo(422);
    assertThat(RefusalCode.SERVICE_BUSY.status()).isEqualTo(503);
    for (RefusalCode code : RefusalCode.values()) {
      assertThat(code.title()).isNotBlank();
    }
  }
}
