package org.speckitty.missionstatus.adapter.in.http.contract;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.speckitty.missionstatus.testsupport.FilesystemFixtureFactory;
import org.speckitty.missionstatus.testsupport.FixtureSpec;
import org.speckitty.missionstatus.testsupport.http.HttpHarness;
import org.speckitty.missionstatus.testsupport.http.RawClient;

/**
 * The launcher's routes (spec-kitty-events#434), which the service-launch contract holds for both services (#436): the handshake and the
 * health validate against its schemas, and a request without the token gets the 401 every operation declares (the shared Problem, code
 * {@code token_invalid}), the launch routes' and the served contract's alike. The served contract no longer lists the launch routes.
 */
class ServiceRoutesContractTest {

  private final ContractValidator served = ContractValidator.fromClasspath();
  private final ContractValidator launch = LaunchContract.validator();

  @Test
  void theHandshakeTheHealthAndTheTokenRefusalValidateAgainstTheContract() {
    try (HttpHarness server = HttpHarness.startWired(FilesystemFixtureFactory.fromSpec(FixtureSpec.of()).root())) {
      HttpHarness.Response handshake = server.get("/api/v1/handshake");
      assertThat(handshake.status()).isEqualTo(200);
      assertThat(launch.validate(launch.responseSchema("/handshake", "200", "application/json"), handshake.text())).isEmpty();

      HttpHarness.Response health = server.get("/api/v1/health");
      assertThat(health.status()).isEqualTo(200);
      assertThat(launch.validate(launch.responseSchema("/health", "200", "application/json"), health.text())).isEmpty();

      RawClient.Reply refused = server.raw("GET /api/v1/missions HTTP/1.1\r\nHost: " + server.host() + "\r\nAuthorization: Bearer nope\r\nConnection: close\r\n\r\n");
      assertThat(refused.status()).isEqualTo(401);
      String body = refused.text().substring(refused.text().indexOf("\r\n\r\n") + 4);
      assertThat(served.validate(served.responseSchema("/missions", "401", "application/problem+json"), body)).as("/missions").isEmpty();
      for (String path : new String[] {"/handshake", "/health"}) {
        assertThat(launch.validate(launch.responseSchema(path, "401", "application/problem+json"), body)).as(path).isEmpty();
      }
    }
  }

  @Test
  void theServedContractCarriesTheLedgerRoutesOnly() {
    for (String path : new String[] {"/handshake", "/health", "/shutdown"}) {
      assertThat(served.hasPath(path)).as("the served contract maps " + path).isFalse();
      assertThat(launch.hasPath(path)).as("service-launch maps " + path).isTrue();
    }
  }
}
