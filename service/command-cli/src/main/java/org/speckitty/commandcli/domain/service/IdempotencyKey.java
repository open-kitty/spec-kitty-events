package org.speckitty.commandcli.domain.service;

import java.util.regex.Pattern;

/**
 * The form of a write's idempotency key (spec-kitty-events#418): 1 to 128 of the characters {@code A-Z a-z 0-9 . _ : -}, the package's
 * {@code diary.IDEMPOTENCY_KEY_PATTERN}. The client sends it in the {@code Idempotency-Key} header; the service stores it as the
 * {@code idempotency_key} of every row the write appends.
 */
public final class IdempotencyKey {

  /** The whole-text form of a key. */
  public static final Pattern FORM = Pattern.compile("[A-Za-z0-9._:-]{1,128}");

  private IdempotencyKey() {}

  /** Whether {@code value} is a key of the published form. */
  public static boolean valid(Object value) {
    return value instanceof String text && FORM.matcher(text).matches();
  }
}
