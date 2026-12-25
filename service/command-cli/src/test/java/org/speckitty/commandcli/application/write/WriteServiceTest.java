package org.speckitty.commandcli.application.write;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.speckitty.commandcli.application.write.port.MissionRef;
import org.speckitty.commandcli.application.write.port.RowCodec;
import org.speckitty.commandcli.application.write.port.StatusLog;
import org.speckitty.commandcli.domain.authority.Authority;
import org.speckitty.commandcli.domain.authority.UnreducibleLog;
import org.speckitty.commandcli.domain.service.RefusalCode;
import org.speckitty.missionstatus.adapter.out.filesystem.codec.StatusRowEncoder;
import org.speckitty.commandcli.adapter.out.statuslog.EventLogRowCodec;

/** FR-026 step tests with recording in-memory ports. */
class WriteServiceTest {
  private static final String MISSION = "01J6XW9KQT7M0YB3N4R5CQZ2EX";
  private static final MissionRef REF = new MissionRef(MISSION);

  @Test
  void malformedRowStopsBeforeMissionLookup() {
    Ports ports = new Ports();
    Map<String, Object> row = row("01J6XW9KQT7M0YB3N4R5CQZ2EY", "WP01", "planned", "claimed", "actor");
    row.put("n", Double.NaN);
    WriteOutcome outcome = ports.service().write(request(List.of(unit(row))));
    assertRefusal(outcome, RefusalCode.REQUEST_MALFORMED, null);
    assertThat(ports.log.calls).isZero();
  }

  /** #418: a Mission with no ledger gets one from its first write; a first write that is refused takes no lock and leaves nothing. */
  @Test
  void aRefusedFirstWriteOfAMissionWithoutALedgerTakesNoLockAndCreatesNothing() {
    Ports ports = new Ports();
    ports.log.log = null;
    // the record holds no state for WP01, so a row leaving planned does not continue it
    WriteOutcome outcome = ports.service().write(validRequest());
    assertRefusal(outcome, RefusalCode.TRANSITION_REJECTED, null);
    assertThat(ports.log.calls).as("no lock was taken, so no folder or lock file was created").isZero();
    assertThat(ports.log.appendCalls).isZero();
  }

  @Test
  void anAcceptedFirstWriteOfAMissionWithoutALedgerIsJudgedAgainUnderTheLockAndAppended() {
    Ports ports = new Ports();
    ports.log.log = null;
    WriteOutcome outcome = ports.service().write(request(List.of(unit(row("01J6XW9KQT7M0YB3N4R5CQZ2EY", "WP01", null, "planned", "actor")))));
    assertThat(outcome).isInstanceOf(WriteOutcome.Acked.class);
    assertThat(ports.log.calls).isOne();
    assertThat(ports.log.appendCalls).isOne();
  }

  /** #404: the ledger's own rows decide whose it is; a log holding a row of another Mission is not this one's, and nothing is written. */
  @Test
  void aLedgerHoldingARowOfAnotherMissionIsRefusedUnderTheLockAndWritesNothing() {
    Ports ports = new Ports();
    Map<String, Object> other = row("00000000000000000000000001", "WP01", null, "planned", "actor");
    other.put("mission_id", "01J6XW9KQT7M0YB3N4R5CQZ2Z9");
    ports.log.log = encode(other);
    byte[] before = ports.log.log.clone();
    WriteOutcome outcome = ports.service().write(validRequest());
    assertRefusal(outcome, RefusalCode.MISSION_NOT_FOUND, null);
    assertThat(ports.log.calls).isOne();
    assertThat(ports.log.appendCalls).isZero();
    assertThat(ports.log.log).isEqualTo(before);
  }

  @Test
  void aLedgerWhoseRowsNameThisMissionOrNoMissionIsWritten() {
    Ports ports = new Ports();
    Map<String, Object> own = row("00000000000000000000000001", "WP01", null, "planned", "actor");
    own.put("mission_id", MISSION);
    ports.log.log = encode(own);
    assertThat(ports.service().write(validRequest())).isInstanceOf(WriteOutcome.Acked.class);
    assertThat(ports.log.appendCalls).isOne();
  }

  /** An empty (or absent) ledger has nothing to contradict: the first write appends, and so creates it. */
  @Test
  void aFirstWriteToAnEmptyLedgerIsAppended() {
    Ports ports = new Ports();
    ports.log.log = new byte[0];
    WriteOutcome outcome = ports.service().write(request(List.of(unit(row("01J6XW9KQT7M0YB3N4R5CQZ2EY", "WP01", null, "claimed", "actor")))));
    assertThat(outcome).isInstanceOf(WriteOutcome.Acked.class);
    assertThat(ports.log.appendCalls).isOne();
  }

  @Test
  void tornOrUnreducibleLogsAndLockTimeoutsAreNotWritten() {
    Ports unreducible = new Ports();
    unreducible.log.log = "{invalid\n".getBytes(StandardCharsets.UTF_8);
    assertRefusal(unreducible.service().write(validRequest()), RefusalCode.STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED, null);
    assertThat(unreducible.log.appendCalls).isZero();
    Ports held = new Ports();
    held.log.held = true;
    assertRefusal(held.service().write(validRequest()), RefusalCode.STATUS_LOCK_HELD, null);
    assertThat(held.log.appendCalls).isZero();
  }

  @Test
  void aLegalSingleAppendIsAcknowledgedOnce() {
    Ports ports = new Ports();
    WriteOutcome.Acked ack = (WriteOutcome.Acked) ports.service().write(validRequest());
    assertThat(ack.units().getFirst().appendedLines()).isEqualTo(1);
    assertThat(ack.units().getFirst().replayed()).isFalse();
    assertThat(ack.fsyncs()).isEqualTo(1);
    assertThat(ports.log.appendCalls).isOne();
  }

  @Test
  void aBatchUsesOneAppendAndItsRetryUnderTheSameKeyUsesNone() {
    Ports ports = new Ports();
    List<WriteRequest.UnitRequest> units = List.of(
        unit(row("01J6XW9KQT7M0YB3N4R5CQZ2EY", "WP01", "planned", "claimed", "actor")),
        unit(row("01J6XW9KQT7M0YB3N4R5CQZ2EZ", "WP01", "claimed", "in_progress", "actor")));
    WriteRequest batch = new WriteRequest(MISSION, WriteRequest.Kind.BATCH, units, context(), "batch-1");
    WriteOutcome.Acked ack = (WriteOutcome.Acked) ports.service().write(batch);
    assertThat(ack.fsyncs()).isEqualTo(1);
    assertThat(ports.log.appendCalls).isOne();

    WriteOutcome.Acked replayed = (WriteOutcome.Acked) ports.service().write(batch);

    assertThat(replayed.fsyncs()).isZero();
    assertThat(ports.log.appendCalls).isOne();
    assertThat(ports.log.syncCalls).as("the replay syncs the ledger before it answers fsynced").isOne();
    assertThat(replayed.units()).extracting(WriteOutcome.UnitAck::eventIds).isEqualTo(ack.units().stream().map(WriteOutcome.UnitAck::eventIds).toList());
    assertThat(replayed.units()).allSatisfy(unit -> {
      assertThat(unit.replayed()).isTrue();
      assertThat(unit.appendedLines()).isZero();
    });
  }

  /**
   * #419: a replay answers fsynced only once the ledger is synced, since the write that first appended its rows may have ended before its
   * own sync; a failed sync answers no acknowledgement.
   */
  @Test
  void aReplayIsAcknowledgedOnlyOnceTheLedgerIsSynced() {
    Ports ports = new Ports();
    WriteRequest keyed = validRequest().withIdempotencyKey("k-sync");
    ports.service().write(keyed);
    assertThat(ports.log.syncCalls).as("a fresh append syncs by its own append").isZero();

    ports.log.syncFailure = new IllegalStateException("sync failed");
    assertRefusal(ports.service().write(keyed), RefusalCode.STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED, null);

    ports.log.syncFailure = null;
    WriteOutcome.Acked replayed = (WriteOutcome.Acked) ports.service().write(keyed);
    assertThat(replayed.units().getFirst().replayed()).isTrue();
    assertThat(ports.log.syncCalls).isOne();
    assertThat(ports.log.appendCalls).isOne();
  }

  /** #418: the service mints each row's event_id, greater than every id of the ledger and increasing in row order. */
  @Test
  void theServiceMintsEachRowsIdAfterTheLedgersLastInRowOrder() {
    Ports ports = new Ports();
    Map<String, Object> ahead = row("7ZZZZZZZZZZZZZZZZZZZZZZZZX", "WP02", null, "planned", "actor");
    ports.log.log = concat(ports.log.log, encode(ahead));
    List<WriteRequest.UnitRequest> units = List.of(
        unit(row(null, "WP01", "planned", "claimed", "actor")),
        unit(row(null, "WP01", "claimed", "in_progress", "actor")));

    WriteOutcome.Acked ack = (WriteOutcome.Acked) ports.service().write(new WriteRequest(MISSION, WriteRequest.Kind.BATCH, units, context()));

    String first = ack.units().get(0).eventIds().getFirst();
    String second = ack.units().get(1).eventIds().getFirst();
    assertThat(first).matches("[0-9A-HJKMNP-TV-Z]{26}").isGreaterThan("7ZZZZZZZZZZZZZZZZZZZZZZZZX");
    assertThat(second).isGreaterThan(first);
    String appended = new String(ports.log.log, StandardCharsets.UTF_8);
    assertThat(appended).contains("\"event_id\": \"" + first + "\"").contains("\"event_id\": \"" + second + "\"").doesNotContain("idempotency_key");
  }

  /** #418: the key is stored in every row the write appended, and names that write: other rows under it are refused, nothing written. */
  @Test
  void aKeyStoredInTheRowsRefusesOtherRowsUnderItAndAWriteWithoutAKeyIsAlwaysNew() {
    Ports ports = new Ports();
    WriteRequest keyed = validRequest().withIdempotencyKey("k-1");
    WriteOutcome.Acked first = (WriteOutcome.Acked) ports.service().write(keyed);
    assertThat(new String(ports.log.log, StandardCharsets.UTF_8)).contains("\"idempotency_key\": \"k-1\"");
    byte[] afterFirst = ports.log.log.clone();

    WriteOutcome.Acked again = (WriteOutcome.Acked) ports.service().write(keyed);
    assertThat(again.units().getFirst().eventIds()).isEqualTo(first.units().getFirst().eventIds());
    assertThat(again.units().getFirst().replayed()).isTrue();
    assertThat(ports.log.log).isEqualTo(afterFirst);

    Map<String, Object> other = row(null, "WP01", "claimed", "in_progress", "actor");
    assertRefusal(ports.service().write(request(List.of(unit(other))).withIdempotencyKey("k-1")), RefusalCode.IDEMPOTENCY_KEY_REUSED, null);
    assertThat(ports.log.log).isEqualTo(afterFirst);

    WriteOutcome withoutKey = ports.service().write(request(List.of(unit(other))));
    assertThat(withoutKey).isInstanceOf(WriteOutcome.Acked.class);
    assertThat(((WriteOutcome.Acked) withoutKey).units().getFirst().replayed()).isFalse();
  }

  @Test
  void authorityAndPersistenceFailuresNeverAcknowledge() {
    Ports stale = new Ports();
    WriteOutcome outcome = stale.service().write(request(List.of(unit(
        row("01J6XW9KQT7M0YB3N4R5CQZ2EY", "WP01", "claimed", "done", "actor")))));
    assertRefusal(outcome, RefusalCode.TRANSITION_REJECTED, null);
    assertThat(stale.log.appendCalls).isZero();
    Ports failed = new Ports();
    failed.log.persistenceFails = true;
    assertRefusal(failed.service().write(validRequest()), RefusalCode.STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED, null);
  }

  @Test
  void aRowTheServiceCannotReadBackIsRefusedBeforeTheAppendAndNeverAcknowledged() {
    for (Object actor : List.<Object>of(Map.of("tool", "x"), nested(300))) {
      Ports ports = new Ports();
      Map<String, Object> bad = row("01J6XW9KQT7M0YB3N4R5CQZ2EY", "WP01", "planned", "claimed", "actor");
      bad.put(actor instanceof Map ? "actor" : "policy_metadata", actor);
      byte[] before = ports.log.log;
      WriteOutcome outcome = ports.service().write(request(List.of(unit(bad))));
      assertRefusal(outcome, RefusalCode.REQUEST_MALFORMED, null);
      assertThat(((WriteOutcome.Refused) outcome).detail()).doesNotContain("tool").doesNotContain("[[[");
      assertThat(ports.log.appendCalls).isZero();
      assertThat(ports.log.log).isEqualTo(before);
      assertThat(ports.service().write(validRequest())).isInstanceOf(WriteOutcome.Acked.class);
    }
  }

  @Test
  void anUnreadableUnitOfABatchIsNamedByItsRequestIndexEvenWhenTheAuthorityCannotJudgeTheNextUnit() {
    Ports ports = new Ports();
    Map<String, Object> bad = row("01J6XW9KQT7M0YB3N4R5CQZ2EY", "WP01", "planned", "claimed", "actor");
    bad.put("actor", Map.of("tool", "x"));
    Map<String, Object> second = row("01J6XW9KQT7M0YB3N4R5CQZ2EZ", "WP02", null, "planned", "actor");
    WriteOutcome outcome = ports.service().write(new WriteRequest(MISSION, WriteRequest.Kind.BATCH,
        List.of(unit(bad), unit(second)), context()));
    assertRefusal(outcome, RefusalCode.REQUEST_MALFORMED, 0);
    assertThat(ports.log.appendCalls).isZero();
    Map<String, Object> good = row("01J6XW9KQT7M0YB3N4R5CQZ2F0", "WP01", "planned", "claimed", "actor");
    Map<String, Object> unreadableSecond = row("01J6XW9KQT7M0YB3N4R5CQZ2F1", "WP02", null, "planned", "actor");
    unreadableSecond.put("actor", Map.of("tool", "x"));
    WriteOutcome later = ports.service().write(new WriteRequest(MISSION, WriteRequest.Kind.BATCH,
        List.of(unit(good), unit(unreadableSecond)), context()));
    assertRefusal(later, RefusalCode.REQUEST_MALFORMED, 1);
    assertThat(ports.log.appendCalls).isZero();
  }

  @Test
  void aReadableRowStillAppendsExactlyOnceAndTheAppendedBytesAreTheEncodedRow() {
    Ports ports = new Ports();
    Map<String, Object> row = row("01J6XW9KQT7M0YB3N4R5CQZ2EY", "WP01", "planned", "claimed", "actor");
    byte[] before = ports.log.log;
    WriteOutcome.Acked ack = (WriteOutcome.Acked) ports.service().write(request(List.of(unit(row))));
    assertThat(ports.log.appendCalls).isOne();
    row.put("event_id", ack.units().getFirst().eventIds().getFirst());
    assertThat(ports.log.log).isEqualTo(concat(before, StatusRowEncoder.encodeLine(row)));
  }

  @Test
  void anUnexpectedFailureAnywhereIsACodedRefusalAndTheTurnAndLockAreReleased() {
    Ports ports = new Ports();
    WriteService service = ports.service();
    ports.log.readFailure = new IllegalStateException("boom: secret-value");
    WriteOutcome outcome = service.write(validRequest());
    assertRefusal(outcome, RefusalCode.STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED, null);
    assertThat(((WriteOutcome.Refused) outcome).detail()).doesNotContain("boom").doesNotContain("secret");
    assertThat(ports.log.appendCalls).isZero();
    assertThat(ports.log.locksHeld).isZero();
    ports.log.readFailure = null;
    assertThat(service.write(validRequest())).isInstanceOf(WriteOutcome.Acked.class);
  }

  @Test
  void anAuthorityThatCannotReduceReadableUnitsBlamesTheLogNotTheClient() {
    Ports ports = new Ports();
    Authority authority = mock(Authority.class);
    when(authority.judge(anyList(), anyList(), anyBoolean(), any())).thenThrow(new UnreducibleLog("log"));
    WriteService service = new WriteService(ports.log, ports.codec, new WriteTurn(), authority,
        Duration.ofMillis(200), System::nanoTime);
    assertRefusal(service.write(validRequest()), RefusalCode.STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED, null);
    assertThat(ports.log.appendCalls).isZero();
    assertThat(ports.log.locksHeld).isZero();
  }

  @Test
  void aHeldTurnIsBusyAndTheLockReceivesTheOriginalAbsoluteDeadline() throws Exception {
    Ports ports = new Ports();
    WriteTurn turn = new WriteTurn();
    WriteService service = new WriteService(ports.log, ports.codec, turn, new Authority(),
        Duration.ofMillis(200), System::nanoTime);
    CountDownLatch held = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    Thread holder = new Thread(() -> {
      try (var ignored = turn.tryAcquire(0).orElseThrow()) {
        held.countDown();
        release.await(30, TimeUnit.SECONDS);
      } catch (InterruptedException exception) {
        Thread.currentThread().interrupt();
        throw new AssertionError(exception);
      }
    });
    holder.start();
    assertThat(held.await(30, TimeUnit.SECONDS)).isTrue();
    long before = System.nanoTime();
    assertRefusal(service.write(validRequest()), RefusalCode.SERVICE_BUSY, null);
    long waited = System.nanoTime() - before;
    assertThat(ports.log.calls).isZero();
    // The wait is the budget, not less (a timed wait never returns early) and not the holder's turn: the holder is still inside its turn
    // here and is released only below, so a service that waited for it would hang until the test's timeout. An upper bound in wall time
    // cannot be both tight and free of flakes on every runner; the exact deadline arithmetic is pinned below with a frozen clock, and
    // aHeldTurnIsRefusedAtOnceWhenTheBudgetIsZero pins the no-wait case without any timing.
    assertThat(waited).isGreaterThanOrEqualTo(Duration.ofMillis(150).toNanos());
    release.countDown();
    holder.join(30_000);

    // The deadline is the clock at the start of the write plus the budget. A frozen clock makes that exact, whatever the runner's speed.
    long frozen = 5_000_000_000L;
    WriteService frozenClock = new WriteService(ports.log, ports.codec, new WriteTurn(), new Authority(),
        Duration.ofMillis(200), () -> frozen);
    assertThat(frozenClock.write(validRequest())).isInstanceOf(WriteOutcome.Acked.class);
    assertThat(ports.log.deadline).isEqualTo(frozen + Duration.ofMillis(200).toNanos());
  }

  @Test
  @org.junit.jupiter.api.Timeout(30)
  void aWaitOnTheTurnEndedByTheDrainIsServiceDrainingWithoutAskingTheLog() throws Exception {
    Ports ports = new Ports();
    WriteTurn turn = new WriteTurn();
    java.util.concurrent.atomic.AtomicBoolean draining = new java.util.concurrent.atomic.AtomicBoolean();
    WriteService service = new WriteService(ports.log, ports.codec, turn, new Authority(), Duration.ofSeconds(30),
        System::nanoTime, draining::get);
    CountDownLatch held = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    Thread holder = Thread.ofPlatform().start(() -> {
      try (var ignored = turn.tryAcquire(0).orElseThrow()) {
        held.countDown();
        release.await(30, TimeUnit.SECONDS);
      } catch (InterruptedException exception) {
        Thread.currentThread().interrupt();
      }
    });
    assertThat(held.await(30, TimeUnit.SECONDS)).isTrue();
    java.util.concurrent.CompletableFuture<WriteOutcome> waiting = java.util.concurrent.CompletableFuture.supplyAsync(
        () -> service.write(validRequest()));
    Thread.sleep(150);
    assertThat(waiting.isDone()).isFalse();

    draining.set(true);

    assertRefusal(waiting.get(5, TimeUnit.SECONDS), RefusalCode.SERVICE_DRAINING, null);
    assertThat(ports.log.calls).isZero();
    release.countDown();
    holder.join(30_000);
  }

  @Test
  void aLockWaitAbandonedByTheStoreIsServiceDrainingAndTheStoreWasGivenTheDrainSignal() {
    Ports ports = new Ports();
    ports.log.abandoned = true;
    java.util.function.BooleanSupplier draining = () -> true;
    WriteService service = new WriteService(ports.log, ports.codec, new WriteTurn(), new Authority(),
        Duration.ofMillis(200), System::nanoTime, draining);

    assertRefusal(service.write(validRequest()), RefusalCode.SERVICE_DRAINING, null);

    assertThat(ports.log.abandon).isSameAs(draining);
    assertThat(ports.log.appendCalls).isZero();
  }

  @Test
  void aStoreThatOnlyKnowsTheOldWithLockIgnoresTheSignalAndKeepsItsContract() {
    int[] calls = new int[1];
    StatusLog oldStore = new StatusLog() {
      @Override
      public boolean holdsLedger(MissionRef mission) {
        return true;
      }

      @Override
      public <T> LockResult<T> withLock(MissionRef mission, long deadlineNanos, SessionWork<T> work) {
        calls[0]++;
        return new LockResult.LockHeld<>();
      }
    };

    var result = oldStore.withLock(REF, 1L, () -> true, session -> "never");

    assertThat(result).isInstanceOf(StatusLog.LockResult.LockHeld.class);
    assertThat(calls[0]).isEqualTo(1);
  }

  @Test
  void aDrainSignalAloneRefusesNothingOnceTheTurnAndTheLockAreFree() {
    Ports ports = new Ports();
    WriteService service = new WriteService(ports.log, ports.codec, new WriteTurn(), new Authority(),
        Duration.ofMillis(200), System::nanoTime, () -> true);

    assertThat(service.write(validRequest())).as("abandonment is for waiters; a request that waits for nothing is served")
        .isInstanceOf(WriteOutcome.Acked.class);
  }

  @Test
  @org.junit.jupiter.api.Timeout(30)
  void aHeldTurnIsRefusedAtOnceWhenTheBudgetIsZero() throws Exception {
    Ports ports = new Ports();
    WriteTurn turn = new WriteTurn();
    WriteService service = new WriteService(ports.log, ports.codec, turn, new Authority(), Duration.ZERO, System::nanoTime);
    CountDownLatch held = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    Thread holder = new Thread(() -> {
      try (var ignored = turn.tryAcquire(0).orElseThrow()) {
        held.countDown();
        release.await(30, TimeUnit.SECONDS);
      } catch (InterruptedException exception) {
        Thread.currentThread().interrupt();
        throw new AssertionError(exception);
      }
    });
    holder.start();
    assertThat(held.await(30, TimeUnit.SECONDS)).isTrue();
    // The holder keeps its turn until after the refusal has come back: no timing, only the order of events.
    assertRefusal(service.write(validRequest()), RefusalCode.SERVICE_BUSY, null);
    assertThat(ports.log.calls).isZero();
    release.countDown();
    holder.join(30_000);
    assertThat(service.write(validRequest())).isInstanceOf(WriteOutcome.Acked.class);
  }

  @Test
  void concurrentWritesAreSerializedAndTheSecondSeesTheFirstResult() throws Exception {
    Ports ports = new Ports();
    ports.log.entered = new CountDownLatch(1);
    ports.log.release = new CountDownLatch(1);
    ExecutorService executor = Executors.newFixedThreadPool(2);
    // A budget far above any runner's scheduling delay: the second write must wait for the first's turn, never time out. The busy
    // path has its own test (aHeldTurnIsBusy...) with a short budget.
    WriteService service = ports.service(Duration.ofSeconds(30));
    try {
      Future<WriteOutcome> first = executor.submit(() -> service.write(validRequest()));
      assertThat(ports.log.entered.await(30, TimeUnit.SECONDS)).isTrue();
      Map<String, Object> secondRow = row("01J6XW9KQT7M0YB3N4R5CQZ2EZ", "WP01", "claimed", "in_progress", "actor");
      Future<WriteOutcome> second = executor.submit(() -> service.write(request(List.of(unit(secondRow)))));
      Thread.sleep(40);
      assertThat(second.isDone()).isFalse();
      ports.log.release.countDown();
      assertThat(first.get(30, TimeUnit.SECONDS)).isInstanceOf(WriteOutcome.Acked.class);
      assertThat(second.get(30, TimeUnit.SECONDS)).isInstanceOf(WriteOutcome.Acked.class);
      assertThat(ports.log.appendCalls).isEqualTo(2);
    } finally {
      ports.log.release.countDown();
      executor.shutdownNow();
    }
  }

  private static List<Object> nested(int depth) {
    List<Object> value = new ArrayList<>(List.of(java.math.BigInteger.ONE));
    for (int level = 1; level < depth; level++) value = new ArrayList<>(List.of(value));
    return value;
  }

  private static WriteRequest validRequest() {
    return request(List.of(unit(row("01J6XW9KQT7M0YB3N4R5CQZ2EY", "WP01", "planned", "claimed", "actor"))));
  }

  private static WriteRequest request(List<WriteRequest.UnitRequest> units) {
    return new WriteRequest(MISSION, WriteRequest.Kind.UNIT, units, context());
  }

  private static WriteRequest.Context context() {
    return new WriteRequest.Context("actor");
  }

  private static WriteRequest.UnitRequest unit(Map<String, Object> row) {
    // a request row carries no event_id: the service mints it (#418)
    Map<String, Object> sent = new LinkedHashMap<>(row);
    sent.remove("event_id");
    return new WriteRequest.UnitRequest((String) row.get("wp_id"), List.of(new WriteRequest.Row(sent)));
  }

  static Map<String, Object> row(String id, String wp, String from, String to, String actor) {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("event_id", id);
    row.put("wp_id", wp);
    row.put("from_lane", from);
    row.put("to_lane", to);
    row.put("at", "2026-01-01T00:00:00+00:00");
    row.put("actor", actor);
    row.put("force", false);
    row.put("execution_mode", "worktree");
    row.put("reason", null);
    row.put("review_ref", null);
    row.put("evidence", null);
    row.put("policy_metadata", null);
    row.put("definition", Map.of("lifecycle_id", "research-inquiry", "definition_ref", "kitty-specs/x/", "revision", "1"));
    return row;
  }

  private static void assertRefusal(WriteOutcome outcome, RefusalCode code, Integer index) {
    assertThat(outcome).isInstanceOf(WriteOutcome.Refused.class);
    WriteOutcome.Refused refused = (WriteOutcome.Refused) outcome;
    assertThat(refused.code()).isEqualTo(code);
    assertThat(refused.unitIndex()).isEqualTo(index);
  }

  private static byte[] encode(Map<String, Object> row) {
    return StatusRowEncoder.encodeLine(row);
  }

  private static byte[] concat(byte[]... arrays) {
    int size = Arrays.stream(arrays).mapToInt(array -> array.length).sum();
    byte[] out = new byte[size];
    int offset = 0;
    for (byte[] array : arrays) {
      System.arraycopy(array, 0, out, offset, array.length);
      offset += array.length;
    }
    return out;
  }

  private static final class Ports {
    final FakeLog log = new FakeLog();
    final RowCodec codec = new EventLogRowCodec();

    Ports() {
      log.log = encode(row("00000000000000000000000001", "WP01", null, "planned", "actor"));
    }

    WriteService service() {
      return service(Duration.ofMillis(200));
    }

    WriteService service(Duration budget) {
      return new WriteService(log, codec, new WriteTurn(), new Authority(), budget, System::nanoTime);
    }
  }

  private static final class FakeLog implements StatusLog {
    byte[] log;
    /** Thrown by the session's read of the log, inside the lock. */
    RuntimeException readFailure;
    int calls;
    int appendCalls;
    /** Ledger syncs that change nothing: what a replay does before it answers fsynced. */
    int syncCalls;
    RuntimeException syncFailure;
    boolean held;
    boolean abandoned;
    boolean persistenceFails;
    java.util.function.BooleanSupplier abandon;
    long deadline;
    int locksHeld;
    CountDownLatch entered;
    CountDownLatch release;

    /** A Mission has a ledger exactly when the fake holds a log (null: none yet). */
    @Override
    public boolean holdsLedger(MissionRef mission) {
      return log != null;
    }

    @Override
    public <T> LockResult<T> withLock(MissionRef mission, long deadline, java.util.function.BooleanSupplier abandon, SessionWork<T> work) {
      this.abandon = abandon;
      return withLock(mission, deadline, work);
    }

    @Override
    public <T> LockResult<T> withLock(MissionRef mission, long deadline, SessionWork<T> work) {
      calls++;
      this.deadline = deadline;
      if (entered != null) entered.countDown();
      if (release != null) {
        try {
          if (!release.await(30, TimeUnit.SECONDS)) throw new AssertionError("test lock was not released");
        } catch (InterruptedException exception) {
          Thread.currentThread().interrupt();
          throw new AssertionError(exception);
        }
      }
      if (held) return new LockResult.LockHeld<>();
      if (abandoned) return new LockResult.Abandoned<>();
      if (persistenceFails) return new LockResult.PersistenceFailed<>();
      locksHeld++;
      if (log == null) log = new byte[0]; // the store creates the ledger with the lock
      try {
        T result = work.run(new Session() {
          @Override public byte[] currentBytes() {
            if (readFailure != null) throw readFailure;
            return log;
          }
          @Override public void appendAndSync(byte[] bytes) {
            appendCalls++;
            log = concat(log, bytes);
          }
          @Override public void syncStored() {
            if (syncFailure != null) throw syncFailure;
            syncCalls++;
          }
        });
        return new LockResult.Completed<>(result);
      } finally {
        locksHeld--;
      }
    }
  }
}
