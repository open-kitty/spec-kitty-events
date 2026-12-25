package org.speckitty.commandcli.domain.authority;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The two form rules of a referenced row against the package's own answers ({@code diary.open_state_name} and
 * {@code diary.DefinitionRef.from_dict}, checked with the package for each value below).
 */
class OpenNamesTest {
  @Test
  void anOpenStateNameIsAnyNonEmptyStringWithoutWhitespaceOrANonPrintableCharacter() {
    for (String name : List.of("accepted", "under_review-2", "é", "👍")) {
      assertThat(OpenNames.stateName(name)).as(name).isTrue();
    }
    for (Object refused : java.util.Arrays.asList("", "a b", "a\tb", "a\u00adb", "a\u00a0b", "a\u2028", "\ud800", 3, null)) {
      assertThat(OpenNames.stateName(refused)).as(String.valueOf(refused)).isFalse();
    }
  }

  /**
   * Every code point {@code str.isspace} accepts (CPython 3.13, which agrees with the package's {@code WHITESPACE} class code point for
   * code point) is refused inside a name; the ASCII space among them is printable, so the whitespace rule alone refuses it.
   */
  @Test
  void everyCodePointPythonReadsAsWhitespaceIsRefusedInAName() {
    int[] isspace = {0x09, 0x0a, 0x0b, 0x0c, 0x0d, 0x1c, 0x1d, 0x1e, 0x1f, 0x20, 0x85, 0xa0, 0x1680, 0x2000, 0x2001, 0x2002, 0x2003, 0x2004,
        0x2005, 0x2006, 0x2007, 0x2008, 0x2009, 0x200a, 0x2028, 0x2029, 0x202f, 0x205f, 0x3000};
    for (int point : isspace) {
      String name = "in" + Character.toString(point) + "review";
      assertThat(OpenNames.stateName(name)).as("U+%04X", point).isFalse();
    }
    // names the package accepts that no lifecycle of 12.x knew: the form is the only rule (#382)
    for (String name : List.of("drafted", "skipped", "uninitialized", "Done", "in_review")) {
      assertThat(OpenNames.stateName(name)).as(name).isTrue();
    }
  }

  @Test
  void aDefinitionIsExactlyThreePrintableStringsWithoutSurroundingWhitespace() {
    assertThat(OpenNames.definition(definition("r"))).isTrue();
    assertThat(OpenNames.definition(definition("a b"))).as("inner space").isTrue();
    for (String revision : List.of("", " r", "r ", "r\u00ad")) {
      assertThat(OpenNames.definition(definition(revision))).as(revision).isFalse();
    }
    Map<String, Object> numeric = definition("r");
    numeric.put("revision", 1);
    assertThat(OpenNames.definition(numeric)).isFalse();
    Map<String, Object> extra = definition("r");
    extra.put("x", "y");
    assertThat(OpenNames.definition(extra)).isFalse();
    Map<String, Object> renamed = new HashMap<>(definition("r"));
    renamed.remove("revision");
    renamed.put("fingerprint", "r");
    assertThat(OpenNames.definition(renamed)).as("three keys, one of them wrong").isFalse();
    renamed.remove("fingerprint");
    assertThat(OpenNames.definition(renamed)).as("missing").isFalse();
    assertThat(OpenNames.definition(List.of("l"))).isFalse();
  }

  private static Map<String, Object> definition(String revision) {
    Map<String, Object> definition = new LinkedHashMap<>();
    definition.put("lifecycle_id", "l");
    definition.put("definition_ref", "d");
    definition.put("revision", revision);
    return definition;
  }
}
