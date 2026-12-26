package org.speckitty.launcher.process;

import java.io.IOException;
import java.time.Clock;
import java.time.OffsetDateTime;
import org.speckitty.launcher.filesystem.EndpointDocument;
import org.speckitty.launcher.filesystem.EndpointFile;
import org.speckitty.launcher.lifecycle.ServiceIdentity;
import org.speckitty.launcher.domain.ServiceToken;

/**
 * Publishes the endpoint file once the web server is bound (LAUNCHER.md "Ready": the launcher's first readiness check is that the file
 * exists). {@code started_at} is the publish time: core's launcher proves an instance by comparing it with the process creation time, so it
 * must come after the process started and inside the start budget. A failed publish fails the start: a service nobody can find must not
 * run.
 */
public final class EndpointPublisher {

  private final EndpointFile endpoint;
  private final ServiceIdentity identity;
  private final ServiceToken token;
  private final Clock clock;
  private final String program;
  private final String contractName;
  private final String contractVersion;
  private final String storageDir;

  /**
   * @param program the service's program name, which a failed publish names
   * @param contractName the contract module the service serves ({@code mission-write}, {@code mission-status})
   * @param contractVersion the module's {@code info.version}
   * @param storageDir the real path of the storage directory the service bound, with forward slashes
   */
  public EndpointPublisher(
      String program, EndpointFile endpoint, ServiceIdentity identity, ServiceToken token, Clock clock, String contractName, String contractVersion, String storageDir) {
    this.program = program;
    this.contractName = contractName;
    this.endpoint = endpoint;
    this.identity = identity;
    this.token = token;
    this.clock = clock;
    this.contractVersion = contractVersion;
    this.storageDir = storageDir;
  }

  public void publish(int port) {
    EndpointDocument document =
        new EndpointDocument(
            port,
            token.reveal(),
            identity.instanceId().value(),
            ProcessHandle.current().pid(),
            identity.protocolVersions(),
            OffsetDateTime.now(clock).toString(),
            contractName,
            contractVersion,
            storageDir);
    try {
      endpoint.publish(document);
    } catch (IOException e) {
      // fail the application's start (refresh), which stops the server and ends main non-zero; never exit from inside the refresh
      throw new IllegalStateException(program + ": the endpoint file cannot be published (" + e.getClass().getSimpleName() + ")");
    }
  }
}
