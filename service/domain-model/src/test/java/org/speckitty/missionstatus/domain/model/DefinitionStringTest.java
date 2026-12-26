package org.speckitty.missionstatus.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The strings of a {@code definition} as the read codec takes them, against the package's answers ({@code diary.definition_string}, each
 * value checked with the package): the rule both services share, so a row the write service accepts is a row the read service serves.
 */
class DefinitionStringTest {

  @Test
  void aDefinitionStringIsWhatThePackageAccepts() {
    for (String accepted : List.of("r", "a b", "r\u00ad", "a\u00a0b", "r\ufeff", "\u200br", "\u00e9", "\ud800")) {
      assertThat(DefinitionString.test(accepted)).as("accepted by the package: %s", accepted).isTrue();
    }
    for (Object refused : Arrays.asList("", " r", "r ", "\u00a0r", "r\u3000", "r\u0085", "a\u0007b", "a\u007fb", "a\u0090b", "a\u2028b", 1,
        null)) {
      assertThat(DefinitionString.test(refused)).as("refused by the package: %s", refused).isFalse();
    }
  }

  /** The read codec's definition: a soft hyphen in a revision no longer refuses the row's definition; a control still does. */
  @Test
  void theReadCodecTakesItsDefinitionsByTheSameRule() {
    assertThat(OperationalFactReader.definitionMembers(Map.of("lifecycle_id", "l", "definition_ref", "d", "revision", "r\u00ad")))
        .containsEntry("revision", "r\u00ad");
    assertThatThrownBy(() -> OperationalFactReader.definitionMembers(Map.of("lifecycle_id", "l", "definition_ref", "d", "revision", "r\u0085")))
        .isInstanceOf(OperationalFactReader.Unreadable.class);
  }
}
