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
 * Supplies the {@link ProviderEmail} of the signed-in person ({@code GOV-30}, {@code ACC-04}).
 *
 * <p>Read from the ID token the identity provider signed at sign-in and the server keeps in the
 * session, and from nowhere else: never from a header, a body, a query parameter or a cookie. The
 * claims come from the dedicated client scope {@code nexus-verified-email}: {@code email} and
 * {@code email_verified}, in the ID token only. A missing {@code email_verified} counts as not
 * verified; a session opened before the scope existed carries neither claim. The same session rules
 * as {@link BrowserSessionIdentity} apply: a bearer token is refused, no session is a 401.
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
    // Applies the session rules and refuses anything but a signed-in browser user.
    BrowserSessionIdentity.of(principal);
    OidcIdToken idToken =
        ((AuthenticatedBrowserUser) ((Authentication) principal).getPrincipal()).getIdToken();
    return new ProviderEmail(
        Optional.ofNullable(idToken.getEmail()).filter(address -> !address.isBlank()),
        Boolean.TRUE.equals(idToken.getEmailVerified()));
  }
}
