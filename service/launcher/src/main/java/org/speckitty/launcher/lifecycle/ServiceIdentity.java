package org.speckitty.launcher.lifecycle;

import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import org.speckitty.launcher.domain.InstanceId;
import org.speckitty.launcher.domain.RepositoryId;

/**
 * What the running service is (the Handshake of contracts/mission-write and contracts/mission-status): the protocol majors it speaks, its
 * build version, the instance it minted at start and the root it serves. The launcher checks the instance and the root before it trusts
 * the service.
 */
public record ServiceIdentity(InstanceId instanceId, RepositoryId repositoryId, String serviceVersion, List<Integer> protocolVersions) {

  /** The Handshake.serviceVersion pattern. */
  public static final Pattern VERSION = Pattern.compile("^[0-9A-Za-z][0-9A-Za-z.+_-]{0,63}$");

  public ServiceIdentity {
    Objects.requireNonNull(instanceId, "instanceId");
    Objects.requireNonNull(repositoryId, "repositoryId");
    Objects.requireNonNull(serviceVersion, "serviceVersion");
    if (!VERSION.matcher(serviceVersion).matches()) {
      throw new IllegalArgumentException("the service version does not match the Handshake pattern");
    }
    protocolVersions = List.copyOf(protocolVersions);
    if (protocolVersions.isEmpty()) {
      throw new IllegalArgumentException("a service speaks at least one protocol major");
    }
  }
}
