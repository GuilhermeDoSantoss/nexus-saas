package com.guilhermedosantoss.nexus.organizations.adapter.config;

import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.usecase.DefaultRegisterIdentityUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.RegisterIdentityUseCase;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires identity registration ({@code IAM-04}): the framework-free use case with the JDBC registry
 * and the configured trusted issuers.
 *
 * <p>Only the use case is meant for other modules; they reach it through {@link
 * RegisterIdentityUseCase}. No HTTP route exposes it: the first access happens in the BFF login of
 * {@code IAM-02}, where {@code IdentityRegisteringOidcUserService} in {@code access} calls it.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(TrustedIdentityIssuerSettings.class)
class IdentityRegistrationConfiguration {

  @Bean
  RegisterIdentityUseCase registerIdentityUseCase(
      IdentityRegistry registry, TrustedIdentityIssuerSettings trustedIssuers) {
    return new DefaultRegisterIdentityUseCase(registry, trustedIssuers);
  }
}
