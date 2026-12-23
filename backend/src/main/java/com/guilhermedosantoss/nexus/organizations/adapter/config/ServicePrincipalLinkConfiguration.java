package com.guilhermedosantoss.nexus.organizations.adapter.config;

import com.guilhermedosantoss.nexus.organizations.application.port.ServicePrincipalLinkLookup;
import com.guilhermedosantoss.nexus.organizations.application.usecase.DefaultFindServicePrincipalLinkUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.FindServicePrincipalLinkUseCase;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Publishes the service principal link lookup of this module ({@code IAM-05}). Only the use case is
 * meant for other modules; the integration access resolver of {@code access} calls it.
 */
@Configuration(proxyBeanMethods = false)
class ServicePrincipalLinkConfiguration {

  @Bean
  FindServicePrincipalLinkUseCase findServicePrincipalLinkUseCase(
      ServicePrincipalLinkLookup lookup) {
    return new DefaultFindServicePrincipalLinkUseCase(lookup);
  }
}
