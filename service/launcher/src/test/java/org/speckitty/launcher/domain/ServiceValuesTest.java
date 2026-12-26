package org.speckitty.launcher.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.SecureRandom;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** The identity values of a service instance, both services' (moved from command-cli's DomainValuesTest, spec-kitty-events#434). */
@Tag("native")
class ServiceValuesTest {

  @Test
  void aMintedInstanceIdIsAUlidWhoseTimeIsTheGivenMillisecond() {
    InstanceId id = InstanceId.mint(0x0123_4567_89ABL, new SplittableRandom(7));

    assertThat(id.value()).matches(InstanceId.PATTERN);
    assertThat(id.value()).startsWith("014D2PF2DB"); // 0x0123456789AB in Crockford base 32, ten characters
    assertThat(id).hasToString(id.value());
  }

  @Test
  void anInstanceIdRefusesTextThatIsNotAUlidAndTimesOutsideItsRange() {
    assertThatThrownBy(() -> new InstanceId("01M694HJ0000000000000000AI")).isInstanceOf(IllegalArgumentException.class); // I is not Crockford
    assertThatThrownBy(() -> new InstanceId("short")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> InstanceId.mint(-1, new SplittableRandom())).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> InstanceId.mint(1L << 48, new SplittableRandom())).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void theRepositoryIdIsALowercaseHexSha256() {
    String hex = "6b4ca2db35cfaf43d6963005a8445402c4ea6f70b038086ad0d6decda64670c0";

    assertThat(new RepositoryId(hex).value()).isEqualTo(hex);
    assertThat(new RepositoryId(hex)).hasToString(hex);
    assertThatThrownBy(() -> new RepositoryId("ABC")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new RepositoryId(hex.toUpperCase())).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void aTokenIs43UrlSafeCharactersAndMatchesOnlyItself() {
    ServiceToken token = ServiceToken.mint(new SecureRandom());
    ServiceToken other = ServiceToken.mint(new SecureRandom());

    assertThat(token.reveal()).hasSize(43).matches("[A-Za-z0-9_-]{43}");
    assertThat(token.matches(token.reveal())).isTrue();
    assertThat(token.matches(other.reveal())).isFalse();
    assertThat(token.matches(token.reveal() + "x")).isFalse();
    assertThat(token.matches("")).isFalse();
    assertThat(token.matches(null)).isFalse();
    assertThat(token).isEqualTo(token).isNotEqualTo(other).isNotEqualTo("text");
    assertThat(token.hashCode()).isEqualTo(other.hashCode());
  }

  @Test
  void aTokenNeverShowsInItsTextForm() {
    ServiceToken token = ServiceToken.mint(new SecureRandom());

    assertThat(token.toString()).doesNotContain(token.reveal()).isEqualTo("ServiceToken[redacted]");
  }

  @Test
  void theServiceStateOnlyMovesForward() {
    assertThat(ServiceState.READY.canMoveTo(ServiceState.DRAINING)).isTrue();
    assertThat(ServiceState.DRAINING.canMoveTo(ServiceState.STOPPED)).isTrue();
    assertThat(ServiceState.READY.canMoveTo(ServiceState.STOPPED)).isTrue();
    assertThat(ServiceState.DRAINING.canMoveTo(ServiceState.READY)).isFalse();
    assertThat(ServiceState.DRAINING.canMoveTo(ServiceState.DRAINING)).isFalse();
    assertThat(ServiceState.READY.wireValue()).isEqualTo("ready");
    assertThat(ServiceState.DRAINING.wireValue()).isEqualTo("draining");
    assertThat(ServiceState.STOPPED.wireValue()).isEqualTo("draining");
  }
}
