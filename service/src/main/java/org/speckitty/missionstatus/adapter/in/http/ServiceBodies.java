package org.speckitty.missionstatus.adapter.in.http;

import java.util.List;

/**
 * The success bodies of the Service operations (contracts/mission-status schemas Handshake and Health, the write service's shapes;
 * spec-kitty-events#434), written by hand; the contract tests validate both against those schemas. Member names are the contract's.
 */
public final class ServiceBodies {

  private ServiceBodies() {}

  /** Handshake: the protocol majors (ascending), the build version, the instance and the root's identity. */
  public record Handshake(List<Integer> protocolVersions, String serviceVersion, String instanceId, String repositoryId) {}

  /** Health: {@code ready} or {@code draining}, and the instance. */
  public record Health(String status, String instanceId) {}
}
