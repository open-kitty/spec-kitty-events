package org.speckitty.commandcli.config;

import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.RuntimeHintsRegistrar;

/**
 * Runtime hints for the native image (ADR 0003: hints in code, never hand-written reflect-config): the build-info resource and the
 * contract's request schemas the write edge validates against (FR-007), the Mission-level rows' among them (#436).
 */
public final class CommandCliHints implements RuntimeHintsRegistrar {

  static final String BUILD_INFO = "META-INF/build-info.properties";
  static final String WRITE_SCHEMAS = "contracts/mission-write/schemas/*.yaml";
  static final String SHARED_SCHEMAS = "contracts/_shared/schemas/*.yaml";

  @Override
  public void registerHints(RuntimeHints hints, ClassLoader classLoader) {
    hints.resources().registerPattern(BUILD_INFO);
    hints.resources().registerPattern(WRITE_SCHEMAS);
    hints.resources().registerPattern(SHARED_SCHEMAS);
  }
}
