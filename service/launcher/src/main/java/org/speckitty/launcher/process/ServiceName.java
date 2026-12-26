package org.speckitty.launcher.process;

import java.util.Objects;

/**
 * How a service names itself on its process's stderr and in its threads: its program name ({@code command-cli},
 * {@code mission-status-api}), its noun in a refusal ({@code write service}, {@code read service}) and its usage line.
 */
public record ServiceName(String program, String noun, String usage) {

  public ServiceName {
    Objects.requireNonNull(program, "program");
    Objects.requireNonNull(noun, "noun");
    Objects.requireNonNull(usage, "usage");
  }
}
