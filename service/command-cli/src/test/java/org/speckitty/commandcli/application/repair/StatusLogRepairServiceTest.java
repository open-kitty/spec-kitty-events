package org.speckitty.commandcli.application.repair;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.speckitty.commandcli.adapter.out.statuslog.EventLogRowCodec;
import org.speckitty.commandcli.application.write.WriteRequest;
import org.speckitty.commandcli.application.write.WriteTurn;
import org.speckitty.commandcli.application.write.port.MissionRef;
import org.speckitty.commandcli.application.write.port.RowCodec;
import org.speckitty.commandcli.application.write.port.StatusLog;
import org.speckitty.commandcli.domain.service.RefusalCode;

/** The repair service against fakes: the {@code isCompleteRow} decision table, the order of its steps and every way it can refuse. */
class StatusLogRepairServiceTest {

  private static final MissionRef REF = new MissionRef("01J6XW9KQT7M0YB3N4R5CQZ2EX");
  private static final WriteRequest.Context CONTEXT = new WriteRequest.Context("java-jenny");
  private static final String PRIOR = row("00000000000000000000000001", null, "planned") + "\n";
  private static final String NEXT = row("00000000000000000000000002", "planned", "claimed");

  /** A stored transition line of WP01 (#436, FR-006), without its newline. */
  private static String row(String id, String from, String to) {
    java.util.Map<String, Object> transition = new java.util.LinkedHashMap<>(
        org.speckitty.commandcli.domain.authority.Lines.transition("WP01", from, to));
    transition.put("mission_id", "01J6XW9KQT7M0YB3N4R5CQZ2EX");
    return new String(new EventLogRowCodec().encodeStored(id, null, "2026-12-26T10:00:01+00:00", null, transition), StandardCharsets.UTF_8).strip();
  }

  private static byte[] bytes(String text) {
    return text.getBytes(StandardCharsets.UTF_8);
  }

  @Test
  void aWorkPackageLedgersTornTailIsQuarantinedNeverCompleted() {
    Rig rig = new Rig();
    rig.result = new StatusLog.RepairResult(StatusLog.RepairResult.Action.QUARANTINED, 12, bytes(PRIOR));

    rig.service().repair(REF.missionId(), CONTEXT);

    assertThat(rig.log.completesWholeRow).as("section 3.7: a row is appended only by a write, never by a repair").isFalse();
  }

  @Test
  void aQuarantineOrNoneIsReadableWhenTheBytesItLeftDecodeAndFold() {
    for (StatusLog.RepairResult.Action action : List.of(StatusLog.RepairResult.Action.NONE, StatusLog.RepairResult.Action.QUARANTINED)) {
      Rig rig = new Rig();
      rig.result = new StatusLog.RepairResult(action, action == StatusLog.RepairResult.Action.NONE ? 0 : 12, bytes(PRIOR));

      RepairOutcome outcome = rig.service().repair(REF.missionId(), CONTEXT);

      assertThat(outcome).isEqualTo(new RepairOutcome.Repaired(action, action == StatusLog.RepairResult.Action.NONE ? 0 : 12, true));
    }
  }

  @Test
  void anUnreducibleLogAfterTheRepairIsReportedAndACodecDefectIsAServiceFault() {
    for (String left : List.of(PRIOR + "{\"event_id\": \"00000000000000000000000009\", \"wp_id\": \"WP01\"}\n", "{bad\n")) {
      Rig rig = new Rig();
      rig.result = new StatusLog.RepairResult(StatusLog.RepairResult.Action.QUARANTINED, 3, bytes(left));

      assertThat(rig.service().repair(REF.missionId(), CONTEXT))
          .isEqualTo(new RepairOutcome.Repaired(StatusLog.RepairResult.Action.QUARANTINED, 3, false));
    }
    Rig throwing = new Rig();
    throwing.codec = new ThrowingCodec();
    throwing.result = new StatusLog.RepairResult(StatusLog.RepairResult.Action.NONE, 0, bytes(PRIOR));
    // a codec that throws is a defect of the service, not a verdict on the ledger (#440): SERVICE_FAULT, never readableAfterRepair false
    assertThat(throwing.service().repair(REF.missionId(), CONTEXT)).isInstanceOfSatisfying(RepairOutcome.Refused.class,
        refused -> assertThat(refused.code()).isEqualTo(RefusalCode.SERVICE_FAULT));
  }

  @Test
  void theRepairTakesTheSharedTurnThenTheLockUnderOneDeadlineAndHandsTheStoreTheClassifier() {
    Rig rig = new Rig();
    rig.clock.set(1_000);
    rig.result = new StatusLog.RepairResult(StatusLog.RepairResult.Action.NONE, 0, bytes(PRIOR));

    rig.service().repair(REF.missionId(), CONTEXT);

    assertThat(rig.log.deadline).isEqualTo(1_000 + Duration.ofSeconds(10).toNanos());
    assertThat(rig.log.checked).isTrue();
    assertThat(rig.log.turnHeldInside).as("the turn is held while the Mission lock is taken").isTrue();
    assertThat(takenByAnotherThread(rig.turn)).as("and released afterwards").isFalse();
  }

  @Test
  void aTurnThatStaysTakenIsServiceBusyAndTheLogIsNotAsked() throws Exception {
    Rig rig = new Rig();
    CountDownLatch taken = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    Thread holder = Thread.ofPlatform().start(() -> {
      try (var ignored = rig.turn.tryAcquire(0).orElseThrow()) {
        taken.countDown();
        release.await();
      } catch (InterruptedException interrupted) {
        Thread.currentThread().interrupt();
      }
    });
    assertThat(taken.await(10, TimeUnit.SECONDS)).isTrue();
    try {
      RepairOutcome outcome = rig.service(Duration.ZERO).repair(REF.missionId(), CONTEXT);

      assertThat(outcome).isInstanceOf(RepairOutcome.Refused.class);
      assertThat(((RepairOutcome.Refused) outcome).code()).isEqualTo(RefusalCode.SERVICE_BUSY);
      assertThat(rig.log.calls).isZero();
    } finally {
      release.countDown();
      holder.join();
    }
  }

  @Test
  void aWaitOnTheTurnEndedByTheDrainIsServiceDrainingWithoutAskingTheLog() throws Exception {
    Rig rig = new Rig();
    AtomicBoolean draining = new AtomicBoolean();
    CountDownLatch taken = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    Thread holder = Thread.ofPlatform().start(() -> {
      try (var ignored = rig.turn.tryAcquire(0).orElseThrow()) {
        taken.countDown();
        release.await();
      } catch (InterruptedException interrupted) {
        Thread.currentThread().interrupt();
      }
    });
    assertThat(taken.await(10, TimeUnit.SECONDS)).isTrue();
    try {
      var waiting = java.util.concurrent.CompletableFuture.supplyAsync(
          () -> rig.service(Duration.ofSeconds(30), draining::get).repair(REF.missionId(), CONTEXT));
      Thread.sleep(150);
      assertThat(waiting.isDone()).isFalse();

      draining.set(true);

      RepairOutcome outcome = waiting.get(5, TimeUnit.SECONDS);
      assertThat(outcome).isInstanceOf(RepairOutcome.Refused.class);
      assertThat(((RepairOutcome.Refused) outcome).code()).isEqualTo(RefusalCode.SERVICE_DRAINING);
      assertThat(rig.log.calls).isZero();
    } finally {
      release.countDown();
      holder.join();
    }
  }

  @Test
  void aLockWaitAbandonedByTheStoreIsServiceDrainingAndTheStoreWasGivenTheDrainSignal() {
    Rig rig = new Rig();
    rig.log.outcome = new StatusLog.LockResult.Abandoned<>();
    BooleanSupplier draining = () -> true;

    RepairOutcome outcome = rig.service(Duration.ofSeconds(1), draining).repair(REF.missionId(), CONTEXT);

    assertThat(((RepairOutcome.Refused) outcome).code()).isEqualTo(RefusalCode.SERVICE_DRAINING);
    assertThat(rig.log.abandon).isSameAs(draining);
    assertThat(takenByAnotherThread(rig.turn)).as("the turn was released").isFalse();
  }

  /** The turn is re-entrant, so whether another thread could take it is the only honest probe of "taken". */
  private static boolean takenByAnotherThread(WriteTurn turn) {
    AtomicBoolean taken = new AtomicBoolean();
    Thread probe = Thread.ofPlatform().start(() -> {
      var acquired = turn.tryAcquire(0);
      taken.set(acquired.isEmpty());
      acquired.ifPresent(WriteTurn.Turn::close);
    });
    try {
      probe.join();
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
    }
    return taken.get();
  }

  @Test
  void aLockHeldIsStatusLockHeldAndAFailedStoreIsAPersistenceRefusalWithAFixedDetail() {
    Rig held = new Rig();
    held.log.outcome = new StatusLog.LockResult.LockHeld<>();
    Rig failed = new Rig();
    failed.log.outcome = new StatusLog.LockResult.PersistenceFailed<>();

    RepairOutcome.Refused heldRefusal = (RepairOutcome.Refused) held.service().repair(REF.missionId(), CONTEXT);
    RepairOutcome.Refused failedRefusal = (RepairOutcome.Refused) failed.service().repair(REF.missionId(), CONTEXT);

    assertThat(heldRefusal.code()).isEqualTo(RefusalCode.STATUS_LOCK_HELD);
    assertThat(failedRefusal.code()).isEqualTo(RefusalCode.STATUS_EVENT_PERSISTENCE_VERIFICATION_FAILED);
    assertThat(failedRefusal.detail()).doesNotContain("/").doesNotContain("\\");
    assertThat(takenByAnotherThread(held.turn)).as("the turn is released on every path").isFalse();
    assertThat(takenByAnotherThread(failed.turn)).isFalse();
  }

  @Test
  void anUnexpectedFailureIsAServiceFaultThatEchoesNothing() {
    Rig rig = new Rig();
    rig.log.failure = new IllegalStateException("secret-row-value /home/someone/repo");

    RepairOutcome.Refused refusal = (RepairOutcome.Refused) rig.service().repair(REF.missionId(), CONTEXT);

    assertThat(refusal.code()).isEqualTo(RefusalCode.SERVICE_FAULT);
    assertThat(refusal.detail()).doesNotContain("secret").doesNotContain("/home");
    assertThat(takenByAnotherThread(rig.turn)).as("the turn is released").isFalse();
  }

  @Test
  void aStoreWithoutARepairIsACodedRefusalNotAnEscapedException() {
    StatusLog withoutRepair = new StatusLog() {
      @Override
      public boolean holdsLedger(MissionRef mission) {
        return true;
      }

      @Override
      public <T> LockResult<T> withLock(MissionRef mission, long deadline, SessionWork<T> work) {
        return new LockResult.Completed<>(work.run(new Session() {
          @Override public void syncStored() {}
          @Override public byte[] currentBytes() { return new byte[0]; }
          @Override public void appendAndSync(byte[] bytes) { }
        }));
      }
    };
    Rig rig = new Rig();

    RepairOutcome outcome = new StatusLogRepairService(withoutRepair, rig.codec, rig.turn, Duration.ofSeconds(1), rig.clock::get)
        .repair(REF.missionId(), CONTEXT);

    assertThat(outcome).isInstanceOf(RepairOutcome.Refused.class);
    assertThat(((RepairOutcome.Refused) outcome).code()).isEqualTo(RefusalCode.SERVICE_FAULT);
  }

  /** #418: a Mission with no ledger has nothing to repair; the repair is refused before the turn and the lock, and creates nothing. */
  @Test
  void aMissionWithoutALedgerIsNotFoundBeforeTheTurnAndTheLock() {
    Rig absent = new Rig();
    absent.log.holds = false;

    assertThat(((RepairOutcome.Refused) absent.service().repair(REF.missionId(), CONTEXT)).code()).isEqualTo(RefusalCode.MISSION_NOT_FOUND);
    assertThat(absent.log.calls).isZero();
  }

  /** #404: a torn log holding rows of another Mission is not this Mission's to repair; nothing is repaired. */
  @Test
  void aLogHoldingRowsOfAnotherMissionIsNotRepaired() {
    Rig rig = new Rig();
    rig.log.stored = (PRIOR.replace("01J6XW9KQT7M0YB3N4R5CQZ2EX", "01J6XW9KQT7M0YB3N4R5CQZ2Z9") + "{\"torn")
        .getBytes(java.nio.charset.StandardCharsets.UTF_8);

    RepairOutcome outcome = rig.service().repair(REF.missionId(), CONTEXT);

    assertThat(((RepairOutcome.Refused) outcome).code()).isEqualTo(RefusalCode.MISSION_NOT_FOUND);
    assertThat(rig.log.checked).as("the tail was never handed to the repair").isFalse();
  }

  /** A service over fakes: the store runs the classifier on {@link #fragment} and answers {@link #result}. */
  private static final class Rig {
    final FakeLog log = new FakeLog();
    final WriteTurn turn = new WriteTurn();
    final AtomicLong clock = new AtomicLong();
    RowCodec codec = new EventLogRowCodec();
    StatusLog.RepairResult result = new StatusLog.RepairResult(StatusLog.RepairResult.Action.NONE, 0, new byte[0]);

    Rig() {
      log.rig = this;
    }

    StatusLogRepairService service() {
      return service(Duration.ofSeconds(10));
    }

    StatusLogRepairService service(Duration budget) {
      return new StatusLogRepairService(log, codec, turn, budget, clock::get);
    }

    StatusLogRepairService service(Duration budget, BooleanSupplier draining) {
      return new StatusLogRepairService(log, codec, turn, budget, clock::get, draining);
    }
  }

  private static final class FakeLog implements StatusLog {
    Rig rig;
    int calls;
    long deadline;
    boolean checked;
    boolean completesWholeRow;
    byte[] stored = new byte[0];
    boolean turnHeldInside;
    LockResult<?> outcome;
    RuntimeException failure;
    BooleanSupplier abandon;
    boolean holds = true;

    @Override
    public boolean holdsLedger(MissionRef mission) {
      return holds;
    }

    @Override
    public <T> LockResult<T> withLock(MissionRef mission, long deadline, BooleanSupplier abandon, SessionWork<T> work) {
      this.abandon = abandon;
      return withLock(mission, deadline, work);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> LockResult<T> withLock(MissionRef mission, long deadline, SessionWork<T> work) {
      calls++;
      this.deadline = deadline;
      turnHeldInside = takenByAnotherThread(rig.turn);
      if (failure != null) throw failure;
      if (outcome != null) return (LockResult<T>) outcome;
      return new LockResult.Completed<>(work.run(new Session() {
        @Override public void syncStored() {}
        @Override public byte[] currentBytes() { return new byte[0]; }
        @Override public byte[] storedBytes() { return stored; }
        @Override public void appendAndSync(byte[] bytes) { throw new AssertionError("a repair never appends"); }
        @Override public RepairResult repairTail(TailCheck check) {
          checked = check != null;
          completesWholeRow = check.isCompleteRow(bytes(PRIOR), bytes(NEXT));
          return rig.result;
        }
      }));
    }
  }

  private static final class ThrowingCodec implements RowCodec {
    @Override public byte[] encodeStored(String id, String key, String sentAt, String activationId, java.util.Map<String, Object> row) { throw new IllegalStateException("codec"); }
    @Override public byte[] canonical(java.util.Map<String, Object> row) { throw new IllegalStateException("codec"); }
    @Override public byte[] encodeLine(java.util.Map<String, Object> row) { throw new IllegalStateException("codec"); }
    @Override public DecodedLog decode(byte[] log) { throw new IllegalStateException("codec"); }
  }
}
