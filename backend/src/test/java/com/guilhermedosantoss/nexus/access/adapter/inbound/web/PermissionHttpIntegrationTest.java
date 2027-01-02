package com.guilhermedosantoss.nexus.access.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.net.http.HttpResponse;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

/**
 * Autenticação, resolução da organização e matriz de permissões juntas, por HTTP, com o login real
 * do navegador e memberships reais ({@code ACC-01} sobre {@code ISO-06}).
 *
 * <p>Duas rotas de exemplo, presentes só no contexto de aplicação deste teste, exercitam a matriz
 * pela borda HTTP sem depender das rotas de negócio: ler a trilha de auditoria ({@code AUDIT_READ},
 * OWNER e ADMIN) e mudar as configurações da organização ({@code ORGANIZATION_UPDATE_SETTINGS}, só
 * OWNER). Cada uma recebe o {@link TenantAccess} resolvido e pergunta ao {@link PermissionGuard} de
 * produção, exatamente como um caso de uso faz.
 *
 * <p>Cenário: a pessoa 1 é OWNER de A, MEMBER de B, ADMIN revogada de C, não tem membership em D e
 * é MEMBER de uma organização suspensa; a pessoa 2 é ADMIN de A e VIEWER de B.
 *
 * <p>As respostas que isto prova: {@code 401} sem sessão; {@code 404} sem uma membership ativa;
 * {@code 403 tenant.suspended} numa organização suspensa; {@code 403
 * authorization.permission_denied} para um membro cujo papel não permite a ação, sem nada no
 * documento que nomeie um papel; e a conferência de CSRF antes de tudo isso numa escrita.
 */
@IntegrationTest
@Import(PermissionHttpIntegrationTest.Fixture.class)
class PermissionHttpIntegrationTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String AUDIT = "/app/api/v1/fixtures/organizations/%s/audit";
  private static final String SETTINGS = "/app/api/v1/fixtures/organizations/%s/settings";

  private final int port;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();

  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private TenantTransactionRunner transactions;

  private TenantId organizationA;
  private TenantId organizationB;
  private TenantId organizationC;
  private TenantId organizationD;
  private TenantId suspended;
  private BrowserSession person1;
  private BrowserSession person2;
  private IdentityId identity2;

  PermissionHttpIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class Fixture {
    @Bean
    GuardedFixtureController guardedFixtureController(PermissionGuard guard) {
      return new GuardedFixtureController(guard);
    }
  }

  /** Duas ações, cada uma protegida como os casos de uso delas a protegem. */
  @RestController
  static class GuardedFixtureController {

    private final PermissionGuard guard;

    GuardedFixtureController(PermissionGuard guard) {
      this.guard = guard;
    }

    @GetMapping("/app/api/v1/fixtures/organizations/{tenantId}/audit")
    Map<String, String> audit(TenantAccess access) {
      guard.require(access, Permission.AUDIT_READ, ResourceFacts.none());
      return Map.of("tenantId", access.context().tenantId().toString());
    }

    @PutMapping("/app/api/v1/fixtures/organizations/{tenantId}/settings")
    ResponseEntity<Void> settings(TenantAccess access) {
      guard.require(access, Permission.ORGANIZATION_UPDATE_SETTINGS, ResourceFacts.none());
      return ResponseEntity.noContent().build();
    }
  }

  @BeforeEach
  void signInAndBuildTheScenario() throws SQLException {
    TenantAccessScenario scenario =
        new TenantAccessScenario(organizations, memberships, transactions);
    organizationA = scenario.organization("Organização A");
    organizationB = scenario.organization("Organização B");
    organizationC = scenario.organization("Organização C");
    organizationD = scenario.organization("Organização D");
    suspended = scenario.organization("Organização suspensa");

    person1 = new BrowserSession(port);
    person2 = new BrowserSession(port);
    IdentityId identity1 = signIn(person1, "person-1");
    identity2 = signIn(person2, "person-2");

    scenario.grant(organizationA, identity1, MembershipRole.OWNER);
    scenario.grant(organizationB, identity1, MembershipRole.MEMBER);
    scenario.grant(organizationC, identity1, MembershipRole.ADMIN);
    TenantAccessScenario.revoke(organizationC, identity1);
    scenario.grant(suspended, identity1, MembershipRole.MEMBER);
    TenantAccessScenario.suspend(suspended);
    scenario.grant(organizationA, identity2, MembershipRole.ADMIN);
    scenario.grant(organizationB, identity2, MembershipRole.VIEWER);
  }

  /** O OWNER de A muda as configurações de A; como MEMBER de B, a mesma pessoa não muda as de B. */
  @Test
  void ownerActionsWorkOnlyWhereThePersonIsOwner() {
    assertThat(put(person1, SETTINGS, organizationA).statusCode()).isEqualTo(204);

    assertDenied(put(person1, SETTINGS, organizationB));
    assertThat(put(person1, SETTINGS, organizationA).statusCode())
        .as("back to A, nothing of B carried over")
        .isEqualTo(204);
  }

  /** O ADMIN lê a trilha de auditoria e mesmo assim não muda configurações reservadas ao OWNER. */
  @Test
  void anAdminReadsTheAuditTrailButCannotActAsOwner() {
    assertThat(person2.get(String.format(AUDIT, organizationA)).statusCode()).isEqualTo(200);
    assertDenied(put(person2, SETTINGS, organizationA));
  }

  /** MEMBER e VIEWER: nenhuma auditoria, nenhuma escrita. */
  @Test
  void membersAndViewersNeitherReadTheAuditTrailNorWrite() {
    assertDenied(person1.get(String.format(AUDIT, organizationB)));
    assertDenied(person2.get(String.format(AUDIT, organizationB)));
    assertDenied(put(person2, SETTINGS, organizationB));
  }

  /**
   * Antes de qualquer permissão: sem membership é 404, e uma organização suspensa tem o próprio
   * 403.
   */
  @Test
  void withoutAnActiveMembershipTheMatrixIsNeverReached() {
    for (TenantId absent : List.of(organizationC, organizationD, new TenantId(UUID.randomUUID()))) {
      ProblemDocument problem = ProblemDocument.of(person1.get(String.format(AUDIT, absent)));
      assertThat(problem.status()).isEqualTo(404);
      assertThat(problem.code()).isEqualTo("tenant.not_found");
    }
    ProblemDocument suspension = ProblemDocument.of(put(person1, SETTINGS, suspended));
    assertThat(suspension.status()).isEqualTo(403);
    assertThat(suspension.code()).isEqualTo("tenant.suspended");
  }

  /** Uma promoção e um rebaixamento feitos entre duas requisições valem na requisição seguinte. */
  @Test
  void aRoleChangedBetweenRequestsAppliesToTheNextRequest() throws SQLException {
    assertDenied(person2.get(String.format(AUDIT, organizationB)));

    TenantAccessScenario.changeRole(organizationB, identity2, "ADMIN");
    assertThat(person2.get(String.format(AUDIT, organizationB)).statusCode()).isEqualTo(200);

    TenantAccessScenario.changeRole(organizationB, identity2, "VIEWER");
    assertDenied(person2.get(String.format(AUDIT, organizationB)));
  }

  @Test
  void withoutASessionTheAnswerIsUnauthenticated() {
    assertThat(
            ProblemDocument.of(new HttpProbe(port).get(String.format(AUDIT, organizationA)))
                .status())
        .isEqualTo(401);
  }

  /**
   * A proteção de CSRF responde primeiro: a escrita de um OWNER sem o token nunca chega à matriz.
   */
  @Test
  void aWriteWithoutTheCsrfTokenIsRefusedBeforeAnyPermission() {
    ProblemDocument problem =
        ProblemDocument.of(person1.send("PUT", String.format(SETTINGS, organizationA), Map.of()));

    assertThat(problem.status()).isEqualTo(403);
    assertThat(problem.code()).isEqualTo("auth.csrf_rejected");
  }

  private void assertDenied(HttpResponse<String> response) {
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.status()).isEqualTo(403);
    assertThat(problem.code()).isEqualTo("authorization.permission_denied");
    assertThat(response.body()).doesNotContain("OWNER", "ADMIN", "MANAGER", "MEMBER", "VIEWER");
  }

  private HttpResponse<String> put(BrowserSession person, String route, TenantId tenant) {
    person.get(String.format(AUDIT, tenant));
    String token = person.cookie(BrowserSession.CSRF_COOKIE).orElseThrow();
    return person.send(
        "PUT", String.format(route, tenant), Map.of(BrowserSession.CSRF_HEADER, token));
  }

  private IdentityId signIn(BrowserSession browser, String label) {
    HttpResponse<String> callback =
        browser.signIn(identityProvider, label + "-" + UUID.randomUUID());
    assertThat(callback.statusCode()).isEqualTo(302);
    return new IdentityId(
        UUID.fromString(
            JSON.readTree(browser.get(BrowserSession.SESSION_PATH).body())
                .get("identityId")
                .asString()));
  }
}
