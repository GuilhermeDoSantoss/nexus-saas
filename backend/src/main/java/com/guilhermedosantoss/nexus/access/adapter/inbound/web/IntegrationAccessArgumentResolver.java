package com.guilhermedosantoss.nexus.access.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.application.dto.IntegrationAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.ServicePrincipal;
import com.guilhermedosantoss.nexus.shared.application.usecase.IntegrationAccessResolver;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.security.Principal;
import java.util.Map;
import java.util.Objects;
import org.springframework.core.MethodParameter;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.servlet.HandlerMapping;

/**
 * Supplies an {@link IntegrationAccess} to any integration controller method that declares one
 * ({@code IAM-05}), after resolving the organization of the route for the service principal of the
 * request.
 *
 * <p><b>Where each input comes from, and nothing else.</b> The principal: the issuer and subject of
 * the access token the resource server has already validated (signature, expiry, issuer, audience)
 * and whose scope the security chain has already checked for this operation. The organization: the
 * {@code tenantId} variable of the matched route ({@code 400 tenant.invalid_identifier} unless it
 * is a canonical UUID version 4). No other claim of the token is read, so a {@code tenant_id} or
 * similar claim carries no weight at all; headers, query parameters and bodies are never read.
 *
 * <p>A browser session never reaches this resolver: it requires a bearer token and treats anything
 * else as unauthenticated. The value is computed per invocation and kept nowhere.
 */
final class IntegrationAccessArgumentResolver implements HandlerMethodArgumentResolver {

  private final IntegrationAccessResolver resolver;

  IntegrationAccessArgumentResolver(IntegrationAccessResolver resolver) {
    this.resolver = Objects.requireNonNull(resolver, "resolver");
  }

  @Override
  public boolean supportsParameter(MethodParameter parameter) {
    return IntegrationAccess.class.equals(parameter.getParameterType());
  }

  @Override
  public IntegrationAccess resolveArgument(
      MethodParameter parameter,
      ModelAndViewContainer mavContainer,
      NativeWebRequest webRequest,
      WebDataBinderFactory binderFactory) {
    ServicePrincipal principal = servicePrincipal(webRequest.getUserPrincipal());
    TenantId requested = TenantId.parse(routeTenant(webRequest));
    return resolver.resolve(principal, requested);
  }

  private static ServicePrincipal servicePrincipal(Principal principal) {
    if (principal instanceof JwtAuthenticationToken token && token.isAuthenticated()) {
      Jwt jwt = token.getToken();
      if (jwt.getIssuer() != null && jwt.getSubject() != null && !jwt.getSubject().isBlank()) {
        return new ServicePrincipal(jwt.getIssuer().toString(), jwt.getSubject());
      }
    }
    throw new AuthenticationCredentialsNotFoundException("No validated service principal token");
  }

  private static String routeTenant(NativeWebRequest webRequest) {
    Object variables =
        webRequest.getAttribute(
            HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST);
    Object value =
        variables instanceof Map<?, ?> map
            ? map.get(TenantAccessArgumentResolver.TENANT_ROUTE_VARIABLE)
            : null;
    if (!(value instanceof String tenant)) {
      throw new IllegalStateException(
          "An IntegrationAccess parameter requires a {"
              + TenantAccessArgumentResolver.TENANT_ROUTE_VARIABLE
              + "} route variable");
    }
    return tenant;
  }
}
