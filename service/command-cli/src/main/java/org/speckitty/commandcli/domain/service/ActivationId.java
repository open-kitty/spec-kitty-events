package org.speckitty.commandcli.domain.service;

import java.util.regex.Pattern;

/**
 * The form of a write's activation id (spec-kitty-events#461): 1 to 128 of the characters {@code A-Z a-z 0-9 . _ : -}, the contract's
 * {@code ActivationIdText}. The client sends it in the {@code Activation-Id} header to identify its project; the service stores it as the
 * {@code activation_id} of every row the write appends and never resolves it.
 */
public final class ActivationId {

  /** The whole-text form of an activation id. */
  public static final Pattern FORM = Pattern.compile("[A-Za-z0-9._:-]{1,128}");

  private ActivationId() {}
}
