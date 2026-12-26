package org.speckitty.missionstatus.config;

import jakarta.servlet.DispatcherType;
import java.util.EnumSet;
import org.speckitty.missionstatus.adapter.in.http.HostOriginFilter;
import org.speckitty.missionstatus.adapter.in.http.OwnPortSource;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import tools.jackson.databind.json.JsonMapper;

/** Registers the Host and Origin filter ahead of everything else. */
@Configuration(proxyBeanMethods = false)
class HostOriginRegistration {

  /** First of all: the bearer check ({@link LauncherWiring#TOKEN}) and everything else come after it. */
  static final int ORDER = Ordered.HIGHEST_PRECEDENCE;

  @Bean
  FilterRegistrationBean<HostOriginFilter> hostOriginFilter(OwnPortSource ownPort, JsonMapper mapper) {
    FilterRegistrationBean<HostOriginFilter> registration = new FilterRegistrationBean<>(new HostOriginFilter(ownPort, mapper));
    registration.setOrder(ORDER);
    registration.setDispatcherTypes(EnumSet.of(DispatcherType.REQUEST, DispatcherType.ERROR));
    registration.addUrlPatterns("/*");
    return registration;
  }
}
