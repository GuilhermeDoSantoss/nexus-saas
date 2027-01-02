package com.guilhermedosantoss.nexus.organizations.adapter.config;

import com.guilhermedosantoss.nexus.organizations.application.port.ServicePrincipalLinkLookup;
import com.guilhermedosantoss.nexus.organizations.application.usecase.DefaultFindServicePrincipalLinkUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.FindServicePrincipalLinkUseCase;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Publica a consulta de vínculos de service principal deste módulo ({@code IAM-05}). Só o caso de
 * uso é para outros módulos; quem o chama é o resolvedor de acesso da integração, de {@code
 * access}.
 */
@Configuration(proxyBeanMethods = false)
class ServicePrincipalLinkConfiguration {

  @Bean
  FindServicePrincipalLinkUseCase findServicePrincipalLinkUseCase(
      ServicePrincipalLinkLookup lookup) {
    return new DefaultFindServicePrincipalLinkUseCase(lookup);
  }
}
