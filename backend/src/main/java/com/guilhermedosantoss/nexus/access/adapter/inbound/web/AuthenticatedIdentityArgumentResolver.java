package com.guilhermedosantoss.nexus.access.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import org.springframework.core.MethodParameter;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/**
 * Gives a controller of any module the {@link AuthenticatedIdentity} of the session, for operations
 * that act as the person before any organization is chosen (creating the first one, ORG-02).
 *
 * <p>Controllers outside {@code access} cannot build the identity themselves (an ArchUnit rule), so
 * they declare a parameter of this type and receive the one from the session. It grants no access
 * to any organization: that is still the {@link TenantAccessArgumentResolver}'s job.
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
