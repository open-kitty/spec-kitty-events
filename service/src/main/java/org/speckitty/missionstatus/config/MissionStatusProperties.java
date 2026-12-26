package org.speckitty.missionstatus.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The service's own tuning keys, packaged in {@code application.properties}: the stream knobs, read by the wiring and by the events
 * controller. What the service serves and where it publishes itself are the launcher's flags ({@code serve --root --state-dir
 * [--storage-dir] [--idle-timeout]}, spec-kitty-events#434), never configuration keys.
 *
 * @param stream the stream knobs
 */
@ConfigurationProperties("mission-status")
public record MissionStatusProperties(@DefaultValue Stream stream) {

  /**
   * @param queueCapacity the capacity of each subscriber's queue (key {@code mission-status.stream.queue-capacity}, default 1024)
   * @param heartbeatInterval how often an idle stream sends its heartbeat comment (key {@code mission-status.stream.heartbeat-interval},
   *     an ISO-8601 duration, default {@code PT30S}; the event stream reads this key)
   */
  public record Stream(@DefaultValue("1024") int queueCapacity, @DefaultValue("PT30S") Duration heartbeatInterval) {}
}
