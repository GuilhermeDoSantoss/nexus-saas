package com.guilhermedosantoss.nexus.access.adapter.inbound.web;

import com.guilhermedosantoss.nexus.access.adapter.inbound.security.AuthenticatedBrowserUser;
import com.guilhermedosantoss.nexus.shared.application.dto.ProviderEmail;
import java.security.Principal;
import java.util.Optional;
import org.springframework.core.MethodParameter;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/**
 * Fornece o {@link ProviderEmail} da pessoa que entrou ({@code GOV-30}, {@code ACC-04}).
 *
 * <p>É lido do ID token que o provedor de identidade assinou na entrada e que o servidor mantém na
 * sessão, e de nenhum outro lugar: nunca de um cabeçalho, um corpo, um parâmetro de consulta ou um
 * cookie. As claims vêm do client scope dedicado {@code nexus-verified-email}: {@code email} e
 * {@code email_verified}, só no ID token. Um {@code email_verified} ausente conta como não
 * verificado; uma sessão aberta antes de o scope existir não leva nenhuma das duas. Valem as regras
 * de sessão de {@link BrowserSessionIdentity}: um bearer token é recusado, e a falta de sessão é um
 * 401.
 */
final class ProviderEmailArgumentResolver implements HandlerMethodArgumentResolver {

  @Override
  public boolean supportsParameter(MethodParameter parameter) {
    return ProviderEmail.class.equals(parameter.getParameterType());
  }

  @Override
  public ProviderEmail resolveArgument(
      MethodParameter parameter,
      ModelAndViewContainer mavContainer,
      NativeWebRequest webRequest,
      WebDataBinderFactory binderFactory) {
    Principal principal = webRequest.getUserPrincipal();
    // Aplica as regras de sessão e recusa o que não for uma pessoa autenticada pelo navegador.
    BrowserSessionIdentity.of(principal);
    OidcIdToken idToken =
        ((AuthenticatedBrowserUser) ((Authentication) principal).getPrincipal()).getIdToken();
    return new ProviderEmail(
        Optional.ofNullable(idToken.getEmail()).filter(address -> !address.isBlank()),
        Boolean.TRUE.equals(idToken.getEmailVerified()));
  }
}
