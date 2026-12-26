package org.speckitty.missionstatus.domain.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The common members of a fact row as the contract types them (#436): the actor record, the event id, the instant and the identifier. */
class FactFormTest {

  private static Map<String, Object> actor() {
    Map<String, Object> actor = new HashMap<>();
    actor.put("role", "implementer");
    actor.put("profile", null);
    actor.put("tool", "claude");
    actor.put("model", null);
    return actor;
  }

  @Test
  void anActorRecordHasTheFourMembersOrThoseAndAProfileSourceOfTheWritersVocabulary() {
    assertThat(FactForm.structuredActor(actor())).isTrue();
    Map<String, Object> withSource = actor();
    withSource.put("profile_source", "a-source-of-a-later-writer");
    assertThat(FactForm.structuredActor(withSource)).as("profile_source is open and not paired with profile").isTrue();

    Map<String, Object> extra = actor();
    extra.put("handle", "x");
    Map<String, Object> notText = actor();
    notText.put("tool", 7);
    assertThat(FactForm.structuredActor(extra)).isFalse();
    assertThat(FactForm.structuredActor(notText)).isFalse();
    assertThat(FactForm.structuredActor("claude")).isFalse();
  }

  @Test
  void theScalarFormsRefuseOtherTypesAndShapes() {
    assertThat(FactForm.ulid("01JQPFT0000000000000000F01")).isTrue();
    assertThat(FactForm.ulid("01JQPFT0000000000000000O01")).as("O is not in the ULID alphabet").isFalse();
    assertThat(FactForm.ulid(1)).isFalse();
    assertThat(FactForm.instant("2026-12-24T10:00:00.5+01:00")).isTrue();
    assertThat(FactForm.instant("2026-12-24T10:00:00")).as("no offset").isFalse();
    assertThat(FactForm.instant(null)).isFalse();
    assertThat(FactForm.identifier("WP01")).isTrue();
    assertThat(FactForm.identifier("WP 01")).isFalse();
    assertThat(FactForm.identifier(false)).isFalse();
  }
}
