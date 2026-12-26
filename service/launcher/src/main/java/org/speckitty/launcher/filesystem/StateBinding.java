package org.speckitty.launcher.filesystem;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Which service, root and storage directory a state directory serves (spec-kitty-events#418, #434): {@code <state-dir>/binding.json},
 * written by the first service started on the state directory and never changed. A later start on the same state directory by the other
 * service, or with another root or storage directory, is refused with the named error {@code STATE_DIR_ROOT_MISMATCH} (LAUNCHER.md), so
 * every checkout of a repository reaches the one service, and the one storage, of that repository, the two services never share a state
 * directory (nor its endpoint file), and a Core that computes another root learns why instead of waiting for a readiness that never comes.
 * The service is its program name ({@code command-cli}, {@code mission-status-api}); the root and the storage directory are real paths
 * written with forward slashes, as {@link RepositoryIdentity} writes the root.
 */
public final class StateBinding {

  /** The binding's file name in the state directory. */
  public static final String NAME = "binding.json";

  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  /**
   * What {@link #read} answers for a binding an older build wrote (a root and a storage directory, no service) and for one it cannot read.
   * Both admit no binding; {@link #mismatch} tells them apart by identity.
   */
  private static final StateBinding OLDER = new StateBinding("", "", "");

  private static final StateBinding UNREADABLE = new StateBinding("", "", "");

  /** Why a state directory does not admit a binding. */
  public enum Mismatch {
    /** The state directory is bound to the other service. */
    SERVICE,
    /** The state directory is bound to another root or storage directory, or its binding cannot be read. */
    ROOT,
    /**
     * The state directory was bound by an older build: its binding names a root and a storage directory but no service, as the
     * development builds between #418 and #434 wrote it. Starting again with the same flags cannot help; the stale state directory must
     * go, or the launcher names a new one. No migration reads such a binding (only development builds wrote one).
     */
    OLDER_BUILD
  }

  private final String service;
  private final String root;
  private final String storage;

  private StateBinding(String service, String root, String storage) {
    this.service = service;
    this.root = root;
    this.storage = storage;
  }

  /** The binding of {@code service} (its program name) started on {@code root} with {@code storage}, both real paths. */
  public static StateBinding of(String service, Path root, Path storage) {
    return new StateBinding(service, posix(root), posix(storage));
  }

  private static String posix(Path real) {
    return real.toString().replace('\\', '/');
  }

  /**
   * Whether the state directory may serve this binding: it has none yet, or the one it has is this. A binding that cannot be read is not
   * this one (the state directory is the service's own, so only a hand edit makes it unreadable).
   */
  public boolean admittedBy(StateDirectory directory) throws IOException {
    return mismatch(directory).isEmpty();
  }

  /**
   * Why the state directory does not admit this binding, or empty when it does (it has none yet, or the one it has is this): a binding an
   * older build wrote (a root and a storage directory, no service) is {@link Mismatch#OLDER_BUILD}; otherwise the other service first,
   * then another root or storage directory. A binding that cannot be read is {@link Mismatch#ROOT}.
   */
  public Optional<Mismatch> mismatch(StateDirectory directory) throws IOException {
    Optional<StateBinding> recorded = read(directory);
    if (recorded.isEmpty() || recorded.get().equals(this)) {
      return Optional.empty();
    }
    if (recorded.get() == OLDER) {
      return Optional.of(Mismatch.OLDER_BUILD);
    }
    StateBinding other = recorded.get();
    return Optional.of(!other.service.isEmpty() && !other.service.equals(service) ? Mismatch.SERVICE : Mismatch.ROOT);
  }

  /** Records the binding when the state directory has none: a temporary file, synced, then moved into place without replacing one. */
  public void recordIn(StateDirectory directory) throws IOException {
    if (Files.exists(directory.resolve(NAME), LinkOption.NOFOLLOW_LINKS)) {
      return;
    }
    Map<String, String> fields = new LinkedHashMap<>();
    fields.put("service", service);
    fields.put("root", root);
    fields.put("storage", storage);
    byte[] bytes = (MAPPER.writeValueAsString(fields) + "\n").getBytes(StandardCharsets.UTF_8);
    Path temporary = directory.resolve(NAME + ".tmp");
    Files.deleteIfExists(temporary);
    try (FileChannel channel =
        FileChannel.open(
            temporary, Set.of(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS), OwnerOnly.fileAttributes(temporary))) {
      OwnerOnly.restrict(temporary, false);
      ByteBuffer buffer = ByteBuffer.wrap(bytes);
      while (buffer.hasRemaining()) {
        channel.write(buffer);
      }
      channel.force(true);
    }
    try {
      Files.move(temporary, directory.resolve(NAME), StandardCopyOption.ATOMIC_MOVE);
    } finally {
      Files.deleteIfExists(temporary);
    }
  }

  private static Optional<StateBinding> read(StateDirectory directory) throws IOException {
    byte[] bytes;
    try {
      bytes = Files.readAllBytes(directory.resolve(NAME));
    } catch (NoSuchFileException absent) {
      return Optional.empty();
    }
    try {
      JsonNode node = MAPPER.readTree(bytes);
      if (node != null && node.path("service").isString() && node.path("root").isString() && node.path("storage").isString()) {
        return Optional.of(new StateBinding(node.get("service").asString(), node.get("root").asString(), node.get("storage").asString()));
      }
      if (node != null && node.isObject() && !node.has("service") && node.path("root").isString() && node.path("storage").isString()) {
        return Optional.of(OLDER);
      }
    } catch (JacksonException unreadable) {
      // falls through: an unreadable binding admits no service
    }
    return Optional.of(UNREADABLE);
  }

  @Override
  public boolean equals(Object other) {
    return other instanceof StateBinding that && service.equals(that.service) && root.equals(that.root) && storage.equals(that.storage);
  }

  @Override
  public int hashCode() {
    return (service.hashCode() * 31 + root.hashCode()) * 31 + storage.hashCode();
  }

  @Override
  public String toString() {
    return "StateBinding";
  }
}
