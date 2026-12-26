package org.speckitty.missionstatus.config;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The contract the read service serves, as its endpoint file names it (spec-kitty-events#434): the module {@code mission-status} and the
 * {@code info.version} of the bundled contract document the service also serves at {@code /api/v1/openapi.yaml}, so the version is read
 * from the one document and never restated in code. The bundle is written by {@code contracts/tools/bundle.py}; its version is the first
 * {@code   version:} line under the top-level {@code info:}, the rule {@code contracts/build.gradle} reads it by.
 */
record ContractIdentity(String name, String version) {

  static final String NAME = "mission-status";
  static final String BUNDLE = "contract/openapi.yaml";

  private static final Pattern VERSION = Pattern.compile("^  version:\\s*['\"]?([^'\"\\s]+)['\"]?\\s*$");

  static ContractIdentity load() {
    try (InputStream in = ContractIdentity.class.getClassLoader().getResourceAsStream(BUNDLE)) {
      if (in == null) {
        throw new IllegalStateException(BUNDLE + " is not on the classpath");
      }
      return new ContractIdentity(NAME, version(new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  static String version(BufferedReader document) throws IOException {
    boolean inInfo = false;
    for (String line = document.readLine(); line != null; line = document.readLine()) {
      if (!line.isEmpty() && !Character.isWhitespace(line.charAt(0))) {
        inInfo = line.equals("info:");
      } else if (inInfo) {
        Matcher match = VERSION.matcher(line);
        if (match.matches()) {
          return match.group(1);
        }
      }
    }
    throw new IllegalStateException(BUNDLE + " carries no info.version");
  }
}
