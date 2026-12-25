package org.speckitty.missionstatus.adapter.out.filesystem.codec;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.speckitty.missionstatus.domain.model.CanonicalKey;
import org.speckitty.missionstatus.domain.model.LineKind;
import org.speckitty.missionstatus.domain.model.ReferencedEvent;

/**
 * The canonical key of a referenced row ({@code _canonical_key}): the row the read fold keeps of a duplicate group is the canonical
 * minimum, so the key must equal Python's. Each expected key is the live output of {@code json.dumps(StatusEvent.from_dict(row).to_dict(),
 * sort_keys=True, default=str)} for the row beside it, produced by this repository's package.
 */
class CanonicalKeyParityTest {

  private static final List<String[]> ROW_AND_PYTHON_KEY =
      List.of(
          new String[] {
              "{\"actor\": \"migration:backfill_runtime_state\", \"at\": \"2026-09-01T09:00:00Z\", \"event_id\": \"E1\", \"evidence\": null, \"execution_mode\": \"worktree\", \"force\": false, \"from_lane\": \"planned\", \"mission_id\": \"01J05000000000000000000005\", \"mission_slug\": \"s\", \"policy_metadata\": null, \"reason\": null, \"review_ref\": null, \"to_lane\": \"claimed\", \"wp_id\": \"WP01\", \"definition\": {\"definition_ref\": \"charter:test-lifecycle\", \"lifecycle_id\": \"test\", \"revision\": \"1\"}}",
              "{\"actor\": \"migration:backfill_runtime_state\", \"at\": \"2026-09-01T09:00:00Z\", \"definition\": {\"definition_ref\": \"charter:test-lifecycle\", \"lifecycle_id\": \"test\", \"revision\": \"1\"}, \"event_id\": \"E1\", \"evidence\": null, \"execution_mode\": \"worktree\", \"force\": false, \"from_lane\": \"planned\", \"mission_id\": \"01J05000000000000000000005\", \"mission_slug\": \"s\", \"policy_metadata\": null, \"reason\": null, \"review_ref\": null, \"to_lane\": \"claimed\", \"wp_id\": \"WP01\"}"},
          new String[] {
              "{\"actor\": {\"role\": null, \"profile\": \"p\", \"tool\": \"migration:x\", \"model\": null}, \"at\": \"2026-09-01T09:00:00Z\", \"event_id\": \"E2\", \"evidence\": {\"review\": {\"reviewer\": \"r\", \"verdict\": \"approved\", \"reference\": \"x\", \"extra\": 1}, \"repos\": [{\"repo\": \"a\", \"branch\": \"b\", \"commit\": \"c\", \"files_touched\": [\"f\", \"g\"]}], \"verification\": []}, \"execution_mode\": \"worktree\", \"force\": false, \"from_lane\": \"in_review\", \"feature_slug\": \"legacy\", \"policy_metadata\": {\"z\": 1.5, \"a\": [1e+20, 1e-05, \"\\u00e9\\u0001\\ud83d\\ude00\\u007f\"], \"n\": null, \"t\": true, \"big\": 123456789012345678901234567890, \"neg\": -0.0, \"mid\": 123456.789}, \"reason\": \"r\", \"review_ref\": \"x\", \"review_result\": {\"reviewer\": \"r\", \"verdict\": \"approved\", \"reference\": \"x\", \"feedback_path\": null}, \"to_lane\": \"approved\", \"wp_id\": \"WP01\", \"definition\": {\"definition_ref\": \"charter:test-lifecycle\", \"lifecycle_id\": \"test\", \"revision\": \"1\"}}",
              "{\"actor\": {\"model\": null, \"profile\": \"p\", \"role\": null, \"tool\": \"migration:x\"}, \"at\": \"2026-09-01T09:00:00Z\", \"definition\": {\"definition_ref\": \"charter:test-lifecycle\", \"lifecycle_id\": \"test\", \"revision\": \"1\"}, \"event_id\": \"E2\", \"evidence\": {\"repos\": [{\"branch\": \"b\", \"commit\": \"c\", \"files_touched\": [\"f\", \"g\"], \"repo\": \"a\"}], \"review\": {\"reference\": \"x\", \"reviewer\": \"r\", \"verdict\": \"approved\"}}, \"execution_mode\": \"worktree\", \"force\": false, \"from_lane\": \"in_review\", \"mission_slug\": \"legacy\", \"policy_metadata\": {\"a\": [1e+20, 1e-05, \"\\u00e9\\u0001\\ud83d\\ude00\\u007f\"], \"big\": 123456789012345678901234567890, \"mid\": 123456.789, \"n\": null, \"neg\": -0.0, \"t\": true, \"z\": 1.5}, \"reason\": \"r\", \"review_ref\": \"x\", \"review_result\": {\"reference\": \"x\", \"reviewer\": \"r\", \"verdict\": \"approved\"}, \"to_lane\": \"approved\", \"wp_id\": \"WP01\"}"},
          new String[] {
              "{\"actor\": {\"role\": \"migration:role\", \"profile\": null, \"tool\": \"\", \"model\": null}, \"at\": \"2026-09-01T09:00:00Z\", \"event_id\": \"E3\", \"evidence\": null, \"execution_mode\": \"worktree\", \"force\": 1, \"from_lane\": \"planned\", \"mission_slug\": \"\", \"feature_slug\": \"fallback\", \"policy_metadata\": {}, \"reason\": null, \"review_ref\": null, \"review_result\": {\"reviewer\": \"r\", \"verdict\": \"changes_requested\", \"reference\": \"feedback://x\", \"feedback_path\": \"/p\"}, \"to_lane\": \"claimed\", \"wp_id\": \"WP01\", \"definition\": {\"definition_ref\": \"charter:test-lifecycle\", \"lifecycle_id\": \"test\", \"revision\": \"1\"}}",
              "{\"actor\": {\"model\": null, \"profile\": null, \"role\": \"migration:role\", \"tool\": \"\"}, \"at\": \"2026-09-01T09:00:00Z\", \"definition\": {\"definition_ref\": \"charter:test-lifecycle\", \"lifecycle_id\": \"test\", \"revision\": \"1\"}, \"event_id\": \"E3\", \"evidence\": null, \"execution_mode\": \"worktree\", \"force\": 1, \"from_lane\": \"planned\", \"mission_slug\": \"fallback\", \"policy_metadata\": {}, \"reason\": null, \"review_ref\": null, \"review_result\": {\"feedback_path\": \"/p\", \"reference\": \"feedback://x\", \"reviewer\": \"r\", \"verdict\": \"changes_requested\"}, \"to_lane\": \"claimed\", \"wp_id\": \"WP01\"}"},
          new String[] {
              "{\"actor\": {\"role\": \"implementer\", \"profile\": \"p\", \"tool\": \"migration:x\", \"model\": null, \"profile_source\": \"wp_frontmatter\"}, \"at\": \"2026-09-01T09:00:00Z\", \"event_id\": \"E4\", \"evidence\": null, \"execution_mode\": \"worktree\", \"force\": false, \"from_lane\": \"planned\", \"mission_slug\": \"m\", \"policy_metadata\": null, \"reason\": null, \"review_ref\": null, \"to_lane\": \"claimed\", \"wp_id\": \"WP01\", \"definition\": {\"definition_ref\": \"charter:test-lifecycle\", \"lifecycle_id\": \"test\", \"revision\": \"1\"}}",
              "{\"actor\": {\"model\": null, \"profile\": \"p\", \"profile_source\": \"wp_frontmatter\", \"role\": \"implementer\", \"tool\": \"migration:x\"}, \"at\": \"2026-09-01T09:00:00Z\", \"definition\": {\"definition_ref\": \"charter:test-lifecycle\", \"lifecycle_id\": \"test\", \"revision\": \"1\"}, \"event_id\": \"E4\", \"evidence\": null, \"execution_mode\": \"worktree\", \"force\": false, \"from_lane\": \"planned\", \"mission_slug\": \"m\", \"policy_metadata\": null, \"reason\": null, \"review_ref\": null, \"to_lane\": \"claimed\", \"wp_id\": \"WP01\"}"});

  private static ReferencedEvent decode(String row) {
    LineKind kind = LedgerLineDecoder.decodeLine(1, (row + "\n").getBytes(StandardCharsets.UTF_8)).kind();
    return ((LineKind.Referenced) kind).event();
  }

  @Test
  void theKeyEqualsWhatPythonDumpsForTheDecodedRow() {
    for (String[] pair : ROW_AND_PYTHON_KEY) {
      assertThat(decode(pair[0]).detail().canonicalKey()).as(pair[0]).isEqualTo(pair[1]);
    }
  }

  @Test
  void pythonFloatRepr() {
    assertThat(CanonicalKey.pyFloat(1e20)).isEqualTo("1e+20");
    assertThat(CanonicalKey.pyFloat(1e-5)).isEqualTo("1e-05");
    assertThat(CanonicalKey.pyFloat(1.5e-7)).isEqualTo("1.5e-07");
    assertThat(CanonicalKey.pyFloat(1e16)).isEqualTo("1e+16");
    assertThat(CanonicalKey.pyFloat(123456789012345.0)).isEqualTo("123456789012345.0");
    assertThat(CanonicalKey.pyFloat(0.0001)).isEqualTo("0.0001");
    assertThat(CanonicalKey.pyFloat(-2.5)).isEqualTo("-2.5");
    assertThat(CanonicalKey.pyFloat(100.0)).isEqualTo("100.0");
  }
}
