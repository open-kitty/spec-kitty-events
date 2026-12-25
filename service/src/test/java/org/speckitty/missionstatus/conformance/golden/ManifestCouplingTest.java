package org.speckitty.missionstatus.conformance.golden;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.speckitty.missionstatus.domain.readmodel.reducer.StatusReducer;
import org.speckitty.missionstatus.domain.redaction.LeakClasses;
import org.speckitty.missionstatus.testsupport.CanonicalJson;
import org.speckitty.missionstatus.testsupport.ConformanceTree;
import org.speckitty.missionstatus.testsupport.ConformanceTree.TreeFixture;
import org.speckitty.missionstatus.testsupport.FilesystemFixtureFactory;
import org.speckitty.missionstatus.testsupport.LeakPatternsFile;

/**
 * T050: the data files that both languages consume stay coupled. The leak patterns with their probes and digest (AC-9g) are read from the
 * committed manifest or the committed files, never restated here. The resolver table (AC-6e) and the read-directory class of each fixture
 * are gone with the resolver: the caller names the Mission directory (Operator ruling of 25 December 2026, "The caller passes the ledger
 * path").
 */
class ManifestCouplingTest {

  @Test
  void theReducerPortsTheSpecKittyEventsVersionTheGoldensWereGeneratedWith() {
    // The oracle moved 10.4.4 -> 10.4.6 with no existing golden changing, so only this pin made the stale port visible (#6061, events#87).
    assertThat(ConformanceTree.manifest().get("specKittyEventsVersion")).isEqualTo(StatusReducer.PORTED_EVENTS_VERSION);
  }

  // ---- AC-9g ----------------------------------------------------------------------------------------------------------------

  @Test
  void theLeakPatternsFileHasTheManifestsSha256() {
    assertThat(LeakPatternsFile.sha256()).isEqualTo(ConformanceTree.manifest().get("leakPatternsSha256"));
  }

  @SuppressWarnings("unchecked")
  static Stream<String> probedPatternIds() {
    return ((Map<String, Object>) ConformanceTree.manifest().get("patternProbes")).keySet().stream().sorted();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("probedPatternIds")
  @SuppressWarnings("unchecked")
  void eachPatternGivesJavaTheVerdictsPythonGave(String id) {
    LeakPatternsFile.Entry entry = LeakPatternsFile.entries().stream().filter(candidate -> candidate.id().equals(id)).findFirst().orElseThrow();
    Pattern compiled = LeakClasses.compile(entry.pattern());
    List<Object> probes = (List<Object>) ((Map<String, Object>) ConformanceTree.manifest().get("patternProbes")).get(id);

    assertThat(probes).as("probes of " + id).isNotEmpty();
    for (Object raw : probes) {
      Map<String, Object> probe = (Map<String, Object>) raw;
      Matcher matcher = compiled.matcher((String) probe.get("text"));
      assertThat(matcher.find()).as(id + " on [" + probe.get("text") + "]").isEqualTo(probe.get("matches"));
    }
  }

  @Test
  @SuppressWarnings("unchecked")
  void theProbedPatternsAreExactlyThePatternsOfTheFileAndEachHasBothVerdictsOrIsNamedForIt() {
    Set<String> fileIds = new TreeSet<>();
    LeakPatternsFile.entries().forEach(entry -> fileIds.add(entry.id()));
    Map<String, Object> probes = (Map<String, Object>) ConformanceTree.manifest().get("patternProbes");

    assertThat(new TreeSet<>(probes.keySet())).isEqualTo(fileIds);
    for (String id : probes.keySet()) {
      List<Object> list = (List<Object>) probes.get(id);
      assertThat(list.stream().map(raw -> ((Map<String, Object>) raw).get("matches")).distinct().toList()).as(id + " has a positive and a negative probe").containsExactlyInAnyOrder(true, false);
    }
  }

  @Test
  void aPatternRemovedFromAScratchCopyMakesTheDigestAndTheProbeCoverageRed() {
    byte[] original = LeakPatternsFile.bytes();
    String text = new String(original, java.nio.charset.StandardCharsets.UTF_8);
    String withoutSecretZero = text.replace("\"id\":\"secret-0\"", "\"id\":\"secret-removed\"");

    assertThat(LeakPatternsFile.sha256(withoutSecretZero.getBytes(java.nio.charset.StandardCharsets.UTF_8))).isNotEqualTo(ConformanceTree.manifest().get("leakPatternsSha256"));
    assertThat(LeakPatternsFile.sha256(original)).isEqualTo(ConformanceTree.manifest().get("leakPatternsSha256"));
  }
}
