package org.speckitty.missionstatus.domain.model;

/**
 * Why a physical line cannot be read. {@link #UNUSABLE_ROW} is a well-formed JSON object that is no usable row (a missing required key, an
 * unknown {@code kind}): a request route refuses it like any other reason, a stream skips it and stays open. {@link #EVENTS_12} is a lane row
 * without a {@code definition}, written for Events 12: 13.0.0 does not read it, and a log that holds one is refused as a whole (Operator
 * ruling of 25 December 2026, "Require definition").
 */
public enum MalformedReason {
  NOT_JSON,
  NOT_OBJECT,
  NOT_UTF8,
  UNUSABLE_ROW,
  EVENTS_12
}
