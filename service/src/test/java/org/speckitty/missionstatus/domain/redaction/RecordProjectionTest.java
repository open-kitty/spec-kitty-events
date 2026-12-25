package org.speckitty.missionstatus.domain.redaction;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.speckitty.missionstatus.domain.model.Actor;
import org.speckitty.missionstatus.domain.model.DefinitionRef;
import org.speckitty.missionstatus.domain.model.HistoryRecord;
import org.speckitty.missionstatus.testsupport.LeakPatternsFile;

/**
 * The #411 members of a lane row as served (Operator decisions of 25 December 2026, "Redact the value" and "Drop secret-named members",
 * and of 26 December 2026, "Also drop secret-ish names"): a secret in a value, at any depth, is served as null; a member of
 * {@code evidence} or {@code review_result} whose name holds a secret or denotes a credential is left out, at any depth; the rest of the
 * row is served. The member names of other recorded objects are served as written.
 */
class RecordProjectionTest {

  private static final String SECRET = FakeLeakValues.fakeGithubToken();
  private static final String KEY_SECRET = FakeLeakValues.fakeAwsKeyId();

  private final Projector projector = new Projector(LeakPatternsFile.load());
  private final RecordProjection projection = new RecordProjection(projector);

  @Test
  void aSecretInANestedValueIsNulledAndTheRestOfTheRowIsServed() {
    Map<String, Object> evidence = Map.of("review", Map.of("reviewer", "alice", "notes", List.of("ok", SECRET)), "note", SECRET);
    Map<String, Object> reviewResult = Map.of("verdict", "approved", "details", Map.of("link", "see " + SECRET));

    HistoryRecord.Transition served = projection.transition(row(evidence, "rework " + SECRET, reviewResult, SECRET, Map.of()));

    Map<String, Object> expected = mapWithNull("note");
    expected.put("review", Map.of("reviewer", "alice", "notes", java.util.Arrays.asList("ok", null)));
    assertThat(served.evidence()).isEqualTo(expected);
    assertThat(served.reviewResult()).isEqualTo(Map.of("verdict", "approved", "details", mapWithNull("link")));
    assertThat(served.reviewRef()).isNull();
    assertThat(served.executionMode()).isNull();
    assertThat(served.eventId()).isEqualTo("01J6XW9KQT7M0YB3N4R5CQZ2EX");
    assertThat(served.toState()).isEqualTo("done");
    assertThat(served.reason()).isEqualTo("finished");
    assertThat(served.reviewVerdict()).isEqualTo("approved");
  }

  @Test
  void aSecretNamedMemberOfEvidenceOrReviewResultIsLeftOutAtAnyDepth() {
    Map<String, Object> evidence = new LinkedHashMap<>();
    evidence.put(SECRET, "value");
    evidence.put("review", Map.of("prefix-" + KEY_SECRET, Map.of("x", 1), "reviewer", "alice"));
    evidence.put("runs", List.of(Map.of(SECRET, true, "ok", true)));
    Map<String, Object> reviewResult = new LinkedHashMap<>();
    reviewResult.put("verdict", "approved");
    reviewResult.put(KEY_SECRET, "x");

    HistoryRecord.Transition served = projection.transition(row(evidence, "ref", reviewResult, "worktree", Map.of(SECRET, "kept")));

    assertThat(served.evidence()).isEqualTo(Map.of("review", Map.of("reviewer", "alice"), "runs", List.of(Map.of("ok", true))));
    assertThat(served.reviewResult()).isEqualTo(Map.of("verdict", "approved"));
    assertThat(served.reviewRef()).isEqualTo("ref");
    assertThat(served.executionMode()).isEqualTo("worktree");
    assertThat(served.policyMetadata()).as("member names elsewhere are the writer's vocabulary, served as written").containsOnlyKeys(SECRET);
    assertThat(projector.redactions()).contains(new Projector.Redaction("evidence", Projector.Kind.DROPPED), new Projector.Redaction("reviewResult", Projector.Kind.DROPPED));
    assertThat(projector.redactions().toString()).doesNotContain(SECRET).doesNotContain(KEY_SECRET);
  }

  /**
   * #411, Operator decision of 26 December 2026, "Also drop secret-ish names": a member named like a credential is left out whatever its
   * value, at any depth, in both members; a plain value such as {@code hunter2} is no secret by shape, so only its name keeps it from being
   * served.
   */
  @Test
  void aMemberNamedLikeACredentialIsLeftOutWhateverItsValue() {
    Map<String, Object> evidence = new LinkedHashMap<>();
    for (String name : List.of("password", "api_key", "apiKey", "clientSecret", "private_key", "AUTH_TOKEN")) {
      evidence.put(name, "hunter2");
    }
    evidence.put("reviewer", "alice");
    evidence.put("nested", Map.of("password", "hunter2", "ok", true));
    Map<String, Object> reviewResult = new LinkedHashMap<>();
    reviewResult.put("verdict", "approved");
    reviewResult.put("db.password", "hunter2");

    HistoryRecord.Transition served = projection.transition(row(evidence, null, reviewResult, "worktree", Map.of("password", "kept")));

    assertThat(served.evidence()).isEqualTo(Map.of("reviewer", "alice", "nested", Map.of("ok", true)));
    assertThat(served.reviewResult()).isEqualTo(Map.of("verdict", "approved"));
    assertThat(served.policyMetadata()).as("other recorded objects keep their member names").containsOnlyKeys("password");
    assertThat(projector.redactions().toString()).doesNotContain("hunter2").doesNotContain("password");
  }

  @Test
  void ordinaryMemberNamesAreServedAsWritten() {
    Map<String, Object> evidence =
        Map.of("token_count", 3, "api_key_present", false, "secret_santa", "bob", "tokens_used", 12, "reviewer", "alice");

    HistoryRecord.Transition served = projection.transition(row(evidence, null, null, "direct_repo", null));

    assertThat(served.evidence()).isEqualTo(evidence);
    assertThat(projector.redactions()).isEmpty();
  }

  private static HistoryRecord.Transition row(
      Map<String, Object> evidence, String reviewRef, Map<String, Object> reviewResult, String executionMode, Map<String, Object> policy) {
    return new HistoryRecord.Transition(
        "01J6XW9KQT7M0YB3N4R5CQZ2EX",
        "2026-12-25T12:00:00+00:00",
        "for_review",
        "done",
        new DefinitionRef("software-dev", "mission-runtime.yaml", "1"),
        new Actor("claude", "reviewer", null),
        false,
        "finished",
        "approved",
        policy,
        evidence,
        reviewRef,
        reviewResult,
        executionMode);
  }

  private static Map<String, Object> mapWithNull(String key) {
    Map<String, Object> map = new LinkedHashMap<>();
    map.put(key, null);
    return map;
  }
}
