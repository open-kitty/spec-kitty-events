package org.speckitty.commandcli.adapter.out.filesystem;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.speckitty.commandcli.domain.service.RepositoryId;

/**
 * Resolves the configured root to the identity the handshake answers ({@code repositoryId}): SHA-256 of the root's real path, as
 * Python's {@code Path.resolve().as_posix()} writes it (spec-kitty-events#404: the root the service was started on, no longer the git
 * common dir). The real path is taken with links followed and its separators made forward slashes, so
 * a Windows path {@code C:\\repo} hashes as {@code C:/repo}, as Python's {@code as_posix()} writes it.
 */
public final class RepositoryIdentity {

  private RepositoryIdentity() {}

  public static RepositoryId of(Path root) throws IOException {
    return ofRealPath(posixRealPath(root));
  }

  /** The identity of the root whose resolved path, with forward slashes, is {@code posixRealPath}. */
  static RepositoryId ofRealPath(String posixRealPath) {
    try {
      byte[] digest = MessageDigest.getInstance("SHA-256").digest(posixRealPath.getBytes(StandardCharsets.UTF_8));
      return new RepositoryId(HexFormat.of().formatHex(digest));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is a required JDK algorithm", e);
    }
  }

  static String posixRealPath(Path root) throws IOException {
    return root.toRealPath().toString().replace('\\', '/');
  }
}
