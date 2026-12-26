package org.speckitty.missionstatus.testsupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.speckitty.missionstatus.application.query.port.out.dto.LedgerEnd;
import org.speckitty.missionstatus.application.query.port.out.dto.LedgerRead;
import org.speckitty.missionstatus.application.query.port.out.dto.LedgerStamp;
import org.speckitty.missionstatus.application.query.port.out.dto.LedgerWindow;
import org.speckitty.missionstatus.application.query.port.out.dto.MissionRef;
import org.speckitty.missionstatus.application.query.port.out.exceptions.SourceFault;
import org.speckitty.missionstatus.domain.readmodel.cursor.StreamCursor;
import org.speckitty.missionstatus.domain.model.LedgerLine;
import org.speckitty.missionstatus.domain.model.LineKind;
import org.speckitty.missionstatus.domain.model.MalformedReason;
import org.speckitty.missionstatus.domain.model.TailClassification;
import org.speckitty.missionstatus.testsupport.InMemoryMissionEventSource.Op;

/** FR-013: the in-memory source takes raw bytes and gives typed results; it is the production decoder that makes the lines. */
class InMemoryMissionEventSourceTest {

  private static final String LEDGER = Rows.status(Rows.id(1), "2026-09-01T10:00:00Z", "WP01", "planned", "claimed") + Rows.status(Rows.id(2), "2026-09-01T10:05:00Z", "WP01", "claimed", "in_progress");

  private static InMemoryMissionEventSource source(String ledger) {
    return InMemoryMissionEventSource.from(FixtureSpec.of(FixtureSpec.Mission.of("m", Rows.ALPHA_ID, ledger)));
  }

  @Test
  void noPublicConstructorOrFactoryAcceptsALedgerLine() {
    for (Class<?> type : new Class<?>[] {InMemoryMissionEventSource.class, FixtureSpec.class, FixtureSpec.Mission.class, FixtureFactory.class}) {
      for (Constructor<?> constructor : type.getConstructors()) {
        assertThat(Arrays.stream(constructor.getParameterTypes())).as(type + " constructor").doesNotContain(LedgerLine.class);
      }
      for (Method method : type.getMethods()) {
        if (Modifier.isStatic(method.getModifiers()) && method.getReturnType().isAssignableFrom(type)) {
          assertThat(Arrays.stream(method.getParameterTypes())).as(type + "." + method.getName()).doesNotContain(LedgerLine.class);
        }
        assertThat(Arrays.stream(method.getParameterTypes()).filter(parameter -> parameter == LedgerLine.class || parameter == LineKind.class)).as(method.toString()).isEmpty();
      }
    }
  }

  @Test
  void rawBytesAreDecodedThroughTheProductionDecoder() {
    InMemoryMissionEventSource source = source(LEDGER + "not json\n" + "{\"half\":");

    LedgerRead read = source.readLedger(new MissionRef(Rows.ALPHA_ID), source.stampLedger(new MissionRef(Rows.ALPHA_ID)));

    assertThat(read.lines()).hasSize(3);
    assertThat(read.lines().get(0).kind()).isInstanceOf(LineKind.Referenced.class);
    assertThat(read.lines().get(2).kind()).isEqualTo(new LineKind.Malformed(MalformedReason.NOT_JSON));
    assertThat(read.tail()).isEqualTo(TailClassification.NON_WHITESPACE);
  }

  @Test
  void aStampChangesWithEveryWriteAndNotWithoutOne() {
    InMemoryMissionEventSource source = source(LEDGER);
    MissionRef ref = new MissionRef(Rows.ALPHA_ID);
    LedgerStamp first = source.stampLedger(ref);

    assertThat(source.stampLedger(ref)).isEqualTo(first);
    source.appendLedger("m", Rows.status("a3", "2026-09-01T10:10:00Z", "WP01", "in_progress", "for_review"));
    LedgerStamp appended = source.stampLedger(ref);
    source.replaceLedger("m", LEDGER.getBytes(StandardCharsets.UTF_8));

    assertThat(appended).isNotEqualTo(first);
    assertThat(source.stampLedger(ref)).isNotEqualTo(first);
    assertThat(source.calls("stampLedger")).isEqualTo(4);
  }

  @Test
  void aWindowReportsSizeAlignmentAndThePrecedingLinesDigest() {
    InMemoryMissionEventSource source = source(LEDGER);
    MissionRef ref = new MissionRef(Rows.ALPHA_ID);
    long firstLine = LEDGER.indexOf('\n') + 1;
    String firstLineText = LEDGER.substring(0, (int) firstLine);

    LedgerWindow whole = source.readLedgerFrom(ref, 0);
    LedgerWindow second = source.readLedgerFrom(ref, firstLine);
    LedgerWindow middle = source.readLedgerFrom(ref, 5);
    LedgerWindow beyond = source.readLedgerFrom(ref, LEDGER.length() + 10);

    assertThat(whole.lines()).hasSize(2);
    assertThat(whole.precedingLineSha256()).isEqualTo(StreamCursor.start().invariant());
    assertThat(second.lines()).hasSize(1);
    assertThat(second.aligned()).isTrue();
    assertThat(second.precedingLineSha256()).isEqualTo(StreamCursor.digestOf(firstLineText.getBytes(StandardCharsets.UTF_8)));
    assertThat(second.size()).isEqualTo(LEDGER.length());
    assertThat(middle.aligned()).isFalse();
    assertThat(beyond.size()).isEqualTo(LEDGER.length());
    assertThat(beyond.lines()).isEmpty();
  }

  @Test
  void anEmptyLedgerHasNoLineAndADeletedOneIsAVanishedMission() {
    InMemoryMissionEventSource source = source(null);
    MissionRef ref = new MissionRef(Rows.ALPHA_ID);

    assertThat(source.readLedger(ref, source.stampLedger(ref)).lines()).isEmpty();
    assertThat(source.readLedgerFrom(ref, 0).size()).isZero();
    source.appendLedger("m", LEDGER);
    assertThat(source.readLedgerFrom(ref, 0).lines()).hasSize(2);
    source.deleteLedger("m");
    assertThatThrownBy(() -> source.readLedgerFrom(ref, 0)).isInstanceOf(SourceFault.class);
    assertThat(source.listMissions()).isEmpty();
  }

  @Test
  void aStampChangesWhenAnUnterminatedTailIsWrittenAndTheTailLeavesTheTerminatedPrefixAlone() {
    InMemoryMissionEventSource without = source(LEDGER);
    InMemoryMissionEventSource with = source(LEDGER + "{\"hal");
    MissionRef ref = new MissionRef(Rows.ALPHA_ID);

    assertThat(with.readLedgerFrom(ref, 0).tail()).isEqualTo(TailClassification.NON_WHITESPACE);
    assertThat(with.readLedgerFrom(ref, 0).lines()).as("the tail is not a line").isEqualTo(without.readLedgerFrom(ref, 0).lines());
    assertThat(with.stampLedger(ref)).as("the stamp covers the file length, so a writer in mid-line changes it").isNotEqualTo(without.stampLedger(ref));
    assertThat(without.stampLedger(ref)).isEqualTo(source(LEDGER).stampLedger(ref));
  }

  @Test
  void theEndReadAgreesWithTheStampAndTheWholeReadBaseline() {
    InMemoryMissionEventSource source = source(LEDGER + "{\"hal");
    MissionRef ref = new MissionRef(Rows.ALPHA_ID);

    LedgerEnd end = source.ledgerEnd(ref);
    LedgerRead whole = source.readLedger(ref, source.stampLedger(ref));

    assertThat(end.offset()).as("the terminated length: the tail is not part of the position").isEqualTo(whole.lines().stream().mapToLong(LedgerLine::byteLength).sum());
    assertThat(end.invariant()).isEqualTo(whole.lines().getLast().rawLineSha256());
    assertThat(end.stamp()).isEqualTo(source.stampLedger(ref));
    InMemoryMissionEventSource absent = source(null);
    assertThat(absent.ledgerEnd(ref)).as("an absent ledger ends at zero with the digest of nothing").isEqualTo(new LedgerEnd(0, StreamCursor.start().invariant(), absent.stampLedger(ref)));
  }

  @Test
  void faultsCanBeInjectedPerOperationAndCleared() {
    InMemoryMissionEventSource source = source(LEDGER);
    MissionRef ref = new MissionRef(Rows.ALPHA_ID);
    for (Op op : Op.values()) {
      source.inject("m", op, SourceFault.Kind.LEDGER_UNREADABLE);
    }

    assertThatThrownBy(() -> source.stampLedger(ref)).isInstanceOf(SourceFault.class);
    assertThatThrownBy(() -> source.stampLedger(ref)).isInstanceOf(SourceFault.class);
    assertThatThrownBy(() -> source.readLedger(ref, null)).isInstanceOf(SourceFault.class);
    assertThatThrownBy(() -> source.readLedgerFrom(ref, 0)).isInstanceOf(SourceFault.class);
    source.clear("m", Op.STAMP);
    assertThat(source.stampLedger(ref)).isNotNull();
    source.injectUnexpected("m", Op.STAMP);
    assertThatThrownBy(() -> source.stampLedger(ref)).isInstanceOf(IllegalStateException.class);
  }

  @Test
  void aRemovedMissionVanishesFromTheListingAndEveryOperation() {
    InMemoryMissionEventSource source = source(LEDGER);
    source.removeMission("m");

    assertThat(source.listMissions()).isEmpty();
    assertThatThrownBy(() -> source.stampLedger(new MissionRef(Rows.ALPHA_ID))).isInstanceOfSatisfying(SourceFault.class, fault -> assertThat(fault.kind()).isEqualTo(SourceFault.Kind.VANISHED));
    assertThatThrownBy(() -> source.appendLedger("m", "x")).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void theListingIsInIdOrderAndCanFail() {
    InMemoryMissionEventSource source =
        InMemoryMissionEventSource.from(
            FixtureSpec.of(
                FixtureSpec.Mission.of("b", Rows.BETA_ID, null),
                FixtureSpec.Mission.of("a", Rows.ALPHA_ID, null)));

    assertThat(source.listMissions()).extracting(MissionRef::missionId).containsExactly(Rows.ALPHA_ID, Rows.BETA_ID);
    source.failListing(SourceFault.Kind.DIR_UNREADABLE);
    assertThatThrownBy(source::listMissions).isInstanceOf(SourceFault.class);
    assertThat(source.calls("listMissions")).isEqualTo(2);
    source.resetCalls();
    assertThat(source.calls("listMissions")).isZero();
  }
}
