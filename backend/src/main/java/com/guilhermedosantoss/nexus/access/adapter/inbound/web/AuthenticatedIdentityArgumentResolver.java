package com.guilhermedosantoss.nexus.access.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import org.springframework.core.MethodParameter;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/**
 * Dá a um controller de qualquer módulo a {@link AuthenticatedIdentity} da sessão, para operações
 * que agem como a pessoa antes de uma organização ser escolhida (criar a primeira, ORG-02).
 *
 * <p>Controllers fora de {@code access} não podem construir a identidade (uma regra do ArchUnit),
 * então declaram um parâmetro deste tipo e recebem a da sessão. Isso não dá acesso a organização
 * nenhuma: esse continua sendo o trabalho de {@link TenantAccessArgumentResolver}.
 */
final class AuthenticatedIdentityArgumentResolver implements HandlerMethodArgumentResolver {

  @Override
  public boolean supportsParameter(MethodParameter parameter) {
    return AuthenticatedIdentity.class.equals(parameter.getParameterType());
  }

  @Override
  public AuthenticatedIdentity resolveArgument(
      MethodParameter parameter,
      ModelAndViewContainer mavContainer,
      NativeWebRequest webRequest,
      WebDataBinderFactory binderFactory) {
    return BrowserSessionIdentity.of(webRequest.getUserPrincipal());
  }
}
