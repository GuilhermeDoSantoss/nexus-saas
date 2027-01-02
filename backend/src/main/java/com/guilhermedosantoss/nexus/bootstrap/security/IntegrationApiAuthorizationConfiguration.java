package com.guilhermedosantoss.nexus.bootstrap.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Fornece o catálogo de rotas que a cadeia da API de integração impõe ({@code IAM-03}).
 *
 * <p>É um bean, e não uma constante lida pela cadeia, para os testes poderem exercitar a exigência
 * de scopes da cadeia real contra rotas de teste. A produção sempre recebe {@link
 * IntegrationRouteCatalog#production()}.
 */
@Configuration(proxyBeanMethods = false)
class IntegrationApiAuthorizationConfiguration {

  @Bean
  IntegrationRouteCatalog integrationRouteCatalog() {
    return IntegrationRouteCatalog.production();
  }
}
