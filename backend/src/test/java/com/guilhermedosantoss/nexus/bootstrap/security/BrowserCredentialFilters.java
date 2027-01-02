package com.guilhermedosantoss.nexus.bootstrap.security;

import jakarta.servlet.Filter;
import java.util.List;
import org.springframework.security.web.authentication.AbstractAuthenticationProcessingFilter;
import org.springframework.security.web.authentication.preauth.AbstractPreAuthenticatedProcessingFilter;
import org.springframework.security.web.authentication.rememberme.RememberMeAuthenticationFilter;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.authentication.www.DigestAuthenticationFilter;
import org.springframework.security.web.csrf.CsrfFilter;

/**
 * Encontra filtros que autenticam uma requisição com uma credencial que o navegador envia sozinho,
 * numa cadeia de filtros sem proteção de CSRF.
 *
 * <p>Cobertos: todo login por redirecionamento ou formulário ({@link
 * AbstractAuthenticationProcessingFilter}: formulário, OAuth2, SAML), HTTP Basic e Digest (os
 * navegadores os guardam e reenviam), cookies de permanência e pré-autenticação, como certificados
 * de cliente. O filtro do bearer token fica de fora de propósito: uma página de outro site não pode
 * definir o cabeçalho {@code Authorization}.
 *
 * <p>Só apoio de teste; nunca usado pelo código de produção.
 */
final class BrowserCredentialFilters {

  private BrowserCredentialFilters() {}

  /**
   * Os nomes simples dos filtros da cadeia que usam credencial do navegador, ou uma lista vazia
   * quando ela não tem nenhum ou é protegida por um {@link CsrfFilter}.
   */
  static List<String> violations(List<Filter> filters) {
    if (filters.stream().anyMatch(CsrfFilter.class::isInstance)) {
      return List.of();
    }
    return filters.stream()
        .filter(BrowserCredentialFilters::authenticatesThroughTheBrowser)
        .map(filter -> filter.getClass().getSimpleName())
        .toList();
  }

  private static boolean authenticatesThroughTheBrowser(Filter filter) {
    return filter instanceof AbstractAuthenticationProcessingFilter
        || filter instanceof BasicAuthenticationFilter
        || filter instanceof DigestAuthenticationFilter
        || filter instanceof RememberMeAuthenticationFilter
        || filter instanceof AbstractPreAuthenticatedProcessingFilter;
  }
}
