package org.speckitty.missionstatus.domain.readmodel.cursor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** The internal position of the change feed (Q-6: never served, so it has no text form). */
class StreamCursorTest {

  private static final String EMPTY_DIGEST = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";

  @Test
  void theStartCursorIsOffsetZeroWithTheEmptyDigest() {
    assertThat(StreamCursor.start().offset()).isZero();
    assertThat(StreamCursor.start().invariant()).isEqualTo(EMPTY_DIGEST);
    assertThat(org.speckitty.missionstatus.testsupport.Sha256.hex(new byte[0])).as("the digest of the empty input").isEqualTo(EMPTY_DIGEST);
  }

  @Test
  void aNegativeOffsetAndAMalformedInvariantAreRefused() {
    assertThatThrownBy(() -> new StreamCursor(-1, EMPTY_DIGEST)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new StreamCursor(1, "short")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new StreamCursor(1, EMPTY_DIGEST.toUpperCase(java.util.Locale.ROOT))).isInstanceOf(IllegalArgumentException.class);
  }
}
