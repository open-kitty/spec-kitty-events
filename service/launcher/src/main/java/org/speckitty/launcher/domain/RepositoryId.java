package org.speckitty.launcher.domain;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * The identity of the root a service serves: the lowercase hex SHA-256 of the real path of the root it was started on, written with
 * forward slashes (the Handshake.repositoryId schema of contracts/mission-write and contracts/mission-status, spec-kitty-events#404, #434; the digest Python's
 * {@code Path.resolve().as_posix()} gives). The launcher refuses a service whose identity differs from its own digest. The digest is taken by
 * the filesystem adapter, which resolves the path; this value only guarantees the shape.
 */
public record RepositoryId(String value) {

  public static final Pattern PATTERN = Pattern.compile("^[0-9a-f]{64}$");

  public RepositoryId {
    Objects.requireNonNull(value, "value");
    if (!PATTERN.matcher(value).matches()) {
      throw new IllegalArgumentException("not a lowercase hex SHA-256");
    }
  }

  @Override
  public String toString() {
    return value;
  }
}
