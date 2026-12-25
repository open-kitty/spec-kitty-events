package org.speckitty.missionstatus.domain.model;

import java.util.Map;

/**
 * What a lane-transition row records beyond the members the fold reads, kept for the history of a work package (spec-kitty-events#380):
 * the verdict of its {@code review_result} as written (null when the row has none or it is not text), its {@code policy_metadata} when that
 * is a JSON object (else null), and {@code canonicalKey}, the row's {@code _canonical_key} ({@code json.dumps(event.to_dict(),
 * sort_keys=True)}), by which the fold picks the canonical-minimum of disagreeing duplicates and tells agreeing ones apart.
 *
 * <p>Since spec-kitty-events#411 it also keeps, as written, the members Core's integrity and consolidation checks read: {@code evidence} and
 * the whole {@code review_result} when each is a JSON object, {@code review_ref} and {@code execution_mode} when each is text (each null
 * otherwise). Events decides nothing from them; they are served on the history record (Operator ruling of 25 December 2026).
 *
 * <p>The maps hold the decoded JSON (maps, lists, text, {@code BigInteger}, {@code Double}, {@code Boolean}, null) and are read only.
 */
public record TransitionDetail(
    String reviewVerdict,
    Map<String, Object> policyMetadata,
    String canonicalKey,
    Map<String, Object> evidence,
    String reviewRef,
    Map<String, Object> reviewResult,
    String executionMode) {

  /** No detail: a transition built without a decoded row (tests and the write side). Its canonical key is empty. */
  public static final TransitionDetail NONE = new TransitionDetail(null, null, "");

  public TransitionDetail {
    canonicalKey = canonicalKey == null ? "" : canonicalKey;
  }

  /** The detail without the members served as written (#411): none recorded. */
  public TransitionDetail(String reviewVerdict, Map<String, Object> policyMetadata, String canonicalKey) {
    this(reviewVerdict, policyMetadata, canonicalKey, null, null, null, null);
  }
}
