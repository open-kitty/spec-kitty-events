package org.speckitty.missionstatus.domain.wire;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** Numbers as ECMAScript writes them (RFC 8785 section 3.2.2.3): the library and the in-repo fallback against Node's output. */
class Es6NumbersTest {

  @Test
  void theSampleIsTheOneTheReadmeDescribes() {
    assertThat(JcsConformance.es6SampleSize()).isEqualTo(4027);
  }

  @Test
  void theLibraryAgreesWithEcmaScriptOnTheSample() {
    assertThat(JcsConformance.es6Mismatches(Es6Numbers::format)).isEmpty();
  }

  @Test
  void theInRepoFallbackAgreesWithEcmaScriptOnTheSample() {
    assertThat(JcsConformance.es6Mismatches(Es6Numbers::formatInRepo)).isEmpty();
  }

  @Test
  void theSmallestValueIsFiveNotFourPointNine() {
    assertThat(Double.toString(Double.MIN_VALUE)).isEqualTo("4.9E-324");
    assertThat(Es6Numbers.formatInRepo(Double.MIN_VALUE)).isEqualTo("5e-324");
    assertThat(Es6Numbers.format(-Double.MIN_VALUE)).isEqualTo("-5e-324");
  }

  @Test
  void negativeZeroIsZero() {
    assertThat(Es6Numbers.format(-0.0)).isEqualTo("0");
    assertThat(Es6Numbers.formatInRepo(-0.0)).isEqualTo("0");
  }

  @Test
  void aNonFiniteValueHasNoForm() {
    assertThatThrownBy(() -> Es6Numbers.format(Double.NaN)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> Es6Numbers.formatInRepo(Double.POSITIVE_INFINITY)).isInstanceOf(IllegalArgumentException.class);
  }
}
