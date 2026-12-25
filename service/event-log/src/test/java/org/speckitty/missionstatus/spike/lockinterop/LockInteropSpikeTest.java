package org.speckitty.missionstatus.spike.lockinterop;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;
import java.util.stream.Stream;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.json.JsonMapper;

/**
 * The lock-interop spike of #6193 (Mission Write API step 3): does a Java writer exclude, and is it excluded by, the Python writer that
 * takes the interim event-log lock of {@code kernel.event_log_append} ({@code fcntl.flock} on Linux and macOS, {@code msvcrt.locking}
 * on Windows), and do appends from both sides land whole, each once, in each writer's order ({@link AppendedLog})?
 *
 * <p>It tests the locking protocol, not the rows: since #380 it compares no row bytes with the pinned Core peer and runs neither reader
 * (byte parity with Core is retired, ADR-0002 as amended 2026-12-24). Each side writes rows of its own shape; only their
 * {@code event_id}s, which both sides derive alike, name them.
 *
 * <p>It runs only when {@value PythonPeer#PYTHON_ENV} names the interpreter of a synced checkout (the {@code lock-interop} job of
 * {@code service.yml}); an ordinary {@code ./gradlew check} skips it. Each Java lock of {@link #locks()} gets its own
 * repository. Every run writes its observations to {@code build/lock-interop/} (one JSON and one Markdown row per lock), and the
 * verdict the spike report records is read from there. The assertions pin what the spike established, so a JDK or OS change that
 * moves a result turns this red. Report: {@code docs/architecture/services/lock-interop-spike.md}.
 */
@EnabledIfEnvironmentVariable(named = PythonPeer.PYTHON_ENV, matches = ".+")
class LockInteropSpikeTest {

  private static final int PYTHON_WRITERS = 3;
  private static final int JAVA_WRITER = 9;
  private static final int ROUNDS = 60;
  private static final int APPENDS = 100;
  private static final Duration WAIT = Duration.ofSeconds(60);
  private static final Path OUT = Path.of("build", "lock-interop");
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String OS = osKey();

  @TempDir Path repo;

  static Stream<JavaLock> locks() {
    return OS.equals("windows") ? Stream.of(new FileChannelLock()) : Stream.of(new FileChannelLock(), new FlockLock());
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("locks")
  @Timeout(value = 15, unit = TimeUnit.MINUTES)
  void pythonAndJavaWriters(JavaLock lock) throws Exception {
    PythonPeer peer = PythonPeer.fromEnvironment();
    run(repo, "git", "init", "-q");
    Path log = repo.resolve("status.events.jsonl");
    Path lockFile = Path.of(peer.run("lock-path", log.toString()).get("lock_path").asString());
    Files.createDirectories(lockFile.getParent());
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("os", OS);
    result.put("java_lock", lock.name());
    result.put("python_lock", OS.equals("windows") ? "msvcrt.locking" : "fcntl.flock");

    // Harness sanity: each side acquires a free lock (no vacuous "contended").
    assertThat(peer.run("try", log.toString()).get("acquired").asBoolean()).as("python acquires the free lock").isTrue();
    try (JavaLock.Held held = lock.tryAcquire(lockFile)) {
      assertThat(held).as("java acquires the free lock").isNotNull();
    }
    // The Java lock also creates a missing lock file itself (the O_CREAT path, with its variadic mode argument under FFM).
    Path fresh = repo.resolve("fresh.lock");
    try (JavaLock.Held held = lock.tryAcquire(fresh)) {
      assertThat(held).as("java creates and locks a missing lock file").isNotNull();
    }
    if (lock instanceof FlockLock) {
      // Mode 0600, as kernel.locks creates its lock files: proves the variadic mode argument reached open(2) intact.
      assertThat(Files.getPosixFilePermissions(fresh)).containsExactlyInAnyOrder(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);
    }

    result.put("python_holds_java_excluded", pythonHoldsJavaTries(peer, log, lock, lockFile));
    result.put("java_holds_python_excluded", javaHoldsPythonTries(peer, log, lock, lockFile));
    result.putAll(contention(peer, log, lock, lockFile));
    result.putAll(appends(peer, log, lock, lockFile));

    // Zero overlaps is evidence only when the writers really met: Java must have found the lock held by a Python writer at least once.
    boolean excludes =
        (boolean) result.get("python_holds_java_excluded")
            && (boolean) result.get("java_holds_python_excluded")
            && (long) result.get("overlaps") == 0
            && (long) result.get("java_contended") > 0;
    // The appends must really interleave across languages, not run Java before or after the Python writers.
    boolean appendsAccepted =
        (long) result.get("refused_appends") == 0
            && (long) result.get("cross_language_switches") > 0
            && (boolean) result.get("whole_lines")
            && (boolean) result.get("every_append_once")
            && (boolean) result.get("writer_order_kept")
            && (boolean) result.get("java_rows_intact");
    result.put("mutual_exclusion", excludes);
    result.put("verdict", excludes && appendsAccepted ? "GO" : "NO-GO");
    record(result);

    // What the spike established (report section "Verdict"). The JDK lock and flock(2) are independent on Linux; FFM flock(2) is the
    // same lock as Python's on Linux and macOS; macOS's lock manager also makes the JDK's fcntl lock conflict with flock(2); on Windows
    // both sides take byte-range locks that overlap at byte 0.
    if (lock instanceof FlockLock || !OS.equals("linux")) {
      assertThat(result.get("verdict")).as(String.valueOf(result)).isEqualTo("GO");
    }
    if (lock instanceof FileChannelLock && OS.equals("linux")) {
      assertThat(excludes).as("FileChannel.lock and flock(2) are independent on Linux: " + result).isFalse();
    }
  }

  private static boolean pythonHoldsJavaTries(PythonPeer peer, Path log, JavaLock lock, Path lockFile) throws Exception {
    Path dir = Files.createTempDirectory("hold");
    Path ready = dir.resolve("ready");
    Path release = dir.resolve("release");
    Process holder = peer.start("hold", log.toString(), "--ready", ready.toString(), "--release", release.toString());
    awaitFile(ready);
    boolean excluded;
    try (JavaLock.Held held = lock.tryAcquire(lockFile)) {
      excluded = held == null;
    } finally {
      Files.createFile(release);
    }
    PythonPeer.finish(holder);
    return excluded;
  }

  private static boolean javaHoldsPythonTries(PythonPeer peer, Path log, JavaLock lock, Path lockFile) throws Exception {
    try (JavaLock.Held held = lock.tryAcquire(lockFile)) {
      assertThat(held).isNotNull();
      return !peer.run("try", log.toString()).get("acquired").asBoolean();
    }
  }

  /** Every writer, both languages at once, enters a critical section under the lock; an overlap is two holders inside it together. */
  private static Map<String, Object> contention(PythonPeer peer, Path log, JavaLock lock, Path lockFile) throws Exception {
    Path dir = Files.createTempDirectory("contend");
    Path sentinel = dir.resolve("inside");
    List<Process> pythons =
        startAll(peer, dir, i -> List.of("contend", log.toString(), "--sentinel", sentinel.toString(), "--rounds", String.valueOf(ROUNDS)));
    long javaOverlaps = 0;
    long javaContended = 0;
    int javaRounds = 0;
    while (javaRounds < ROUNDS || pythons.stream().anyMatch(Process::isAlive)) {
      // A first, non-blocking attempt counts the rounds in which a Python writer held the lock (proof that the writers met).
      JavaLock.Held probe = lock.tryAcquire(lockFile);
      if (probe == null) {
        javaContended++;
      } else {
        probe.close();
      }
      try (JavaLock.Held held = lock.acquire(lockFile, WAIT)) {
        if (!enterCriticalSection(sentinel)) {
          javaOverlaps++;
        }
      }
      javaRounds++;
      jitter();
    }
    long pythonOverlaps = 0;
    long pythonContended = 0;
    for (Process python : pythons) {
      var report = PythonPeer.json(PythonPeer.finish(python));
      pythonOverlaps += report.get("overlaps").asLong();
      pythonContended += report.get("contended").asLong();
    }
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("rounds", (long) ROUNDS * PYTHON_WRITERS + javaRounds);
    out.put("overlaps", javaOverlaps + pythonOverlaps);
    out.put("java_contended", javaContended);
    out.put("python_contended", pythonContended);
    return out;
  }

  private static boolean enterCriticalSection(Path sentinel) throws IOException, InterruptedException {
    try {
      Files.createFile(sentinel);
    } catch (FileAlreadyExistsException e) {
      return false;
    }
    Thread.sleep(2);
    Files.deleteIfExists(sentinel);
    return true;
  }

  /** Every writer appends rows at once; then the log is checked for what the lock and the append guarantee ({@link AppendedLog}). */
  private static Map<String, Object> appends(PythonPeer peer, Path log, JavaLock lock, Path lockFile) throws Exception {
    Path dir = Files.createTempDirectory("append");
    List<Process> pythons =
        startAll(peer, dir, i -> List.of("append", log.toString(), "--writer", String.valueOf(i + 1), "--count", String.valueOf(APPENDS)));
    Map<Integer, List<String>> appended = new TreeMap<>();
    List<String> javaRows = new ArrayList<>();
    long refused = 0;
    int javaIndex = 0;
    while (javaIndex < APPENDS || pythons.stream().anyMatch(Process::isAlive)) {
      String row = SpikeRows.render(JAVA_WRITER, javaIndex);
      try (JavaLock.Held held = lock.acquire(lockFile, WAIT)) {
        SpikeRows.appendUnderLock(log, row);
        javaRows.add(row);
        appended.computeIfAbsent(JAVA_WRITER, w -> new ArrayList<>()).add(SpikeRows.eventId(JAVA_WRITER, javaIndex));
      } catch (SpikeRows.TornTailException e) {
        refused++;
      }
      javaIndex++;
      jitter();
    }
    for (int i = 0; i < pythons.size(); i++) {
      var report = PythonPeer.json(PythonPeer.finish(pythons.get(i)));
      Set<Integer> refusedIndexes = new HashSet<>();
      report.get("refused").forEach(index -> refusedIndexes.add(index.asInt()));
      refused += refusedIndexes.size();
      int writer = i + 1;
      List<String> ids = appended.computeIfAbsent(writer, w -> new ArrayList<>());
      for (int index = 0; index < APPENDS; index++) {
        if (!refusedIndexes.contains(index)) {
          ids.add(SpikeRows.eventId(writer, index));
        }
      }
    }
    byte[] bytes = Files.readAllBytes(log);
    AppendedLog.Check check = AppendedLog.check(bytes, appended, JAVA_WRITER, javaRows);
    List<String> lines = List.of(new String(bytes, StandardCharsets.UTF_8).split("\n"));

    Map<String, Object> out = new LinkedHashMap<>();
    out.put("rows", check.lines());
    out.put("refused_appends", refused);
    out.put("writer_switches", writerSwitches(lines, false));
    out.put("cross_language_switches", writerSwitches(lines, true));
    out.put("whole_lines", check.wholeLines());
    out.put("every_append_once", check.everyAppendOnce());
    out.put("writer_order_kept", check.writerOrderKept());
    out.put("java_rows_intact", check.javaRowsIntact());
    return out;
  }

  /**
   * How often the writer changes from one line to the next: proof that the appends really interleaved. With {@code crossLanguage},
   * only a change between the Java writer and a Python writer counts.
   */
  private static long writerSwitches(List<String> lines, boolean crossLanguage) {
    String javaActor = "lock-interop-" + JAVA_WRITER;
    long switches = 0;
    for (int i = 1; i < lines.size(); i++) {
      String previous = actor(lines.get(i - 1));
      String current = actor(lines.get(i));
      boolean counts = crossLanguage ? previous.equals(javaActor) != current.equals(javaActor) : !previous.equals(current);
      if (counts) {
        switches++;
      }
    }
    return switches;
  }

  private static String actor(String line) {
    int start = line.indexOf("lock-interop-");
    return start < 0 ? "" : line.substring(start, line.indexOf('"', start));
  }

  /** Starts {@value #PYTHON_WRITERS} Python writers (the arguments of writer {@code i}), waits until each has loaded, then releases them together. */
  private static List<Process> startAll(PythonPeer peer, Path dir, IntFunction<List<String>> arguments) throws Exception {
    Path start = dir.resolve("start");
    List<Process> pythons = new ArrayList<>();
    for (int i = 0; i < PYTHON_WRITERS; i++) {
      Path ready = dir.resolve("ready-" + i);
      List<String> args = new ArrayList<>(arguments.apply(i));
      args.addAll(List.of("--ready", ready.toString(), "--start", start.toString()));
      pythons.add(peer.start(args.toArray(String[]::new)));
    }
    for (int i = 0; i < PYTHON_WRITERS; i++) {
      awaitFile(dir.resolve("ready-" + i));
    }
    Files.createFile(start);
    return pythons;
  }

  private static void awaitFile(Path path) throws IOException, InterruptedException {
    long deadline = System.nanoTime() + WAIT.toNanos();
    while (!Files.exists(path)) {
      if (System.nanoTime() >= deadline) {
        throw new IOException(path + " did not appear within " + WAIT);
      }
      Thread.sleep(10);
    }
  }

  private static void jitter() throws InterruptedException {
    Thread.sleep(ThreadLocalRandom.current().nextInt(0, 6));
  }

  private static void record(Map<String, Object> result) throws IOException {
    Files.createDirectories(OUT);
    String stem = result.get("os") + "-" + result.get("java_lock");
    Files.writeString(OUT.resolve(stem + ".json"), JSON.writeValueAsString(result) + "\n");
    String row =
        "| %s | %s vs %s | %s | %s | %s / %s | %s / %s | %s / %s | %s / %s / %s / %s | %s / %s | **%s** |%n"
            .formatted(
                result.get("os"),
                result.get("java_lock"),
                result.get("python_lock"),
                result.get("python_holds_java_excluded"),
                result.get("java_holds_python_excluded"),
                result.get("overlaps"),
                result.get("rounds"),
                result.get("java_contended"),
                result.get("python_contended"),
                result.get("refused_appends"),
                result.get("rows"),
                result.get("whole_lines"),
                result.get("every_append_once"),
                result.get("writer_order_kept"),
                result.get("java_rows_intact"),
                result.get("cross_language_switches"),
                result.get("writer_switches"),
                result.get("verdict"));
    Files.writeString(OUT.resolve(stem + ".md"), row);
    System.out.println("lock-interop result: " + JSON.writeValueAsString(result));
  }

  private static void run(Path dir, String... command) throws IOException, InterruptedException {
    Process process = new ProcessBuilder(command).directory(dir.toFile()).inheritIO().start();
    assertThat(process.waitFor()).as(String.join(" ", command)).isZero();
  }

  private static String osKey() {
    String name = System.getProperty("os.name").toLowerCase(Locale.ROOT);
    if (name.contains("win")) {
      return "windows";
    }
    return name.contains("mac") ? "macos" : "linux";
  }
}
