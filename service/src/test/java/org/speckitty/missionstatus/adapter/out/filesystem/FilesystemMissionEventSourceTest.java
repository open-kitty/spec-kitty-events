package org.speckitty.missionstatus.adapter.out.filesystem;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.speckitty.missionstatus.adapter.out.filesystem.Allowlist.Access;
import org.speckitty.missionstatus.adapter.out.filesystem.Allowlist.OpenMode;
import org.speckitty.missionstatus.adapter.out.filesystem.Allowlist.PathClass;
import org.speckitty.missionstatus.application.query.port.out.dto.LedgerRead;
import org.speckitty.missionstatus.application.query.port.out.dto.LedgerStamp;
import org.speckitty.missionstatus.application.query.port.out.dto.LedgerWindow;
import org.speckitty.missionstatus.application.query.port.out.dto.MissionRef;
import org.speckitty.missionstatus.application.query.port.out.exceptions.SourceFault;
import org.speckitty.missionstatus.application.query.port.out.exceptions.SourceFault.Kind;
import org.speckitty.missionstatus.domain.fold.LedgerLine;
import org.speckitty.missionstatus.domain.wire.StoredLine;
import org.speckitty.missionstatus.domain.model.TailClassification;
import org.speckitty.missionstatus.testsupport.Rows;

/**
 * The Mission-level operations of {@link FilesystemMissionEventSource} over a storage directory (spec-kitty-events#418): listing and the
 * ledger trio (stamp, read, window), at the port, with the failure-table rows L1, L2, L4/L4b, L6, L9 and L11 realised on real files and by
 * fault injection.
 */
class FilesystemMissionEventSourceTest {

  private static final String NAME = AdapterServiceHarness.ALPHA;
  private static final String ID = Rows.ALPHA_ID;
  private static final String EMPTY_SHA = sha(new byte[0]);

  @TempDir Path sandbox;
  Path root;
  RecordingAllowlistAccess recorder;
  FilesystemMissionEventSource source;
  MissionRef ref = new MissionRef(ID);

  @BeforeEach
  void setUp() throws IOException {
    root = Files.createDirectory(sandbox.resolve("project"));
    recorder = new RecordingAllowlistAccess(root);
    source = new FilesystemMissionEventSource(root, recorder);
  }

  static String sha(byte[] bytes) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    } catch (java.security.NoSuchAlgorithmException impossible) {
      throw new IllegalStateException(impossible);
    }
  }

  private Path dir() {
    return root.resolve(ID);
  }

  private Path ledger() {
    return dir().resolve("status.events.jsonl");
  }

  private void mission(String ledgerText) {
    AdapterServiceHarness.mission(root, NAME, ID, "2026-09-01T09:00:00+00:00", ledgerText);
  }

  private void ledgerBytes(byte[] bytes) {
    AdapterServiceHarness.writeBytes(ledger(), bytes);
  }

  private static Kind faultOf(Runnable call) {
    try {
      call.run();
    } catch (SourceFault fault) {
      return fault.kind();
    }
    return null;
  }

  private static byte[] bytes(String text) {
    return text.getBytes(StandardCharsets.UTF_8);
  }

  private static String row(int n, String from, String to) {
    return AdapterServiceHarness.laneRow(n, "WP01", from, to);
  }

  // ---- listing (L11) and the Mission folder (L6, L9) ----------------------------------------------------------------------------

  @Test
  void theListingNamesTheMissionsOfTheStorageByIdAndReadsNoMetaJson() throws IOException {
    AdapterServiceHarness.mission(root, "b", Rows.BETA_ID, null, null);
    mission(null);
    Files.createDirectories(root.resolve("no-ledger-here"));
    AdapterServiceHarness.write(root.resolve(Rows.GAMMA_ID).resolve("meta.json"), "{}");
    assertThat(source.listMissions()).extracting(MissionRef::missionId).containsExactly(ID, Rows.BETA_ID);
    assertThat(recorder.accesses()).extracting(Access::path).noneMatch(path -> path.endsWith("meta.json"));
  }

  @Test
  void anAbsentStorageDirectoryListsNothing() throws IOException {
    Files.delete(root);
    assertThat(source.listMissions()).isEmpty();
  }

  @Test
  void anUnlistableStorageDirectoryIsADirectoryFaultRowL11() {
    mission(null);
    recorder.failWhen(access -> access.pathClass() == PathClass.STORAGE_DIR && access.mode() == OpenMode.LIST, () -> new AccessDeniedException("injected"));
    assertThat(faultOf(source::listMissions)).isEqualTo(Kind.DIR_UNREADABLE);
  }

  @Test
  void aMissionFolderThatIsASymbolicLinkIsRowL9() throws IOException {
    Path real = sandbox.resolve("real-mission");
    AdapterServiceHarness.write(real.resolve("status.events.jsonl"), row(1, "planned", "claimed"));
    SymlinkSupport.link(dir(), real);
    assertThat(source.listMissions()).extracting(MissionRef::missionId).containsExactly(ID);
    assertThat(faultOf(() -> source.stampLedger(ref))).isEqualTo(Kind.PATH_REFUSED);
    assertThat(faultOf(() -> source.readLedger(ref, LedgerStamp.of()))).isEqualTo(Kind.PATH_REFUSED);
    assertThat(faultOf(() -> source.readLedgerFrom(ref, 0))).isEqualTo(Kind.PATH_REFUSED);
  }

  @Test
  void aMissionFolderThatVanishedIsRowL6OnEveryOperation() throws IOException {
    mission(row(1, "planned", "claimed"));
    Files.delete(ledger());
    Files.delete(dir());
    assertThat(faultOf(() -> source.stampLedger(ref))).isEqualTo(Kind.VANISHED);
    assertThat(faultOf(() -> source.readLedger(ref, LedgerStamp.of()))).isEqualTo(Kind.VANISHED);
    assertThat(faultOf(() -> source.readLedgerFrom(ref, 0))).isEqualTo(Kind.VANISHED);
  }

  @Test
  void aMissionIdOutsideTheGrammarIsRefusedBeforeAnyAccess() {
    for (String hostile : List.of("..", "../outside", "", ID.toLowerCase(java.util.Locale.ROOT), ID + "/x", "kitty-specs/m")) {
      recorder.clear();
      assertThat(faultOf(() -> source.stampLedger(new MissionRef(hostile)))).as(hostile).isEqualTo(Kind.PATH_REFUSED);
      assertThat(recorder.accesses()).as(hostile).isEmpty();
    }
  }

  // ---- ledger: absent, unreadable (L1, L2) -------------------------------------------------------------------------------------

  /** #418: a Mission of the storage is a folder that holds its ledger; a folder whose ledger is gone is a vanished Mission (row L1). */
  @Test
  void aFolderWithoutItsLedgerIsAVanishedMissionRowL1AndAnEmptyLedgerReadsAsNoRow() throws IOException {
    mission(null);
    LedgerStamp stamp = source.stampLedger(ref);
    assertThat(source.stampLedger(ref)).isEqualTo(stamp);
    assertThat(source.readLedger(ref, stamp)).isEqualTo(new LedgerRead(List.of(), TailClassification.NONE));
    assertThat(source.readLedgerFrom(ref, 0)).isEqualTo(new LedgerWindow(0, true, EMPTY_SHA, List.of(), TailClassification.NONE));
    ledgerBytes(bytes(row(1, "planned", "claimed")));
    assertThat(source.stampLedger(ref)).as("an append changes the stamp").isNotEqualTo(stamp);
    Files.delete(ledger());
    assertThat(faultOf(() -> source.stampLedger(ref))).isEqualTo(Kind.VANISHED);
    assertThat(faultOf(() -> source.readLedger(ref, stamp))).isEqualTo(Kind.VANISHED);
    assertThat(faultOf(() -> source.readLedgerFrom(ref, 0))).isEqualTo(Kind.VANISHED);
    assertThat(source.listMissions()).isEmpty();
  }

  @Test
  void aLedgerThatIsASymbolicLinkIsRowL2AndTheTargetIsNeverRead() throws IOException {
    mission(null);
    Path target = sandbox.resolve("elsewhere.jsonl");
    AdapterServiceHarness.write(target, row(1, "planned", "claimed"));
    SymlinkSupport.link(ledger(), target);
    assertThat(faultOf(() -> source.stampLedger(ref))).isEqualTo(Kind.LEDGER_UNREADABLE);
    assertThat(faultOf(() -> source.readLedger(ref, LedgerStamp.of()))).isEqualTo(Kind.LEDGER_UNREADABLE);
    assertThat(faultOf(() -> source.readLedgerFrom(ref, 0))).isEqualTo(Kind.LEDGER_UNREADABLE);
    assertThat(recorder.accesses()).noneMatch(a -> a.mode() == OpenMode.READ && a.pathClass() == PathClass.LEDGER);
  }

  @Test
  void aLedgerThatIsADirectoryIsRowL2() throws IOException {
    mission(null);
    Files.deleteIfExists(ledger());
    Files.createDirectories(ledger());
    assertThat(faultOf(() -> source.stampLedger(ref))).isEqualTo(Kind.LEDGER_UNREADABLE);
  }

  @Test
  void anOsUnreadableLedgerIsRowL2ByFaultInjectionOnEveryOperation() {
    mission(row(1, "planned", "claimed"));
    recorder.failWhen(access -> access.pathClass() == PathClass.LEDGER && access.mode() == OpenMode.READ, () -> new AccessDeniedException("injected"));
    assertThat(faultOf(() -> source.stampLedger(ref))).isEqualTo(Kind.LEDGER_UNREADABLE);
    assertThat(faultOf(() -> source.readLedger(ref, LedgerStamp.of()))).isEqualTo(Kind.LEDGER_UNREADABLE);
    assertThat(faultOf(() -> source.readLedgerFrom(ref, 0))).isEqualTo(Kind.LEDGER_UNREADABLE);
  }

  @Test
  void aLedgerThatCannotBeStatedIsRowL2() {
    mission(row(1, "planned", "claimed"));
    recorder.failWhen(access -> access.pathClass() == PathClass.LEDGER && access.mode() == OpenMode.STAT, () -> new AccessDeniedException("injected"));
    assertThat(faultOf(() -> source.stampLedger(ref))).isEqualTo(Kind.LEDGER_UNREADABLE);
  }

  @Test
  void noFaultMessageEverCarriesAPath() throws IOException {
    mission(null);
    Files.delete(ledger());
    Files.createDirectories(ledger());
    SourceFault fault = org.junit.jupiter.api.Assertions.assertThrows(SourceFault.class, () -> source.stampLedger(ref));
    assertThat(fault.getMessage()).isEqualTo("LEDGER_UNREADABLE");
    assertThat(fault.getCause()).isNull();
    assertThat(fault.toString()).doesNotContain(sandbox.toString()).doesNotContain(NAME);
  }

  // ---- ledger: read and tail classification -----------------------------------------------------------------------------------

  @Test
  void theWholeLedgerIsDecodedThroughTheCodec() {
    String ledger = row(1, "planned", "claimed") + "\n" + row(2, "claimed", "in_progress") + "not json\n";
    mission(ledger);
    LedgerRead read = source.readLedger(ref, source.stampLedger(ref));
    assertThat(read.tail()).isEqualTo(TailClassification.NONE);
    assertThat(read.lines()).hasSize(4);
    assertThat(read.lines().get(0).line()).isInstanceOf(StoredLine.Stored.class);
    assertThat(read.lines().get(1).line()).isInstanceOf(StoredLine.Blank.class);
    assertThat(read.lines().get(3).line()).isInstanceOf(StoredLine.Unparseable.class);
    assertThat(read.lines()).extracting(LedgerLine::lineNumber).containsExactly(1L, 2L, 3L, 4L);
    assertThat(read.lines().get(0).rawLineSha256()).isEqualTo(sha(bytes(row(1, "planned", "claimed"))));
  }

  @ParameterizedTest(name = "tail [{0}]")
  @ValueSource(strings = {"{\"event_id\":\"x\",\"at\":\"2026", "{\"a\":1}", "x", "   x"})
  void anUnterminatedNonWhitespaceTailIsClassifiedNonWhitespaceRowsL4AndL4b(String tail) {
    mission(row(1, "planned", "claimed") + tail);
    LedgerRead read = source.readLedger(ref, source.stampLedger(ref));
    assertThat(read.tail()).isEqualTo(TailClassification.NON_WHITESPACE);
    assertThat(read.lines()).as("the tail is never decoded as a line").hasSize(1);
  }

  @ParameterizedTest(name = "whitespace tail {index}")
  @ValueSource(strings = {" ", "\t", "  \t ", "\u000b\u000c", " ", " ", "\u0085", "\r"})
  void anUnterminatedWhitespaceTailIsClassifiedWhitespaceWithPythonStripSemantics(String tail) {
    mission(row(1, "planned", "claimed") + tail);
    LedgerRead read = source.readLedger(ref, source.stampLedger(ref));
    assertThat(read.tail()).isEqualTo(TailClassification.WHITESPACE);
    assertThat(read.lines()).hasSize(1);
  }

  @Test
  void aTailThatIsNotUtf8IsNonWhitespace() {
    ledgerBytesWithTail(new byte[] {(byte) 0xff, (byte) 0xfe});
    assertThat(source.readLedger(ref, source.stampLedger(ref)).tail()).isEqualTo(TailClassification.NON_WHITESPACE);
  }

  private void ledgerBytesWithTail(byte[] tail) {
    mission(row(1, "planned", "claimed"));
    byte[] head = bytes(row(1, "planned", "claimed"));
    byte[] all = new byte[head.length + tail.length];
    System.arraycopy(head, 0, all, 0, head.length);
    System.arraycopy(tail, 0, all, head.length, tail.length);
    ledgerBytes(all);
  }

  @Test
  void aCarriageReturnStaysInTheRawLineForPositionAndDigest() {
    String lf = row(1, "planned", "claimed");
    String crlf = lf.substring(0, lf.length() - 1) + "\r\n";
    mission(crlf);
    LedgerRead read = source.readLedger(ref, source.stampLedger(ref));
    assertThat(read.lines()).hasSize(1);
    assertThat(read.lines().get(0).byteLength()).isEqualTo(crlf.length());
    assertThat(read.lines().get(0).rawLineSha256()).isEqualTo(sha(bytes(crlf))).isNotEqualTo(sha(bytes(lf)));
    LedgerWindow window = source.readLedgerFrom(ref, crlf.length());
    assertThat(window.aligned()).isTrue();
    assertThat(window.precedingLineSha256()).isEqualTo(sha(bytes(crlf)));
  }

  // ---- stamp ----------------------------------------------------------------------------------------------------------------------

  @Test
  void aStampIsValueEqualWhileNothingChangesAndIsOpaque() {
    mission(row(1, "planned", "claimed"));
    LedgerStamp first = source.stampLedger(ref);
    assertThat(source.stampLedger(ref)).isEqualTo(first).hasSameHashCodeAs(first);
    assertThat(first.toString()).isEqualTo("LedgerStamp");
  }

  @Test
  void aStampChangesWhenTheLedgerGrowsOrItsTailChangesOrItsTimeMoves() throws IOException {
    mission(row(1, "planned", "claimed"));
    FileTime fixed = FileTime.from(Instant.parse("2026-09-01T10:00:00+00:00"));
    Files.setLastModifiedTime(ledger(), fixed);
    LedgerStamp base = source.stampLedger(ref);

    ledgerBytes(bytes(row(1, "planned", "claimed") + row(2, "claimed", "in_progress")));
    Files.setLastModifiedTime(ledger(), fixed);
    LedgerStamp grown = source.stampLedger(ref);
    assertThat(grown).as("size and last-line digest").isNotEqualTo(base);

    ledgerBytes(bytes(row(1, "planned", "claimed") + row(2, "claimed", "in_progress") + "{\"half"));
    Files.setLastModifiedTime(ledger(), fixed);
    assertThat(source.stampLedger(ref)).as("an unterminated tail: size differs").isNotEqualTo(grown);

    ledgerBytes(bytes(row(1, "planned", "claimed") + row(2, "claimed", "in_progress")));
    Files.setLastModifiedTime(ledger(), FileTime.from(Instant.parse("2026-09-01T10:00:01+00:00")));
    assertThat(source.stampLedger(ref)).as("only the modification time differs").isNotEqualTo(grown);
  }

  @Test
  void theStampReadsOnlyTheFinalLinesNotTheWholeLedger() {
    StringBuilder big = new StringBuilder();
    for (int n = 1; n <= 2000; n++) {
      big.append(row(n % 60 + 1, "planned", "claimed"));
    }
    mission(big.toString());
    recorder.clear();
    source.stampLedger(ref);
    assertThat(recorder.accesses().stream().filter(a -> a.pathClass() == PathClass.LEDGER).map(Access::mode)).containsExactly(OpenMode.STAT, OpenMode.READ);
  }

  // ---- window --------------------------------------------------------------------------------------------------------------------

  @Test
  void aWindowFromAnAlignedOffsetHoldsTheLaterLinesNumberedFromOne() {
    String one = row(1, "planned", "claimed");
    String two = row(2, "claimed", "in_progress");
    String three = row(3, "in_progress", "for_review");
    mission(one + two + three);

    LedgerWindow zero = source.readLedgerFrom(ref, 0);
    assertThat(zero.size()).isEqualTo(one.length() + two.length() + three.length());
    assertThat(zero.aligned()).isTrue();
    assertThat(zero.precedingLineSha256()).isEqualTo(EMPTY_SHA);
    assertThat(zero.lines()).extracting(LedgerLine::lineNumber).containsExactly(1L, 2L, 3L);

    LedgerWindow afterOne = source.readLedgerFrom(ref, one.length());
    assertThat(afterOne.aligned()).isTrue();
    assertThat(afterOne.precedingLineSha256()).isEqualTo(sha(bytes(one)));
    assertThat(afterOne.lines()).extracting(LedgerLine::lineNumber).containsExactly(1L, 2L);
    assertThat(afterOne.lines().get(0).rawLineSha256()).isEqualTo(sha(bytes(two)));

    LedgerWindow afterTwo = source.readLedgerFrom(ref, one.length() + two.length());
    assertThat(afterTwo.precedingLineSha256()).isEqualTo(sha(bytes(two)));
    assertThat(afterTwo.lines()).hasSize(1);

    long end = one.length() + two.length() + three.length();
    LedgerWindow atEnd = source.readLedgerFrom(ref, end);
    assertThat(atEnd.aligned()).isTrue();
    assertThat(atEnd.precedingLineSha256()).isEqualTo(sha(bytes(three)));
    assertThat(atEnd.lines()).isEmpty();
    assertThat(atEnd.tail()).isEqualTo(TailClassification.NONE);
    assertThat(atEnd.size()).isEqualTo(end);
  }

  @Test
  void aWindowCarriesTheTailClassificationOfWhatFollowsItsLastNewline() {
    String one = row(1, "planned", "claimed");
    mission(one + "{\"half");
    assertThat(source.readLedgerFrom(ref, one.length()).tail()).isEqualTo(TailClassification.NON_WHITESPACE);
    assertThat(source.readLedgerFrom(ref, one.length()).lines()).isEmpty();
    AdapterServiceHarness.write(ledger(), one + "  ");
    assertThat(source.readLedgerFrom(ref, one.length()).tail()).isEqualTo(TailClassification.WHITESPACE);
  }

  @Test
  void anOffsetInsideALineIsNotAligned() {
    String one = row(1, "planned", "claimed");
    mission(one + row(2, "claimed", "in_progress"));
    LedgerWindow middle = source.readLedgerFrom(ref, 10);
    assertThat(middle.aligned()).isFalse();
    assertThat(middle.lines()).isEmpty();
    assertThat(middle.precedingLineSha256()).isEqualTo(EMPTY_SHA);
    assertThat(middle.size()).isEqualTo((long) (one + row(2, "claimed", "in_progress")).length());
  }

  @Test
  void anOffsetPastTheEndIsNotAlignedAndHoldsNothing() {
    mission(row(1, "planned", "claimed"));
    long size = row(1, "planned", "claimed").length();
    LedgerWindow past = source.readLedgerFrom(ref, size + 5);
    assertThat(past.aligned()).isFalse();
    assertThat(past.lines()).isEmpty();
    assertThat(past.size()).isEqualTo(size);
    assertThat(past.precedingLineSha256()).isEqualTo(EMPTY_SHA);
  }

  @Test
  void aBlankLineIsTheLineThatEndsTheOffsetWhenItIsTheLastOne() {
    String one = row(1, "planned", "claimed");
    mission(one + "\n");
    LedgerWindow window = source.readLedgerFrom(ref, one.length() + 1);
    assertThat(window.aligned()).isTrue();
    assertThat(window.precedingLineSha256()).as("DD-92: the blank line, not the last non-blank one").isEqualTo(sha(bytes("\n"))).isNotEqualTo(sha(bytes(one)));
  }

  @Test
  void aNegativeOffsetIsNotAlignedAndHoldsNothing() {
    mission(row(1, "planned", "claimed"));
    LedgerWindow window = source.readLedgerFrom(ref, -1);
    assertThat(window.aligned()).isFalse();
    assertThat(window.lines()).isEmpty();
  }

  @Test
  void aLineLongerThanTheReadChunkIsDigestedWhole() {
    String longRow = "{\"pad\":\"" + "x".repeat(200_000) + "\"}\n";
    String one = row(1, "planned", "claimed");
    mission(one + longRow + one);
    long afterLong = one.length() + longRow.length();
    LedgerWindow window = source.readLedgerFrom(ref, afterLong);
    assertThat(window.precedingLineSha256()).isEqualTo(sha(bytes(longRow)));
    assertThat(window.lines()).hasSize(1);
    LedgerStamp stamp = source.stampLedger(ref);
    ledgerBytes(bytes(one + longRow));
    assertThat(source.stampLedger(ref)).isNotEqualTo(stamp);
    LedgerRead read = source.readLedger(ref, source.stampLedger(ref));
    assertThat(read.lines()).hasSize(2);
  }
}
