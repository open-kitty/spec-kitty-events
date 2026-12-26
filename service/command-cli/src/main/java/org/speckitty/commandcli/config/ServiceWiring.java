package org.speckitty.commandcli.config;

import org.speckitty.launcher.process.EndpointPublisher;
import org.speckitty.launcher.process.ProcessHooks;
import org.speckitty.launcher.process.ProcessShutdown;
import org.speckitty.launcher.process.IdleTicker;
import java.time.Clock;
import java.time.Duration;
import java.util.function.LongSupplier;
import org.speckitty.launcher.filesystem.EndpointFile;
import org.speckitty.commandcli.adapter.out.statuslog.EventLogRowCodec;
import org.speckitty.commandcli.adapter.out.statuslog.EventLogStatusLog;
import org.speckitty.launcher.lifecycle.IdleWatch;
import org.speckitty.launcher.lifecycle.ServiceIdentity;
import org.speckitty.launcher.lifecycle.ServiceLifecycle;
import org.speckitty.commandcli.application.repair.StatusLogRepairService;
import org.speckitty.commandcli.application.write.port.RowCodec;
import org.speckitty.commandcli.application.write.port.StatusLog;
import org.speckitty.commandcli.application.write.WriteService;
import org.speckitty.commandcli.application.write.WriteTurn;
import org.speckitty.commandcli.domain.authority.Authority;
import org.speckitty.commandcli.domain.service.ProtocolSupport;
import org.speckitty.launcher.domain.ServiceToken;
import org.speckitty.missionstatus.adapter.out.statuslog.StatusLogAppender;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.server.context.WebServerInitializedEvent;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

/**
 * The composition root: the per-process values of {@link ServeRuntime} become beans, the lifecycle is wired to the process end
 * ({@link ProcessShutdown}), and once the web server is bound the endpoint file is published, the signal hook is registered and the idle
 * watch starts.
 */
@Configuration(proxyBeanMethods = false)
class ServiceWiring {

  /** The contract module the write service serves, as its endpoint file names it (spec-kitty-events#434). */
  static final String CONTRACT = "mission-write";

  @Bean
  ServeRuntime serveRuntime() {
    return ServeRuntime.current();
  }

  @Bean
  Clock clock() {
    return Clock.systemUTC();
  }

  @Bean
  ServiceToken writeToken(ServeRuntime runtime) {
    return runtime.token();
  }

  @Bean
  ServiceIdentity serviceIdentity(ServeRuntime runtime) {
    return new ServiceIdentity(runtime.instance(), runtime.repository(), runtime.serviceVersion(), ProtocolSupport.SUPPORTED);
  }

  @Bean
  EndpointFile endpointFile(ServeRuntime runtime, JsonMapper mapper) {
    return new EndpointFile(runtime.directory(), mapper);
  }

  @Bean
  ProcessShutdown processShutdown(ServeRuntime runtime, EndpointFile endpoint, ApplicationContext context) {
    return new ProcessShutdown(CommandCliMain.NAME.program(), endpoint, runtime.instance(), runtime.lock(), () -> SpringApplication.exit(context), runtime.exit());
  }

  @Bean
  ServiceLifecycle serviceLifecycle(Clock clock, ProcessShutdown shutdown) {
    return new ServiceLifecycle(clock, shutdown);
  }

  /** The one in-process turn that serialises every mutation of a Mission: a write and a repair wait on this same instance. */
  @Bean
  WriteTurn writeTurn() {
    return new WriteTurn();
  }

  /** The one write budget a write and a repair share across the turn and the Mission lock (R7). A test overrides it with a {@code @Primary} Duration bean. */
  @Bean
  Duration defaultWriteBudget() {
    return Duration.ofSeconds(10);
  }

  @Bean
  LongSupplier nanoClock() {
    return System::nanoTime;
  }

  /**
   * The ledgers, under the real path of the configured storage directory, taken once at startup (spec-kitty-events#418; the directory was
   * created before the application started). A storage directory that cannot be resolved stops the application, so no write is served
   * against an unknown storage.
   */
  @Bean
  StatusLog statusLog(ServeRuntime runtime, LongSupplier nanoClock) throws java.io.IOException {
    return new EventLogStatusLog(new StatusLogAppender(nanoClock), runtime.options().storageDirectory().toRealPath());
  }

  @Bean
  RowCodec rowCodec() {
    return new EventLogRowCodec();
  }

  @Bean
  WriteService writeService(StatusLog statusLog, RowCodec codec, WriteTurn turn, Duration writeBudget, LongSupplier nanoClock,
      ServiceLifecycle lifecycle, Clock clock) {
    return new WriteService(statusLog, codec, turn, new Authority(), writeBudget, nanoClock, lifecycle::draining, clock);
  }

  @Bean
  StatusLogRepairService statusLogRepairService(StatusLog statusLog, RowCodec codec, WriteTurn turn, Duration writeBudget,
      LongSupplier nanoClock, ServiceLifecycle lifecycle) {
    return new StatusLogRepairService(statusLog, codec, turn, writeBudget, nanoClock, lifecycle::draining);
  }

  @Bean
  IdleWatch idleWatch(ServeRuntime runtime, ServiceLifecycle lifecycle) {
    return new IdleWatch(lifecycle, runtime.options().idleTimeout());
  }

  @Bean
  EndpointPublisher endpointPublisher(EndpointFile endpoint, ServiceIdentity identity, ServiceToken token, Clock clock, ServeRuntime runtime)
      throws java.io.IOException {
    String storage = runtime.options().storageDirectory().toRealPath().toString().replace('\\', '/');
    return new EndpointPublisher(CommandCliMain.NAME.program(), endpoint, identity, token, clock, CONTRACT, CommandCliMain.contractVersion(), storage);
  }

  @Bean
  IdleTicker idleTicker(IdleWatch watch, ServiceLifecycle lifecycle) {
    return new IdleTicker(CommandCliMain.NAME.program(), watch, lifecycle);
  }

  @Bean
  ProcessHooks processHooks(EndpointPublisher publisher, ProcessShutdown shutdown, IdleTicker ticker) {
    return new ProcessHooks(CommandCliMain.NAME.program(), publisher, shutdown, ticker);
  }

  /** Once the server is bound: publish the endpoint file, then hook the signal path and start the idle watch. */
  @Bean
  ApplicationListener<WebServerInitializedEvent> whenBound(ProcessHooks hooks) {
    return event -> hooks.bound(event.getWebServer().getPort());
  }
}
