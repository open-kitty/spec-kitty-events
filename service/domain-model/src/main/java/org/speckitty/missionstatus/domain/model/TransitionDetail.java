package org.speckitty.missionstatus.domain.model;

import java.util.Map;

/**
 * What a lane-transition row records beyond the members the fold reads, kept for the history of a work package (spec-kitty-events#380):
 * the verdict of its {@code review_result} as written (null when the row has none or it is not text), its {@code policy_metadata} when that
 * is a JSON object (else null), and {@code canonicalKey}, the row's {@code _canonical_key} ({@code json.dumps(event.to_dict(),
 * sort_keys=True)}), by which the fold picks the canonical-minimum of disagreeing duplicates and tells agreeing ones apart.
 *
 * <p>{@code policyMetadata} holds the decoded JSON (maps, lists, text, {@code BigInteger}, {@code Double}, {@code Boolean}, null) and is
 * read only.
 */
public record TransitionDetail(String reviewVerdict, Map<String, Object> policyMetadata, String canonicalKey) {

  /** No detail: a transition built without a decoded row (tests and the write side). Its canonical key is empty. */
  public static final TransitionDetail NONE = new TransitionDetail(null, null, "");

  public TransitionDetail {
    canonicalKey = canonicalKey == null ? "" : canonicalKey;
  }
}
