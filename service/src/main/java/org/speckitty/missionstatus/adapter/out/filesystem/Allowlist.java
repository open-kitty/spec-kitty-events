package org.speckitty.missionstatus.adapter.out.filesystem;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The explicit read allowlist of the service (FR-010): the one test-visible constant that says which files are opened and which
 * directories are listed or stat-ed, plus the classification of a path into one of those classes. A path that is in no class is not on
 * the allowlist; a mode that is not read-only is on it for no class. The service reads the ledgers of its configured storage directory
 * (spec-kitty-events#418): it lists the storage directory for the Missions it holds, stats and resolves each Mission's folder, and reads
 * each Mission's status ledger, {@code <storage>/<mission_id>/status.events.jsonl}, and its own ledger of Mission-level rows,
 * {@code <storage>/<mission_id>/mission.events.jsonl} (spec-kitty-events#402). It opens nothing else: never a {@code meta.json},
 * {@code kitty-specs/}, {@code tasks/*.md}, {@code spec.md}, {@code plan.md}, artifacts, WP frontmatter, {@code status.json},
 * {@code lanes.json}, a coordination worktree or the personal {@code config.toml}. It resolves nothing of Core's layout.
 *
 * <p>Classification looks at the path relative to the storage directory, lexically; the callers pass paths composed under it and never
 * a resolved real path. A path with a {@code .} or {@code ..} segment is in no class.
 */
public final class Allowlist {

  /** What the service does to a path. Everything but the first four is a way to change it, and no class permits any of them. */
  public enum OpenMode {
    READ,
    STAT,
    REALPATH,
    LIST,
    CREATE,
    WRITE,
    APPEND,
    TRUNCATE,
    DELETE_ON_CLOSE,
    RENAME,
    DELETE;

    public boolean readOnly() {
      return this == READ || this == STAT || this == REALPATH || this == LIST;
    }
  }

  /** A path class of the allowlist: where it sits relative to the storage directory, and which modes may touch it. */
  public enum PathClass {
    /** The storage directory itself: listed for the Missions it holds; its real path is the containment bound. */
    STORAGE_DIR(EnumSet.of(OpenMode.STAT, OpenMode.LIST, OpenMode.REALPATH)),
    /** A Mission's folder, named by its id: stat-ed and resolved only. */
    MISSION_DIR(EnumSet.of(OpenMode.STAT, OpenMode.REALPATH)),
    /** The Mission's status ledger {@code status.events.jsonl}. */
    LEDGER(EnumSet.of(OpenMode.READ, OpenMode.STAT)),
    /** The Mission's own ledger of Mission-level rows {@code mission.events.jsonl} (spec-kitty-events#402). */
    MISSION_LEDGER(EnumSet.of(OpenMode.READ, OpenMode.STAT));

    private final Set<OpenMode> modes;

    PathClass(Set<OpenMode> modes) {
      this.modes = modes;
    }
  }

  /** One recorded or planned touch of the file system: the class (null when the path is on no class), the root-relative path, the mode. */
  public record Access(PathClass pathClass, String path, OpenMode mode) {}

  /** An access the allowlist does not permit, with the reason in words. */
  public record Violation(Access access, String reason) {}

  /** One line of the allowlist as the README states it: the class, its path pattern, and what it is read for. */
  public record Entry(PathClass pathClass, String pattern, String purpose) {}

  /** The allowlist: the file read, then the listing. The README's fenced list equals {@link #PATTERNS}. */
  public static final List<Entry> ENTRIES =
      List.of(
          new Entry(PathClass.LEDGER, "<storage>/<mission_id>/status.events.jsonl", "the status ledger of a Mission"),
          new Entry(PathClass.MISSION_LEDGER, "<storage>/<mission_id>/mission.events.jsonl", "the ledger of a Mission's Mission-level rows"),
          new Entry(PathClass.STORAGE_DIR, "<storage>/ (names only)", "the Missions whose ledger the storage directory holds"));

  /** The path patterns of {@link #ENTRIES}, in order: the form the README parity test compares. */
  public static final List<String> PATTERNS = ENTRIES.stream().map(Entry::pattern).toList();

  private static final String ID = "[0-9A-HJKMNP-TV-Z]{26}";
  private static final List<ClassPattern> CLASSIFIERS =
      List.of(
          new ClassPattern(PathClass.STORAGE_DIR, ""),
          new ClassPattern(PathClass.LEDGER, ID + "/status\\.events\\.jsonl"),
          new ClassPattern(PathClass.MISSION_LEDGER, ID + "/mission\\.events\\.jsonl"),
          new ClassPattern(PathClass.MISSION_DIR, ID));

  private static final String OUTSIDE = "<outside>/";

  private record ClassPattern(PathClass pathClass, Pattern pattern) {
    ClassPattern(PathClass pathClass, String regex) {
      this(pathClass, Pattern.compile(regex));
    }
  }

  private Allowlist() {}

  /** The class of {@code path}, or empty when the path is on the allowlist for no class. */
  public static Optional<PathClass> classify(Path root, Path path) {
    String relative = describe(root, path);
    if (relative.startsWith(OUTSIDE)) {
      // nothing outside the storage directory is read
      return Optional.empty();
    }
    for (String segment : relative.split("/", -1)) {
      if (segment.equals(".") || segment.equals("..")) {
        return Optional.empty();
      }
    }
    for (ClassPattern classifier : CLASSIFIERS) {
      if (classifier.pattern().matcher(relative).matches()) {
        return Optional.of(classifier.pathClass());
      }
    }
    return Optional.empty();
  }

  /**
   * The path as the records show it: relative to the storage directory with {@code /} separators ({@code ""} for the root), or
   * {@code <outside>/<file name>} for a path outside it. Never an absolute path.
   */
  public static String describe(Path root, Path path) {
    Path base = root.toAbsolutePath().normalize();
    // The candidate is deliberately not normalized: a ".." segment must stay visible so that classify refuses it.
    Path absolute = path.toAbsolutePath();
    if (absolute.startsWith(base)) {
      List<String> names = new ArrayList<>();
      for (int i = base.getNameCount(); i < absolute.getNameCount(); i++) {
        names.add(absolute.getName(i).toString());
      }
      return String.join("/", names);
    }
    Path name = path.getFileName();
    return OUTSIDE + (name == null ? "" : name.toString());
  }

  /** Whether {@code mode} may touch a path of {@code pathClass}. */
  public static boolean permits(PathClass pathClass, OpenMode mode) {
    return mode.readOnly() && pathClass.modes.contains(mode);
  }

  /** The accesses of a recorded sequence that the allowlist does not permit, in order. */
  public static List<Violation> violations(List<Access> sequence) {
    List<Violation> violations = new ArrayList<>();
    for (Access access : sequence) {
      if (access.pathClass() == null) {
        violations.add(new Violation(access, "path is on no allowlist class"));
      } else if (!access.mode().readOnly()) {
        violations.add(new Violation(access, "mode " + access.mode() + " is not read-only"));
      } else if (!permits(access.pathClass(), access.mode())) {
        violations.add(new Violation(access, "mode " + access.mode() + " is not permitted for " + access.pathClass()));
      }
    }
    return violations;
  }
}
