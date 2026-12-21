package com.guilhermedosantoss.nexus.bootstrap.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Provides the route catalog the integration API chain enforces ({@code IAM-03}).
 *
 * <p>A bean, rather than a constant read by the chain, so that tests can exercise the scope
 * enforcement of the real chain against fixture routes. Production always gets {@link
 * IntegrationRouteCatalog#production()}.
 */
@Configuration(proxyBeanMethods = false)
class IntegrationApiAuthorizationConfiguration {

  @Bean
  IntegrationRouteCatalog integrationRouteCatalog() {
    return IntegrationRouteCatalog.production();
  }
}
