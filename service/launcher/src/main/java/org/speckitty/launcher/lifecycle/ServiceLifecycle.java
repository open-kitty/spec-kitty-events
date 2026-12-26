package org.speckitty.launcher.lifecycle;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.speckitty.launcher.domain.ServiceState;

/**
 * The life of one service instance (data model ServiceState; the HealthStatus of contracts/mission-write and contracts/mission-status, and
 * LAUNCHER.md "Stop"). It counts the requests in flight, the open event streams and the time of the last request, starts the drain once
 * (on a shutdown request or an idle timeout) and, when the requests it holds have finished or the drain budget has run out, stops the
 * process through {@link ShutdownPort}.
 *
 * <p>An open event stream (the read service's; the write service has none) keeps the service from going idle, but the drain does not
 * wait for it: a stream never finishes by itself, and the stop ends every open stream when it closes the application.
 */
public final class ServiceLifecycle {

  /** How long a drain waits for the requests in flight before the process stops anyway. */
  public static final Duration DRAIN_BUDGET = Duration.ofSeconds(5);

  private final Clock clock;
  private final ShutdownPort shutdown;
  private final AtomicReference<ServiceState> state = new AtomicReference<>(ServiceState.READY);
  private final AtomicInteger inFlight = new AtomicInteger();
  private final AtomicInteger streams = new AtomicInteger();
  private final AtomicReference<Instant> lastActivity;
  private final Object idle = new Object();

  public ServiceLifecycle(Clock clock, ShutdownPort shutdown) {
    this.clock = clock;
    this.shutdown = shutdown;
    this.lastActivity = new AtomicReference<>(clock.instant());
  }

  public ServiceState state() {
    return state.get();
  }

  public boolean draining() {
    return state.get() != ServiceState.READY;
  }

  /** A request starts. */
  public void enter() {
    inFlight.incrementAndGet();
    lastActivity.set(clock.instant());
  }

  /** A request has finished. */
  public void exit() {
    lastActivity.set(clock.instant());
    if (inFlight.decrementAndGet() == 0) {
      synchronized (idle) {
        idle.notifyAll();
      }
    }
  }

  /** An event stream has opened; it keeps the service from going idle until {@link #streamClosed()}. */
  public void streamOpened() {
    streams.incrementAndGet();
    lastActivity.set(clock.instant());
  }

  /**
   * An event stream has ended. The count never goes below zero: an end reported twice, or without its open, must not let a later stream's
   * open read as none and so let the service go idle under an open stream.
   */
  public void streamClosed() {
    lastActivity.set(clock.instant());
    streams.updateAndGet(open -> Math.max(0, open - 1));
  }

  public int inFlight() {
    return inFlight.get();
  }

  public int openStreams() {
    return streams.get();
  }

  /** How long the service has been without a request, or zero while one is in flight or an event stream is open. */
  public Duration idleFor() {
    if (inFlight.get() > 0 || streams.get() > 0) {
      return Duration.ZERO;
    }
    Duration idleFor = Duration.between(lastActivity.get(), clock.instant());
    return idleFor.isNegative() ? Duration.ZERO : idleFor;
  }

  /** Starts the drain; answers true only for the call that moved the service from READY, so the stop runs once. */
  public boolean beginDrain() {
    return state.compareAndSet(ServiceState.READY, ServiceState.DRAINING);
  }

  /**
   * Finishes a drain begun by {@link #beginDrain()}: waits up to {@code budget} for the requests in flight (not the open event streams),
   * moves to STOPPED and stops the process. Answers false when the service was not draining or was already stopped.
   */
  public boolean finishDrain(Duration budget) throws InterruptedException {
    if (state.get() != ServiceState.DRAINING) {
      return false;
    }
    long deadline = System.nanoTime() + budget.toNanos();
    synchronized (idle) {
      while (inFlight.get() > 0) {
        long left = deadline - System.nanoTime();
        if (left <= 0) {
          break;
        }
        idle.wait(Math.max(1, left / 1_000_000));
      }
    }
    if (!state.compareAndSet(ServiceState.DRAINING, ServiceState.STOPPED)) {
      return false;
    }
    shutdown.stop();
    return true;
  }
}
