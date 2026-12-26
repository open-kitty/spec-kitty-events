package org.speckitty.missionstatus.domain.model;

import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The form rules of an operational-fact row's common members in the package's models
 * ({@code spec_kitty_events.operational_fact}, 13.0.0, spec-kitty-events#379), shared by the reader ({@code event-log}) and the producer
 * gate ({@code command-cli}). pydantic checks a pattern with its Rust engine: {@code \s} is Unicode {@code White_Space} and {@code $} is
 * the end of the text only, which {@link java.util.regex.Matcher#matches()} under {@link Pattern#UNICODE_CHARACTER_CLASS} reproduces.
 */
public final class FactForm {

  private static final Pattern ULID = Pattern.compile("[0-9A-HJKMNP-TV-Z]{26}");
  /** {@code _RFC3339_PATTERN}: RFC 3339 with a mandatory offset, each field range-checked (the day is not checked against the month). */
  private static final Pattern INSTANT =
      Pattern.compile(
          "[0-9]{4}-(0[1-9]|1[0-2])-(0[1-9]|[12][0-9]|3[01])[Tt]([01][0-9]|2[0-3]):[0-5][0-9]:[0-5][0-9](\\.[0-9]{1,9})?"
              + "([Zz]|[+-]([01][0-9]|2[0-3]):[0-5][0-9])");
  /**
   * {@code _Identifier} ({@code NO_SPACE_OR_CONTROL_PATTERN}): non-empty, no whitespace, no C0 or C1 control, no zero-width, bidi or
   * line-separator character. It is the pattern only, not {@code open_state_name}'s printable rule: a soft hyphen passes (#386).
   */
  private static final Pattern IDENTIFIER =
      Pattern.compile(
          "[^\\s\\x{0000}-\\x{001f}\\x{007f}-\\x{009f}\\x{200b}-\\x{200f}\\x{2028}-\\x{202f}\\x{2060}-\\x{206f}\\x{feff}]+",
          Pattern.UNICODE_CHARACTER_CLASS);

  private static final Set<String> ACTOR_FIELDS = Set.of("role", "profile", "tool", "model");
  private static final String PROFILE_SOURCE = "profile_source";
  private static final Set<String> PROVENANCE_ACTOR_FIELDS = Set.of("role", "profile", "tool", "model", PROFILE_SOURCE);

  private FactForm() {}

  /**
   * The contract's {@code ActorRecord} (#436, FR-002): exactly the four keys {@code role}, {@code profile}, {@code tool}, {@code model}, or
   * those four plus {@code profile_source}, each with a text or null value. The {@code profile_source} vocabulary and its pairing with
   * {@code profile} are the writer's own invariants, which Events no longer checks. False for any value that is no object.
   */
  public static boolean structuredActor(Object actor) {
    if (!(actor instanceof Map<?, ?> map)) {
      return false;
    }
    if (!map.keySet().equals(ACTOR_FIELDS) && !map.keySet().equals(PROVENANCE_ACTOR_FIELDS)) {
      return false;
    }
    return map.values().stream().allMatch(value -> value == null || value instanceof String);
  }

  /** {@code event_id}: a ULID. */
  public static boolean ulid(Object value) {
    return value instanceof String text && ULID.matcher(text).matches();
  }

  /** {@code at}: RFC 3339 with an offset, range-checked. */
  public static boolean instant(Object value) {
    return value instanceof String text && INSTANT.matcher(text).matches();
  }

  /** {@code wp_id} and {@code lane_event_id}: an identifier Events keeps as written. */
  public static boolean identifier(Object value) {
    return value instanceof String text && IDENTIFIER.matcher(text).matches();
  }
}
