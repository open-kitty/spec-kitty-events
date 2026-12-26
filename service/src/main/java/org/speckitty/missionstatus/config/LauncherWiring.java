package org.speckitty.missionstatus.config;

import jakarta.servlet.DispatcherType;
import java.time.Clock;
import java.util.EnumSet;
import java.util.List;
import org.speckitty.missionstatus.adapter.in.http.ActivityFilter;
import org.speckitty.missionstatus.adapter.in.http.BearerTokenFilter;
import org.speckitty.missionstatus.adapter.in.http.ServiceBodies;
import org.speckitty.missionstatus.adapter.in.http.ServiceControl;
import org.speckitty.launcher.filesystem.EndpointFile;
import org.speckitty.launcher.lifecycle.IdleWatch;
import org.speckitty.launcher.lifecycle.ServiceIdentity;
import org.speckitty.launcher.lifecycle.ServiceLifecycle;
import org.speckitty.launcher.process.EndpointPublisher;
import org.speckitty.launcher.process.IdleTicker;
import org.speckitty.launcher.process.ProcessHooks;
import org.speckitty.launcher.process.ProcessShutdown;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.server.context.WebServerInitializedEvent;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import tools.jackson.databind.json.JsonMapper;

/**
 * The launcher contract's part of the composition root (contracts/mission-status/LAUNCHER.md; spec-kitty-events#434), on the shared
 * launcher (service-launcher) the write service runs too: the per-process values of {@link ServeRuntime} become beans, the lifecycle is
 * wired to the process end ({@link ProcessShutdown}), the bearer check and the
 * activity count are registered right after the Host/Origin guard, and once the web server is bound the endpoint file is published, the
 * signal hook is registered and the idle watch starts.
 */
@Configuration(proxyBeanMethods = false)
class LauncherWiring {

  /** Right after the Host/Origin guard (HIGHEST_PRECEDENCE), as in the write service: a request without the token learns nothing. */
  static final int TOKEN = Ordered.HIGHEST_PRECEDENCE + 1;

  /** After the guard and the token, so a refused stranger neither keeps the service alive nor delays its drain. */
  static final int ACTIVITY = Ordered.HIGHEST_PRECEDENCE + 2;

  /** The program name the process's threads and stderr lines carry. */
  static final String PROGRAM = MissionStatusApplication.NAME.program();

  /**
   * The protocol majors the read service speaks, as its endpoint file and its handshake list them. The read routes take no protocol header:
   * there is one major, and a later one would be negotiated as the write service's is (spec-kitty-events#434).
   */
  static final List<Integer> PROTOCOL_VERSIONS = List.of(1);

  @Bean
  ServeRuntime serveRuntime() {
    return ServeRuntime.current();
  }

  @Bean
  ContractIdentity contractIdentity() {
    return ContractIdentity.load();
  }

  @Bean
  ServiceIdentity serviceIdentity(ServeRuntime runtime) {
    return new ServiceIdentity(runtime.instance(), runtime.launch().repository(), runtime.serviceVersion(), PROTOCOL_VERSIONS);
  }

  /**
   * A plain mapper, not the application's canonical one (which sorts members): the endpoint file keeps the write service's key order, so
   * the two files are written alike.
   */
  @Bean
  EndpointFile endpointFile(ServeRuntime runtime) {
    return runtime.launch().endpointFile(JsonMapper.builder().build());
  }

  @Bean
  ProcessShutdown processShutdown(ServeRuntime runtime, EndpointFile endpoint, ApplicationContext context) {
    return new ProcessShutdown(PROGRAM, endpoint, runtime.instance(), runtime.launch().lock(), () -> SpringApplication.exit(context), runtime.exit());
  }

  @Bean
  ServiceLifecycle serviceLifecycle(Clock clock, ProcessShutdown shutdown) {
    return new ServiceLifecycle(clock, shutdown);
  }

  @Bean
  IdleWatch idleWatch(ServeRuntime runtime, ServiceLifecycle lifecycle) {
    return new IdleWatch(lifecycle, runtime.launch().options().idleTimeout());
  }

  @Bean
  ServiceControl serviceControl(ServiceIdentity identity, ServiceLifecycle lifecycle) {
    return new LifecycleControl(identity, lifecycle);
  }

  @Bean
  EndpointPublisher endpointPublisher(EndpointFile endpoint, ServiceIdentity identity, ServeRuntime runtime, ContractIdentity contract, Clock clock) {
    return new EndpointPublisher(
        PROGRAM, endpoint, identity, runtime.token(), clock, contract.name(), contract.version(), runtime.launch().storageText());
  }

  @Bean
  IdleTicker idleTicker(IdleWatch watch, ServiceLifecycle lifecycle) {
    return new IdleTicker(PROGRAM, watch, lifecycle);
  }

  @Bean
  ProcessHooks processHooks(EndpointPublisher publisher, ProcessShutdown shutdown, IdleTicker ticker) {
    return new ProcessHooks(PROGRAM, publisher, shutdown, ticker);
  }

  /** Once the server is bound: hook the signal path, publish the endpoint file and start the idle watch. */
  @Bean
  ApplicationListener<WebServerInitializedEvent> whenBound(ProcessHooks hooks) {
    return event -> hooks.bound(event.getWebServer().getPort());
  }

  @Bean
  FilterRegistrationBean<BearerTokenFilter> bearerTokenFilter(ServeRuntime runtime, JsonMapper mapper) {
    FilterRegistrationBean<BearerTokenFilter> registration = new FilterRegistrationBean<>(new BearerTokenFilter(runtime.token(), mapper));
    registration.setOrder(TOKEN);
    registration.setDispatcherTypes(EnumSet.of(DispatcherType.REQUEST, DispatcherType.ERROR));
    registration.addUrlPatterns("/*");
    return registration;
  }

  @Bean
  FilterRegistrationBean<ActivityFilter> activityFilter(ServiceControl control) {
    FilterRegistrationBean<ActivityFilter> registration = new FilterRegistrationBean<>(new ActivityFilter(control));
    registration.setOrder(ACTIVITY);
    registration.setDispatcherTypes(EnumSet.of(DispatcherType.REQUEST));
    registration.addUrlPatterns("/*");
    return registration;
  }

  /** The HTTP adapter's view of the lifecycle: the bodies, the stop on its own thread, and the activity count. */
  static final class LifecycleControl implements ServiceControl {

    private final ServiceIdentity identity;
    private final ServiceLifecycle lifecycle;

    LifecycleControl(ServiceIdentity identity, ServiceLifecycle lifecycle) {
      this.identity = identity;
      this.lifecycle = lifecycle;
    }

    @Override
    public ServiceBodies.Handshake handshake() {
      return new ServiceBodies.Handshake(identity.protocolVersions(), identity.serviceVersion(), identity.instanceId().value(), identity.repositoryId().value());
    }

    @Override
    public ServiceBodies.Health health() {
      return new ServiceBodies.Health(lifecycle.state().wireValue(), identity.instanceId().value());
    }

    /** Begins the drain once and finishes it on a thread of its own, after the shutdown request itself has left the count. */
    @Override
    public void stop() {
      if (lifecycle.beginDrain()) {
        Thread.ofPlatform()
            .name(PROGRAM + "-drain")
            .daemon(false)
            .start(
                () -> {
                  try {
                    lifecycle.finishDrain(ServiceLifecycle.DRAIN_BUDGET);
                  } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                  }
                });
      }
    }

    @Override
    public void requestStarted() {
      lifecycle.enter();
    }

    @Override
    public void requestEnded() {
      lifecycle.exit();
    }

    @Override
    public void streamStarted() {
      lifecycle.streamOpened();
    }

    @Override
    public void streamEnded() {
      lifecycle.streamClosed();
    }
  }
}
