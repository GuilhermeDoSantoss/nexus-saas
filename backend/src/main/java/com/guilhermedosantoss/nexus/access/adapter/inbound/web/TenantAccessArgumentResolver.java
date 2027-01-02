package com.guilhermedosantoss.nexus.access.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Map;
import java.util.Objects;
import org.springframework.core.MethodParameter;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.servlet.HandlerMapping;

/**
 * Fornece um {@link TenantAccess} a todo método de controller que declare um, depois de resolvê-lo
 * para quem chama, já autenticado, e para a organização da rota ({@code ISO-06}).
 *
 * <p>Esta é a borda HTTP do resolvedor de acesso à organização e a razão de os controllers de todo
 * módulo nunca lidarem com um identificador de organização: eles declaram um parâmetro {@code
 * TenantAccess} e uma rota com a variável {@code {tenantId}}, e recebem um acesso resolvido ou nada
 * (a requisição termina com um documento de problema). O valor é calculado a cada chamada e não é
 * guardado em lugar nenhum: nem atributo de sessão, nem bean de requisição, nem valor preso à
 * thread.
 *
 * <p><b>De onde vem cada entrada, e de nenhum outro lugar.</b>
 *
 * <ul>
 *   <li>A pessoa: o principal da sessão do navegador, no servidor. O emissor e o subject são lidos
 *       do token de identidade validado na entrada, e a identidade, do registro feito no mesmo
 *       momento. Claims de token enviadas com a requisição, cabeçalhos como {@code X-Tenant-ID},
 *       parâmetros de consulta e corpos nunca são lidos.
 *   <li>A organização: a variável {@code tenantId} da rota, e só depois de ser lida como um UUID
 *       versão 4 canônico ({@code 400 tenant.invalid_identifier} nos demais casos).
 * </ul>
 *
 * <p><b>Superfícies.</b> Uma sessão do navegador (o BFF, {@code /app/api/v1}) é resolvida. Um token
 * de integração é recusado com {@code 403 tenant.service_principal_not_linked}: um service
 * principal nunca recebe papel; as rotas de integração declaram um {@code IntegrationAccess},
 * resolvido por {@code IntegrationAccessArgumentResolver} ({@code IAM-05}). As cadeias de segurança
 * já mantêm cada credencial na superfície dela; esta classe não depende disso e confere ela mesma o
 * tipo do principal. Qualquer outro é tratado como falta de autenticação.
 *
 * <p>Um handler que declare este parâmetro numa rota sem {@code {tenantId}} é um defeito de
 * programação e falha como erro inesperado, nunca como acesso.
 */
final class TenantAccessArgumentResolver implements HandlerMethodArgumentResolver {

  /** Nome da variável que nomeia a organização, em toda rota restrita a uma. */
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
    AuthenticatedIdentity identity = BrowserSessionIdentity.of(webRequest.getUserPrincipal());
    TenantId requested = TenantId.parse(routeTenant(webRequest));
    return resolver.resolve(identity, requested);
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
