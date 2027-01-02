package com.guilhermedosantoss.nexus.access.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.access.adapter.inbound.security.BrowserUsers;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.InvalidTenantIdException;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.lang.reflect.Method;
import java.security.Principal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.servlet.HandlerMapping;

/**
 * De onde a borda HTTP do resolvedor de acesso à organização tira as entradas dela ({@code
 * ISO-06}).
 *
 * <p>O resolvedor por trás dela é trocado por um que só registra, então cada teste mostra
 * exatamente qual identidade e qual organização seriam resolvidas, ou que nada foi perguntado. O
 * caminho inteiro pelas cadeias de segurança é coberto por {@code TenantAccessHttpIntegrationTest}.
 */
class TenantAccessArgumentResolverTest {

  private static final String ISSUER = "https://identity.test.invalid/realms/nexus";
  private static final IdentityId PERSON = new IdentityId(UUID.randomUUID());
  private static final String SUBJECT = "subject-" + UUID.randomUUID();
  private static final TenantId ROUTE_TENANT = new TenantId(UUID.randomUUID());
  private static final TenantId OTHER_TENANT = new TenantId(UUID.randomUUID());

  private final List<Object[]> calls = new ArrayList<>();
  private final TenantAccessResolver recorder =
      (identity, tenant) -> {
        calls.add(new Object[] {identity, tenant});
        return new TenantAccess(
            new TenantContext(tenant, identity.identityId()), TenantRole.MEMBER);
      };
  private final TenantAccessArgumentResolver argumentResolver =
      new TenantAccessArgumentResolver(recorder);

  @Test
  void onlyATenantAccessParameterIsSupplied() throws NoSuchMethodException {
    assertThat(argumentResolver.supportsParameter(parameter("withAccess", TenantAccess.class)))
        .isTrue();
    assertThat(argumentResolver.supportsParameter(parameter("withContext", TenantContext.class)))
        .as("a bare context is never supplied: it would skip the role")
        .isFalse();
  }

  /** A pessoa vem do principal da sessão, e a organização, só da rota. */
  @Test
  void theSessionPrincipalAndTheRouteVariableAreResolved() {
    MockHttpServletRequest request = request(ROUTE_TENANT.toString());
    request.setUserPrincipal(BrowserUsers.session(PERSON, ISSUER, SUBJECT));

    TenantAccess access = resolve(request);

    assertThat(access.context().tenantId()).isEqualTo(ROUTE_TENANT);
    assertThat(calls).hasSize(1);
    assertThat((AuthenticatedIdentity) calls.get(0)[0])
        .isEqualTo(new AuthenticatedIdentity(PERSON, ISSUER, SUBJECT));
    assertThat(calls.get(0)[1]).isEqualTo(ROUTE_TENANT);
  }

  /**
   * Um tenant nomeado num cabeçalho, num parâmetro de consulta ou numa claim do token nunca é
   * consultado.
   */
  @Test
  void headersAndQueryParametersNamingAnotherTenantAreIgnored() {
    MockHttpServletRequest request = request(ROUTE_TENANT.toString());
    request.setUserPrincipal(BrowserUsers.session(PERSON, ISSUER, SUBJECT));
    request.addHeader("X-Tenant-ID", OTHER_TENANT.toString());
    request.addParameter("tenantId", OTHER_TENANT.toString());

    resolve(request);

    assertThat(calls.get(0)[1]).isEqualTo(ROUTE_TENANT);
  }

  /**
   * Um token de integração é recusado antes de o resolvedor ser perguntado, seja o que for que a
   * rota nomeie.
   */
  @Test
  void anIntegrationTokenIsRefusedAsNotLinkedToAnyOrganization() {
    MockHttpServletRequest request = request(ROUTE_TENANT.toString());
    request.setUserPrincipal(
        new JwtAuthenticationToken(
            Jwt.withTokenValue("token").header("alg", "RS256").subject("service").build()));

    assertThatThrownBy(() -> resolve(request))
        .isInstanceOfSatisfying(
            ServicePrincipalNotLinkedException.class,
            refused -> {
              assertThat(refused.code().value()).isEqualTo("tenant.service_principal_not_linked");
              assertThat(refused.category()).isEqualTo(ErrorCategory.ACCESS_DENIED);
            });
    assertThat(calls).isEmpty();
  }

  /** Sem sessão, ou com um principal de outro tipo, é tratado como não autenticado. */
  @Test
  void aRequestWithoutABrowserSessionIsTreatedAsUnauthenticated() {
    for (Principal principal :
        new Principal[] {null, new TestingAuthenticationToken("someone", "secret", "ROLE_X")}) {
      MockHttpServletRequest request = request(ROUTE_TENANT.toString());
      request.setUserPrincipal(principal);

      assertThatThrownBy(() -> resolve(request))
          .isInstanceOf(AuthenticationCredentialsNotFoundException.class);
    }
    assertThat(calls).isEmpty();
  }

  /** Formas encurtadas, de outra versão ou injetadas nunca chegam ao resolvedor. */
  @Test
  void aMalformedRouteTenantIsRejectedBeforeTheResolverIsAsked() {
    for (String malformed :
        new String[] {
          "1-1-1-1-1",
          "00000000-0000-1000-8000-000000000000",
          ROUTE_TENANT + "' or '1'='1",
          "not-a-tenant"
        }) {
      MockHttpServletRequest request = request(malformed);
      request.setUserPrincipal(BrowserUsers.session(PERSON, ISSUER, SUBJECT));

      assertThatThrownBy(() -> resolve(request)).isInstanceOf(InvalidTenantIdException.class);
    }
    assertThat(calls).isEmpty();
  }

  /** Um método que declara o parâmetro numa rota sem a variável é um defeito. */
  @Test
  void aRouteWithoutTheTenantVariableIsADefectNotAnAccessDecision() {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/app/api/v1/anything");
    request.setAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE, Map.of());
    request.setUserPrincipal(BrowserUsers.session(PERSON, ISSUER, SUBJECT));

    assertThatThrownBy(() -> resolve(request)).isInstanceOf(IllegalStateException.class);
    assertThat(calls).isEmpty();
  }

  private TenantAccess resolve(MockHttpServletRequest request) {
    try {
      return argumentResolver.resolveArgument(
          parameter("withAccess", TenantAccess.class), null, new ServletWebRequest(request), null);
    } catch (NoSuchMethodException impossible) {
      throw new IllegalStateException(impossible);
    }
  }

  private static MockHttpServletRequest request(String routeTenant) {
    MockHttpServletRequest request =
        new MockHttpServletRequest("GET", "/app/api/v1/organizations/" + routeTenant);
    request.setAttribute(
        HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE, Map.of("tenantId", routeTenant));
    return request;
  }

  private static MethodParameter parameter(String method, Class<?> type)
      throws NoSuchMethodException {
    Method handler = Handlers.class.getDeclaredMethod(method, type);
    return new MethodParameter(handler, 0);
  }

  /** Assinaturas que um controller poderia declarar. */
  @SuppressWarnings("unused")
  private static final class Handlers {
    void withAccess(TenantAccess access) {}

    void withContext(TenantContext context) {}
  }
}
