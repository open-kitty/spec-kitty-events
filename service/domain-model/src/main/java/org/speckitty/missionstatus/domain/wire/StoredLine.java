package org.speckitty.missionstatus.domain.wire;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import tools.jackson.databind.JsonNode;

/**
 * One terminated line of a ledger, read as both services read it (FR-006, FR-023, FR-024, FR-030): blank, a stored row
 * {@code {event_id, idempotency_key?, sent_at, activation_id?, row}} (either ledger's), or unparseable. The line is parsed by the strict reader ({@link WireJson}), so a
 * valid line that is not in JCS form (a hand edit) is read, and its JCS form is what it is compared by; a line that is no I-JSON (a duplicate
 * name, a non-finite number, an unpaired surrogate, bytes that are not UTF-8), no object, or an object that is no stored row (a flat row of an
 * earlier release included) is unparseable. Which stored rows a ledger reads is the ledger's rule ({@code domain.fold.LineDecoder}).
 */
public sealed interface StoredLine {

  /** The reason of a line that is I-JSON but not an object. */
  String NOT_AN_OBJECT = "not an object";

  /** The reason of a JSON object that is no stored row: a flat row of an earlier release, for one. */
  String NOT_A_STORED_ROW = "not a stored row";

  /** The members of a stored row. */
  Set<String> STORED_MEMBERS = Set.of("event_id", "idempotency_key", "sent_at", "activation_id", "row");

  /** A line of nothing but spaces, tabs and a carriage return. */
  record Blank() implements StoredLine {}

  /**
   * A stored row: its {@code event_id} (of the ULID form), its {@code idempotency_key} (null when absent), its {@code sent_at} (the
   * writer's claim of when it sent the write, an {@code Instant}, served as sent and compared with nothing, Q-5), its {@code activation_id} (null when
   * absent; the project's activation as the writer named it, opaque and never resolved, spec-kitty-events#461), its {@code row} as plain
   * values, and the JCS form of the whole line, by which two lines are equal (FR-025).
   */
  record Stored(String eventId, String idempotencyKey, String sentAt, String activationId, Map<String, Object> row, byte[] canonical) implements StoredLine {
    public Stored {
      Objects.requireNonNull(eventId, "eventId");
      Objects.requireNonNull(sentAt, "sentAt");
      row = Collections.unmodifiableMap(Objects.requireNonNull(row, "row"));
      canonical = canonical.clone();
    }

    /** The JCS form of the nested row alone: what a retried request's rows are compared with (FR-037). */
    public byte[] rowCanonical() {
      return WireValues.jcs(row);
    }

    @Override
    public byte[] canonical() {
      return canonical.clone();
    }

    /** Two stored rows are equal when their JCS forms are (F2's equality); the row map follows from it. */
    @Override
    public boolean equals(Object other) {
      return other instanceof Stored that && java.util.Arrays.equals(canonical, that.canonical);
    }

    @Override
    public int hashCode() {
      return java.util.Arrays.hashCode(canonical);
    }

    @Override
    public String toString() {
      return "Stored[" + new String(canonical, java.nio.charset.StandardCharsets.UTF_8) + "]";
    }
  }

  /** A line that is not I-JSON, not an object, no stored row, or a stored row whose members are not of their form. */
  record Unparseable(String reason) implements StoredLine {}

  /** Reads one line, its terminating newline excluded (a carriage return before it is whitespace). */
  static StoredLine read(byte[] line) {
    if (blank(line)) return new Blank();
    JsonNode node;
    try {
      node = WireJson.parse(line);
    } catch (WireJson.Refused refused) {
      return new Unparseable(refused.getMessage());
    }
    if (!node.isObject()) return new Unparseable(NOT_AN_OBJECT);
    if (!node.has("row")) return new Unparseable(NOT_A_STORED_ROW);
    return stored(node);
  }

  private static StoredLine stored(JsonNode node) {
    for (Map.Entry<String, JsonNode> member : node.properties()) {
      if (!STORED_MEMBERS.contains(member.getKey())) return new Unparseable("a stored row with a member it does not declare");
    }
    JsonNode eventId = node.get("event_id");
    JsonNode key = node.get("idempotency_key");
    JsonNode sentAt = node.get("sent_at");
    JsonNode activationId = node.get("activation_id");
    JsonNode row = node.get("row");
    if (eventId == null || !eventId.isString() || !EventIds.valid(eventId.asString())) return new Unparseable("no event_id of its form");
    if (key != null && !key.isString()) return new Unparseable("an idempotency_key that is no string");
    if (sentAt == null || !sentAt.isString() || !OccurrenceTime.valid(sentAt.asString())) return new Unparseable("no sent_at of its form");
    if (activationId != null && !activationId.isString()) return new Unparseable("an activation_id that is no string");
    if (!row.isObject()) return new Unparseable("a row that is no object");
    @SuppressWarnings("unchecked")
    Map<String, Object> value = (Map<String, Object>) WireValues.value(row);
    return new Stored(eventId.asString(), key == null ? null : key.asString(), sentAt.asString(),
        activationId == null ? null : activationId.asString(), value, Jcs.bytes(node));
  }

  private static boolean blank(byte[] line) {
    for (byte b : line) {
      if (b != ' ' && b != '\t' && b != '\r') return false;
    }
    return true;
  }
}
