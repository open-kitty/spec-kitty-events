package org.speckitty.missionstatus.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The production mapper emits generated models in the canonical member order (sorted, not creator-first) with required-nullable
 * members as an explicit null (research.md, spike record T005 criteria 2 and 3).
 */
class MissionStatusApplicationJsonTest {

  private final JsonMapper mapper = MissionStatusApplicationJson.mapper();

  @Test
  void writesMembersSortedAlphabeticallyWithExplicitNulls() throws Exception {
    java.util.Map<String, Object> wp = new java.util.LinkedHashMap<>();
    wp.put("wpId", "WP09");
    wp.put("state", null);
    wp.put("lastTransition", null);
    wp.put("review", null);
    wp.put("forceCount", 0);

    String json = mapper.writeValueAsString(wp);

    JsonNode tree = mapper.readTree(json);
    List<String> names = new ArrayList<>();
    tree.propertyNames().forEach(names::add);
    assertThat(names).isSorted().hasSize(5);
    assertThat(tree.get("state").isNull()).isTrue();
    assertThat(tree.get("lastTransition").isNull()).isTrue();
    assertThat(json).doesNotContain(" ").doesNotContain("\n");
  }

  @Test
  void writesNonAsciiTextAsUtf8WithoutEscaping() throws Exception {
    // Built from code points so the source file stays ASCII (javac's source encoding is platform dependent on some runners).
    String text = new String(Character.toChars(0xE9)) + new String(Character.toChars(0x2615));
    java.util.Map<String, Object> wp = java.util.Map.of("wpId", "WP01", "state", text);

    assertThat(mapper.writeValueAsString(wp)).contains(text);
  }
}
