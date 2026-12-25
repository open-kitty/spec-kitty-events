package org.speckitty.missionstatus.domain.model;

import java.util.Objects;

/**
 * The lifecycle definition a lane-transition row or an operational fact was made under ({@code spec_kitty_events.diary.DefinitionRef},
 * spec-kitty-events#377): the lifecycle's id, the Mission Type definition Core recorded at create and that definition's fingerprint. Events
 * checks the form only and never a state name against a lifecycle (open-kitty/wayfinder ADR-0008 §3, §7, proposed). Every lane row 13.0.0
 * reads carries one; there is no implicit 12.x reference any more (Operator ruling of 25 December 2026, "Require definition").
 */
public record DefinitionRef(String lifecycleId, String definitionRef, String revision) {

  public DefinitionRef {
    Objects.requireNonNull(lifecycleId, "lifecycleId");
    Objects.requireNonNull(definitionRef, "definitionRef");
    Objects.requireNonNull(revision, "revision");
  }
}
