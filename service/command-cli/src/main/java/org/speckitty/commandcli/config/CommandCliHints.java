package org.speckitty.commandcli.config;

import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.RuntimeHintsRegistrar;

/**
 * Runtime hints for the native image (ADR 0003: hints in code, never hand-written reflect-config): the build-info resource and the
 * package's persisted-row forms of the Mission-level rows (spec-kitty-events#402).
 */
public final class CommandCliHints implements RuntimeHintsRegistrar {

  static final String BUILD_INFO = "META-INF/build-info.properties";
  static final String MISSION_ROW_FORMS = "spec_kitty_events/producer_contract/composed/legacy/*.legacy.schema.json";

  @Override
  public void registerHints(RuntimeHints hints, ClassLoader classLoader) {
    hints.resources().registerPattern(BUILD_INFO);
    hints.resources().registerPattern(MISSION_ROW_FORMS);
  }
}
