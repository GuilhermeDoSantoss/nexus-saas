package com.guilhermedosantoss.nexus.organizations.adapter.config;

import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.usecase.DefaultRegisterIdentityUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.RegisterIdentityUseCase;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Monta o registro de identidades ({@code IAM-04}): o caso de uso, sem framework, com o registro
 * JDBC e os emissores confiáveis configurados.
 *
 * <p>Só o caso de uso é para outros módulos, que chegam a ele por {@link RegisterIdentityUseCase}.
 * Nenhuma rota HTTP o expõe: o primeiro acesso acontece na entrada do BFF ({@code IAM-02}), em que
 * {@code IdentityRegisteringOidcUserService}, de {@code access}, o chama.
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
