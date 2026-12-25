package org.speckitty.missionstatus.adapter.in.http.contract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.charset.StandardCharsets;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.speckitty.missionstatus.adapter.in.http.model.MissionOverviewPage;
import org.speckitty.missionstatus.adapter.in.http.model.WorkPackageSummary;
import org.speckitty.missionstatus.config.MissionStatusApplicationJson;
import org.speckitty.missionstatus.testsupport.CanonicalJson;
import org.speckitty.missionstatus.testsupport.ConformanceTree;
import org.speckitty.missionstatus.testsupport.ConformanceTree.TreeFixture;
import org.speckitty.missionstatus.testsupport.GoldenComparison;
import tools.jackson.databind.json.JsonMapper;

/**
 * The Jackson contract (WP10 T056 step 3, NFR-005, DD-72): the production mapper writes a required-nullable member as an explicit
 * {@code null}, in canonical member order and non-ASCII as UTF-8, so that every committed golden document round-trips through the
 * generated models to the same bytes.
 */
class JacksonContractTest {

  private final JsonMapper mapper = MissionStatusApplicationJson.mapper();

  static Stream<TreeFixture> fixtures() {
    return ConformanceTree.fixtures().stream().filter(f -> f.parity().equals(ConformanceTree.PARITY_GOLDEN)).filter(f -> !f.javaOnly());
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("fixtures")
  void everyGoldenDocumentRoundTripsThroughTheGeneratedModelsToTheSameBytes(TreeFixture fixture) {
    byte[] golden = ConformanceTree.golden(fixture, ConformanceTree.MISSIONS_GOLDEN);
    // a refusal golden has no document to round-trip; the golden routes test covers it
    assumeTrue(GoldenComparison.refusalException(golden) == null);
    Object model = mapper.readValue(golden, MissionOverviewPage.class);
    byte[] written = (mapper.writeValueAsString(model) + "\n").getBytes(StandardCharsets.UTF_8);
    CanonicalJson.assertBodyEqualsGolden(written, golden);
  }

  @Test
  void theGoldenSetHoldsStatesUnderADefinition() {
    // the goldens' non-ASCII text came from meta.json, which is no longer read (#418); nonAsciiTextIsWrittenAsUtf8 keeps that case
    String all = fixtures().map(f -> new String(ConformanceTree.golden(f, ConformanceTree.MISSIONS_GOLDEN), StandardCharsets.UTF_8)).collect(java.util.stream.Collectors.joining());
    assertThat(all).contains("\"definition\":{\"definitionRef\"");
  }

  @Test
  void aRequiredNullableMemberIsWrittenAsAnExplicitNull() {
    WorkPackageSummary wp = new WorkPackageSummary("WP09", null, null, null, null);
    assertThat(mapper.writeValueAsString(wp)).isEqualTo("{\"definition\":null,\"lastEventId\":null,\"lastTransitionAt\":null,\"state\":null,\"wpId\":\"WP09\"}");
  }

  @Test
  void aMapperThatOmitsNullsIsNotTheCanonicalForm() {
    JsonMapper omitting = mapper.rebuild().changeDefaultPropertyInclusion(i -> i.withValueInclusion(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)).build();
    WorkPackageSummary wp = new WorkPackageSummary("WP09", null, null, null, null);
    assertThat(omitting.writeValueAsString(wp)).isNotEqualTo(mapper.writeValueAsString(wp));
  }

  @Test
  void nonAsciiTextIsWrittenAsUtf8() {
    String text = new String(Character.toChars(0xE9)) + new String(Character.toChars(0x2615)) + new String(Character.toChars(0x65E5));
    assertThat(mapper.writeValueAsString(new WorkPackageSummary("WP01", text, null, null, null))).contains("\"state\":\"" + text + "\"");
  }
}
