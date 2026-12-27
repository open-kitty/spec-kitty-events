package org.speckitty.missionstatus.config;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.ScheduledExecutorService;
import java.util.function.Consumer;
import org.speckitty.missionstatus.adapter.out.filesystem.FilesystemMissionEventSource;
import org.speckitty.missionstatus.application.query.MissionStatusQueryService;
import org.speckitty.missionstatus.application.query.stream.StreamSettings;
import org.speckitty.missionstatus.application.query.port.in.MissionStatusQuery;
import org.speckitty.missionstatus.application.query.port.out.MissionEventSource;
import org.speckitty.missionstatus.domain.model.Diagnostic;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The composition root: the ONE place that constructs the filesystem event source and the Mission status service. Nothing is redacted
 * (FR-027, ADR-0010 D-8): the service serves the rows as their writers stored them.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(MissionStatusProperties.class)
class ServiceWiring {

  /** The ledgers of the storage directory the service was started on (its {@code --storage-dir}, or {@code <root>/kitty-events}). */
  @Bean
  MissionEventSource missionEventSource(ServeRuntime runtime) {
    return FilesystemMissionEventSource.forStorage(runtime.launch().storagePath());
  }

  @Bean
  Clock clock() {
    return Clock.systemUTC();
  }

  @Bean
  MissionStatusQuery missionStatusQuery(
      MissionEventSource source, Clock clock, Consumer<Diagnostic> diagnosticsLine, ScheduledExecutorService feedExecutor, MissionStatusProperties properties) {
    StreamSettings settings = new StreamSettings(Duration.ofMillis(500), Duration.ofSeconds(1), properties.stream().queueCapacity());
    return new MissionStatusQueryService(source, clock, diagnosticsLine, feedExecutor, settings);
  }
}
