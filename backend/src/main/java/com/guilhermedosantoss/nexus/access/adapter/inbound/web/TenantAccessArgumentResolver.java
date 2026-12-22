package com.guilhermedosantoss.nexus.access.adapter.inbound.web;

import com.guilhermedosantoss.nexus.access.adapter.inbound.security.AuthenticatedBrowserUser;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.security.Principal;
import java.util.Map;
import java.util.Objects;
import org.springframework.core.MethodParameter;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.servlet.HandlerMapping;

/**
 * Supplies a {@link TenantAccess} to any controller method that declares one, after resolving it
 * for the authenticated caller and the organization of the route ({@code ISO-06}).
 *
 * <p>This is the HTTP edge of the tenant access resolver, and the reason controllers of every
 * module never handle a tenant identifier themselves: they declare a {@code TenantAccess} parameter
 * and a route with a {@code {tenantId}} variable, and receive either a resolved access or nothing
 * (the request ends with a problem document). The value is computed for each invocation and kept
 * nowhere: no session attribute, no request-scoped bean, no thread-bound holder.
 *
 * <p><b>Where each input comes from, and nothing else.</b>
 *
 * <ul>
 *   <li>The person: the principal of the server-side browser session. Issuer and subject are read
 *       from the identity token validated at login and the identity from the registration made at
 *       the same moment. Token claims sent with the request, headers such as {@code X-Tenant-ID},
 *       query parameters and bodies are never read.
 *   <li>The organization: the {@code tenantId} variable of the matched route, and only after it
 *       parses as a canonical UUID version 4 ({@code 400 tenant.invalid_identifier} otherwise).
 * </ul>
 *
 * <p><b>Surfaces.</b> A browser session (the BFF, {@code /app/api/v1}) is resolved. An integration
 * token ({@code /api/v1}) is refused with {@code 403 tenant.service_principal_not_linked} until a
 * service principal can be linked to a tenant ({@code IAM-05}). The security chains already keep
 * each credential on its own surface; this class does not rely on that and checks the principal
 * type itself. Any other caller is treated as unauthenticated.
 *
 * <p>A handler that declares this parameter on a route without {@code {tenantId}} is a programming
 * defect and fails as an unexpected error, never as access.
 */
final class TenantAccessArgumentResolver implements HandlerMethodArgumentResolver {

  /** Name of the route variable that names the organization, in every tenant-scoped route. */
  static final String TENANT_ROUTE_VARIABLE = "tenantId";

  private final TenantAccessResolver resolver;

  TenantAccessArgumentResolver(TenantAccessResolver resolver) {
    this.resolver = Objects.requireNonNull(resolver, "resolver");
  }

  @Override
  public boolean supportsParameter(MethodParameter parameter) {
    return TenantAccess.class.equals(parameter.getParameterType());
  }

  @Override
  public TenantAccess resolveArgument(
      MethodParameter parameter,
      ModelAndViewContainer mavContainer,
      NativeWebRequest webRequest,
      WebDataBinderFactory binderFactory) {
    AuthenticatedIdentity identity = authenticatedIdentity(webRequest.getUserPrincipal());
    TenantId requested = TenantId.parse(routeTenant(webRequest));
    return resolver.resolve(identity, requested);
  }

  private static AuthenticatedIdentity authenticatedIdentity(Principal principal) {
    if (principal instanceof Authentication authentication
        && authentication.isAuthenticated()
        && authentication.getPrincipal() instanceof AuthenticatedBrowserUser user) {
      OidcIdToken idToken = user.getIdToken();
      return new AuthenticatedIdentity(
          user.identityId(), idToken.getIssuer().toString(), idToken.getSubject());
    }
    if (principal instanceof JwtAuthenticationToken) {
      throw new ServicePrincipalNotLinkedException();
    }
    throw new AuthenticationCredentialsNotFoundException("No authenticated browser session");
  }

  private static String routeTenant(NativeWebRequest webRequest) {
    Object variables =
        webRequest.getAttribute(
            HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST);
    Object value = variables instanceof Map<?, ?> map ? map.get(TENANT_ROUTE_VARIABLE) : null;
    if (!(value instanceof String tenant)) {
      throw new IllegalStateException(
          "A TenantAccess parameter requires a {" + TENANT_ROUTE_VARIABLE + "} route variable");
    }
    return tenant;
  }
}
