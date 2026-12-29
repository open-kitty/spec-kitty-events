package org.speckitty.commandcli.application.write;

import static org.assertj.core.api.Assertions.assertThat;
import static org.speckitty.commandcli.domain.authority.Lines.annotation;
import static org.speckitty.commandcli.domain.authority.Lines.transition;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;
import org.speckitty.commandcli.adapter.out.statuslog.EventLogRowCodec;
import org.speckitty.commandcli.application.write.port.MissionRef;
import org.speckitty.commandcli.application.write.port.RowCodec;
import org.speckitty.commandcli.application.write.port.StatusLog;
import org.speckitty.commandcli.domain.authority.Authority;
import org.speckitty.commandcli.domain.authority.Lines;
import org.speckitty.commandcli.domain.service.RefusalCode;
import org.speckitty.commandcli.domain.service.RefusalReason;

/**
 * The write service over an in-memory ledger (FR-008, FR-026, FR-037, FR-038, #440): continuity in event_id order, no time refusal, keyed
 * retries decided from the ledger, a defect answered SERVICE_FAULT, and the port outcomes mapped to their codes.
 */
class WriteServiceTest {
  private static final String MISSION = Lines.MISSION;
  private static final RowCodec CODEC = new EventLogRowCodec();

  private final MemoryLog log = new MemoryLog();
  private final WriteService service = new WriteService(log, CODEC, new WriteTurn(), new Authority(), Duration.ofSeconds(2), System::nanoTime);

  @Test
  void theFirstWriteOfAMissionCreatesItsLedgerAsJcsLines() {
    WriteOutcome outcome = service.write(unit(null, transition("WP01", null, "planned")));

    assertThat(outcome).isInstanceOf(WriteOutcome.Acked.class);
    String text = log.text();
    assertThat(text).startsWith("{\"event_id\":\"").endsWith("}\n").contains("\"row\":{\"actor\":\"claude\"");
    assertThat(CODEC.decode(log.bytes).values()).singleElement().isInstanceOf(org.speckitty.missionstatus.domain.wire.StoredLine.Stored.class);
  }

  @Test
  void aRefusedFirstWriteCreatesNothing() {
    WriteOutcome outcome = service.write(unit(null, transition("WP01", "planned", "claimed")));

    assertThat(outcome).isInstanceOfSatisfying(WriteOutcome.Refused.class, refused -> {
      assertThat(refused.code()).isEqualTo(RefusalCode.TRANSITION_REJECTED);
      assertThat(refused.reason()).isEqualTo(RefusalReason.STALE_FROM_LANE);
    });
    assertThat(log.exists).isFalse();
  }

  @Test
  void aDelayedObservationIsRecorded() {
    service.write(unit(null, transition("WP01", null, "planned", "2026-12-26T12:00:00+00:00")));

    assertThat(service.write(unit(null, transition("WP01", "planned", "claimed", "2026-12-26T08:00:00+00:00"))))
        .isInstanceOf(WriteOutcome.Acked.class);
  }

  @Test
  void aKeyedRetryOfACompleteWriteAppendsNothingAndAnswersTheSameIds() {
    WriteOutcome.Acked first = (WriteOutcome.Acked) service.write(unit("k-1", transition("WP01", null, "planned"), claim()));
    byte[] after = log.bytes.clone();
    int syncs = log.syncs;

    WriteOutcome.Acked retry = (WriteOutcome.Acked) service.write(unit("k-1", transition("WP01", null, "planned"), claim()));

    assertThat(retry.units()).isEqualTo(first.units());
    assertThat(retry.appendedLines()).isZero();
    assertThat(log.bytes).isEqualTo(after);
    assertThat(log.syncs).as("the ledger as it stands is synced before the answer (#419)").isEqualTo(syncs + 1);
  }

  @Test
  void aKeyedRetryOfAWriteCutShortAppendsOnlyTheMissingRows() {
    WriteOutcome.Acked first = (WriteOutcome.Acked) service.write(unit("k-1", transition("WP01", null, "planned"), claim()));
    String text = log.text();
    log.bytes = text.substring(0, text.indexOf('\n') + 1).getBytes(StandardCharsets.UTF_8);

    WriteOutcome.Acked retry = (WriteOutcome.Acked) service.write(unit("k-1", transition("WP01", null, "planned"), claim()));

    assertThat(retry.units().getFirst().eventIds().getFirst()).isEqualTo(first.units().getFirst().eventIds().getFirst());
    assertThat(retry.appendedLines()).isOne();
    assertThat(log.text().lines()).hasSize(2);
  }

  @Test
  void aKeyReusedForOtherRowsIsRefusedAndAnUnkeyedRetryAppendsAgain() {
    service.write(unit("k-1", transition("WP01", null, "planned")));

    assertThat(service.write(unit("k-1", transition("WP02", null, "planned"))))
        .isInstanceOfSatisfying(WriteOutcome.Refused.class, refused -> assertThat(refused.code()).isEqualTo(RefusalCode.IDEMPOTENCY_KEY_REUSED));
    service.write(unit(null, annotation("WP01", "n")));
    service.write(unit(null, annotation("WP01", "n")));
    assertThat(log.text().lines()).hasSize(3);
  }

  @Test
  void aLedgerWithALineThatIsNoStoredRowIsUnparseable() {
    log.seed("{\"event_id\":\"" + Lines.id(1) + "\",\"wp_id\":\"WP01\",\"from_lane\":null,\"to_lane\":\"planned\"}\n");

    assertThat(service.write(unit(null, annotation("WP01", "n"))))
        .isInstanceOfSatisfying(WriteOutcome.Refused.class, refused -> assertThat(refused.code()).isEqualTo(RefusalCode.LEDGER_UNPARSEABLE));
  }

  @Test
  void aLedgerHoldingAnotherMissionsRowIsNotFound() {
    Map<String, Object> foreign = new LinkedHashMap<>(transition("WP01", null, "planned"));
    foreign.put("mission_id", "01J6XW9KQT7M0YB3N4R5CQZ2EY");
    log.seed(new String(CODEC.encodeStored(Lines.id(1), null, "2026-12-26T10:00:01+00:00", null, foreign), StandardCharsets.UTF_8));

    assertThat(service.write(unit(null, annotation("WP01", "n"))))
        .isInstanceOfSatisfying(WriteOutcome.Refused.class, refused -> assertThat(refused.code()).isEqualTo(RefusalCode.MISSION_NOT_FOUND));
  }

  @Test
  void aBatchRefusalNamesItsUnit() {
    WriteRequest batch = new WriteRequest(MISSION, WriteRequest.Kind.BATCH, List.of(
        new WriteRequest.UnitRequest("WP01", List.of(new WriteRequest.Row(transition("WP01", null, "planned")))),
        new WriteRequest.UnitRequest("WP02", List.of(new WriteRequest.Row(transition("WP02", "planned", "claimed"))))), null).withSentAt("2026-12-26T10:00:01+00:00");

    assertThat(service.write(batch)).isInstanceOfSatisfying(WriteOutcome.Refused.class, refused -> assertThat(refused.unitIndex()).isOne());
  }

  @Test
  void thePortsOutcomesAreMappedToTheirCodes() {
    log.exists = true;
    log.outcome = new StatusLog.LockResult.LockHeld<>();
    assertThat(code(service.write(unit(null, annotation("WP01", "n"))))).isEqualTo(RefusalCode.STATUS_LOCK_HELD);
    log.outcome = new StatusLog.LockResult.PersistenceFailed<>();
    assertThat(code(service.write(unit(null, annotation("WP01", "n"))))).isEqualTo(RefusalCode.STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED);
    log.outcome = new StatusLog.LockResult.Abandoned<>();
    assertThat(code(service.write(unit(null, annotation("WP01", "n"))))).isEqualTo(RefusalCode.SERVICE_DRAINING);
  }

  @Test
  void aDefectIsAServiceFaultNotARefusal() {
    log.exists = true;
    log.failure = new IllegalStateException("a defect");

    assertThat(code(service.write(unit(null, annotation("WP01", "n"))))).isEqualTo(RefusalCode.SERVICE_FAULT);
  }

  @Test
  void aWriteThatCannotTakeTheTurnIsBusyOrDraining() throws Exception {
    WriteTurn turn = new WriteTurn();
    java.util.concurrent.CountDownLatch taken = new java.util.concurrent.CountDownLatch(1);
    java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
    Thread holder = new Thread(() -> {
      try (WriteTurn.Turn ignored = ((WriteTurn.Acquired) turn.acquire(1_000_000_000L, () -> false)).turn()) {
        taken.countDown();
        release.await();
      } catch (InterruptedException interrupted) {
        Thread.currentThread().interrupt();
      }
    });
    holder.start();
    taken.await();
    try {
      log.exists = true;
      WriteService busy = new WriteService(log, CODEC, turn, new Authority(), Duration.ZERO, System::nanoTime);
      assertThat(code(busy.write(unit(null, annotation("WP01", "n"))))).isEqualTo(RefusalCode.SERVICE_BUSY);
      BooleanSupplier draining = () -> true;
      WriteService drains = new WriteService(log, CODEC, turn, new Authority(), Duration.ofSeconds(1), System::nanoTime, draining);
      assertThat(code(drains.write(unit(null, annotation("WP01", "n"))))).isEqualTo(RefusalCode.SERVICE_DRAINING);
    } finally {
      release.countDown();
      holder.join();
    }
  }

  // ---- helpers ----

  private static RefusalCode code(WriteOutcome outcome) {
    return ((WriteOutcome.Refused) outcome).code();
  }

  private static Map<String, Object> claim() {
    Map<String, Object> row = new LinkedHashMap<>(annotation("WP01", "x"));
    row.put("delta", Map.of("agent", "claude", "implementer", "claude"));
    return row;
  }

  @SafeVarargs
  private static WriteRequest unit(String key, Map<String, Object>... rows) {
    List<WriteRequest.Row> typed = new ArrayList<>();
    for (Map<String, Object> row : rows) typed.add(new WriteRequest.Row(row));
    String wp = (String) rows[0].get("wp_id");
    WriteRequest.Kind kind = "transition".equals(rows[0].get("kind")) ? WriteRequest.Kind.UNIT : WriteRequest.Kind.ANNOTATION;
    return new WriteRequest(MISSION, kind, List.of(new WriteRequest.UnitRequest(wp, typed)), null, key).withSentAt("2026-12-26T10:00:01+00:00");
  }

  /** One in-memory ledger: its bytes, whether it exists, and an outcome or failure a test imposes on the lock. */
  private static final class MemoryLog implements StatusLog {
    byte[] bytes = new byte[0];
    boolean exists;
    int syncs;
    LockResult<?> outcome;
    RuntimeException failure;

    void seed(String text) {
      bytes = text.getBytes(StandardCharsets.UTF_8);
      exists = true;
    }

    String text() {
      return new String(bytes, StandardCharsets.UTF_8);
    }

    @Override
    public boolean holdsLedger(MissionRef mission) {
      return mission.ledger() == MissionRef.Ledger.STATUS && exists;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> LockResult<T> withLock(MissionRef mission, long deadlineNanos, SessionWork<T> work) {
      if (failure != null) throw failure;
      if (outcome != null) return (LockResult<T>) outcome;
      return new LockResult.Completed<>(work.run(new Session() {
        @Override
        public byte[] currentBytes() {
          return bytes.clone();
        }

        @Override
        public void appendAndSync(byte[] appended) {
          ByteArrayOutputStream out = new ByteArrayOutputStream();
          out.writeBytes(bytes);
          out.writeBytes(appended);
          bytes = out.toByteArray();
          exists = true;
          syncs++;
        }

        @Override
        public void syncStored() {
          syncs++;
        }
      }));
    }
  }
}
