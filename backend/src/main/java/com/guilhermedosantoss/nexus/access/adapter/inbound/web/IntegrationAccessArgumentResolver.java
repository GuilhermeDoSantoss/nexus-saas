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
 * Fornece um {@link IntegrationAccess} a todo método de controller de integração que declare um
 * ({@code IAM-05}), depois de resolver a organização da rota para o service principal da
 * requisição.
 *
 * <p><b>De onde vem cada entrada, e de nenhum outro lugar.</b> O principal: o emissor e o subject
 * do access token que o resource server já validou (assinatura, vencimento, emissor, audiência) e
 * cujo scope a cadeia de segurança já conferiu para esta operação. A organização: a variável {@code
 * tenantId} da rota ({@code 400 tenant.invalid_identifier}, se não for um UUID versão 4 canônico).
 * Nenhuma outra claim do token é lida, então uma {@code tenant_id} ou parecida não tem peso nenhum;
 * cabeçalhos, parâmetros de consulta e corpos nunca são lidos.
 *
 * <p>Uma sessão do navegador nunca chega a este resolvedor: ele exige um bearer token e trata
 * qualquer outra coisa como falta de autenticação. O valor é calculado a cada chamada e não é
 * guardado em lugar nenhum.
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
