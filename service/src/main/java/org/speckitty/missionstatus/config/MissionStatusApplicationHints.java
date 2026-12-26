package org.speckitty.missionstatus.config;

import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.RuntimeHintsRegistrar;

/**
 * Native-image resource hints for resources the code reads by name. Without a hint a classpath resource is absent in the native
 * binary (research.md spike record, T008 item 3). Later work packages add the other resources they read.
 */
class MissionStatusApplicationHints implements RuntimeHintsRegistrar {

  /** The build's version, which the handshake reports (spec-kitty-events#434). */
  static final String BUILD_INFO = "META-INF/build-info.properties";

  @Override
  public void registerHints(RuntimeHints hints, ClassLoader classLoader) {
    hints.resources().registerPattern("contract/openapi.yaml");
    hints.resources().registerPattern("leak-patterns.json");
    hints.resources().registerPattern(BUILD_INFO);
  }
}
