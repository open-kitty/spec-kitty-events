package org.speckitty.missionstatus.adapter.in.http;

/**
 * What the HTTP adapter needs of the running read service for the launcher contract (contracts/service-launch/LAUNCHER.md;
 * spec-kitty-events#434): its identity and health, the stop, and the activity count the idle exit and the drain read. Implemented in
 * {@code config}, which wires the lifecycle to the process, as {@link OwnPortSource} is.
 */
public interface ServiceControl {

  /** The handshake body: the protocol majors, the build version, the instance and the root's identity. */
  ServiceBodies.Handshake handshake();

  /** The health body: {@code ready} or {@code draining}, and the instance. */
  ServiceBodies.Health health();

  /** Starts the drain and the stop, once; a later call starts nothing new. */
  void stop();

  /** A request (past the Host/Origin guard and the token) starts. */
  void requestStarted();

  /** That request has finished. */
  void requestEnded();

  /** An event stream has opened: it keeps the service from going idle until {@link #streamEnded()}. */
  void streamStarted();

  /** That event stream has ended. */
  void streamEnded();
}
