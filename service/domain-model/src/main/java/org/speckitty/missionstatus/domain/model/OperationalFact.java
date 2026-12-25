package org.speckitty.missionstatus.domain.model;

import java.util.Map;
import java.util.Objects;

/**
 * One operational-fact row ({@code kind: operational_fact}, spec-kitty-events#379), validated like {@code OperationalFactRow}: an attributed
 * fact about Core's operation that Events records and returns without judging it. {@code factType} is one of {@code admission},
 * {@code contribution_boundary}, {@code landing} and {@code progression_outcome}; {@code definition} is set on a progression outcome only.
 *
 * <p>{@code payload} is the payload as the package's {@code to_dict} writes it: an unset optional member is absent, a progression outcome
 * without {@code guard_outcomes} has the empty list. It holds decoded JSON and is read only. {@code canonicalKey} is
 * {@code json.dumps(row.to_dict(), sort_keys=True)}, by which agreeing duplicates are one fact and disagreeing ones are ordered.
 */
public record OperationalFact(
    String eventId, String at, String wpId, String factType, Actor actor, DefinitionRef definition, Map<String, Object> payload, String canonicalKey) {

  public OperationalFact {
    Objects.requireNonNull(eventId, "eventId");
    Objects.requireNonNull(at, "at");
    Objects.requireNonNull(wpId, "wpId");
    Objects.requireNonNull(factType, "factType");
    Objects.requireNonNull(actor, "actor");
    Objects.requireNonNull(payload, "payload");
    Objects.requireNonNull(canonicalKey, "canonicalKey");
  }

  /** The payload's {@code lane_event_id}, or null when it names none. */
  public String laneEventId() {
    return payload.get("lane_event_id") instanceof String id ? id : null;
  }
}
