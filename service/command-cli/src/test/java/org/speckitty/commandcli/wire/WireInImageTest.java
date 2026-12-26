package org.speckitty.commandcli.wire;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.speckitty.missionstatus.domain.wire.Es6Numbers;
import org.speckitty.missionstatus.domain.wire.JcsConformance;
import org.speckitty.missionstatus.domain.wire.WireJson;

/**
 * The wire rules inside the write service's native image (FR-023, FR-024, SC-005): tagged {@code native}, so it runs on the JVM in
 * {@code nativeTagJvmTest} and in the image through {@code nativeTest}, over the same data domain-model's tests use.
 */
@Tag("native")
class WireInImageTest {

  @Test
  void theRfc8785VectorsCanonicaliseByteForByte() {
    assertThat(JcsConformance.vectorMismatches()).isEmpty();
  }

  @Test
  void numbersAgreeWithEcmaScriptOnTheSample() {
    assertThat(JcsConformance.es6SampleSize()).isPositive();
    assertThat(JcsConformance.es6Mismatches(Es6Numbers::format)).isEmpty();
  }

  @Test
  void duplicateNamesNonFiniteNumbersAndLoneSurrogatesAreRefused() {
    for (String text : new String[] {"{\"a\":1,\"a\":1}", "[NaN]", "[1e400]", "[\"\\ud800\"]", "[9007199254740992]"}) {
      assertThatThrownBy(() -> WireJson.parse(text)).isInstanceOf(WireJson.Refused.class);
    }
  }
}
