package com.guilhermedosantoss.nexus.access.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.bootstrap.security.IntegrationRoute;
import com.guilhermedosantoss.nexus.bootstrap.security.IntegrationRouteCatalog;
import com.guilhermedosantoss.nexus.bootstrap.security.IntegrationScope;
import com.guilhermedosantoss.nexus.organizations.application.port.ActiveMembershipLookup;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.application.usecase.DefaultFindActiveMembershipUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.FindActiveMembershipUseCase;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.organizations.domain.organization.Organization;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A resolução da organização de ponta a ponta por HTTP: login real, cadeias de segurança reais,
 * banco real ({@code ISO-06}).
 *
 * <p>Este teste serve uma rota de exemplo, "workspace", que só existe no contexto de aplicação
 * dele, para provar a resolução sem depender de nenhuma capacidade de negócio: o método declara um
 * parâmetro {@link TenantAccess}, como todo controller restrito à organização, e lê a organização
 * pelo repositório de produção dentro da transação de tenant, então a resposta vem de linhas que o
 * Row-Level Security deixou passar.
 *
 * <p>As pessoas entram pelo login do navegador do BFF ({@code IAM-02}); as memberships delas são
 * depois gravadas pelos repositórios de produção. Cenário: a pessoa 1 é OWNER de A, MEMBER de B,
 * ADMIN revogada de C, não tem membership em D e é MEMBER de uma organização suspensa; a pessoa 2 é
 * OWNER de B; a pessoa 3 não tem membership nenhuma.
 *
 * <p>Além dos resultados da resolução, prova o que a borda acrescenta: a organização vem só da
 * rota, as recusas são Problem Details que não revelam nada, uma sessão do navegador não é uma
 * credencial de integração e um token de integração não está vinculado a organização nenhuma, e uma
 * indisponibilidade do banco é um {@code 503}, nunca uma decisão de acesso.
 */
@IntegrationTest
@Import(TenantAccessHttpIntegrationTest.Fixture.class)
class TenantAccessHttpIntegrationTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String BROWSER_WORKSPACE = "/app/api/v1/fixtures/organizations/%s/workspace";
  private static final String INTEGRATION_WORKSPACE = "/api/v1/fixtures/organizations/%s/workspace";
  private static final String ROUTE_WITHOUT_TENANT = "/app/api/v1/fixtures/workspace";

  /** O interruptor da indisponibilidade simulada; volta ao normal depois de cada teste. */
  private static final AtomicBoolean DATABASE_DOWN = new AtomicBoolean();

  private final int port;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();

  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private TenantTransactionRunner transactions;

  private TenantId organizationA;
  private TenantId organizationB;
  private TenantId organizationC;
  private TenantId organizationD;
  private TenantId suspendedOrganization;
  private BrowserSession person1;
  private BrowserSession person2;
  private BrowserSession person3;
  private IdentityId identity1;
  private IdentityId identity2;

  TenantAccessHttpIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
  }

  /**
   * A rota de exemplo e dois substitutos de teste. O catálogo de integração declara a rota de
   * exemplo com um scope de leitura, então um token que o tem passa pela conferência de scope e
   * chega ao resolvedor. O caso de uso de memberships é o de produção, envolvido para um teste
   * poder simular um banco fora do alcance com a exceção que a camada JDBC levanta nesse caso.
   */
  @TestConfiguration(proxyBeanMethods = false)
  static class Fixture {

    @Bean
    WorkspaceFixtureController workspaceFixtureController(
        OrganizationRepository organizations, TenantTransactionRunner transactions) {
      return new WorkspaceFixtureController(organizations, transactions);
    }

    @Bean
    @Primary
    IntegrationRouteCatalog fixtureCatalog() {
      return new IntegrationRouteCatalog(
          List.of(
              new IntegrationRoute(
                  HttpMethod.GET,
                  "/api/v1/fixtures/organizations/{tenantId}/workspace",
                  IntegrationScope.PROJECTS_READ)));
    }

    @Bean
    @Primary
    FindActiveMembershipUseCase switchableMembershipLookup(ActiveMembershipLookup lookup) {
      FindActiveMembershipUseCase production = new DefaultFindActiveMembershipUseCase(lookup);
      return query -> {
        if (DATABASE_DOWN.get()) {
          throw new CannotGetJdbcConnectionException(
              "Simulated: database unreachable", new java.sql.SQLException("connection refused"));
        }
        return production.execute(query);
      };
    }
  }

  /** Um método restrito à organização, como as capacidades de negócio os escrevem. */
  @RestController
  static class WorkspaceFixtureController {

    private final OrganizationRepository organizations;
    private final TenantTransactionRunner transactions;

    WorkspaceFixtureController(
        OrganizationRepository organizations, TenantTransactionRunner transactions) {
      this.organizations = organizations;
      this.transactions = transactions;
    }

    @GetMapping({
      "/app/api/v1/fixtures/organizations/{tenantId}/workspace",
      "/api/v1/fixtures/organizations/{tenantId}/workspace"
    })
    Map<String, String> workspace(TenantAccess access) {
      TenantId tenant = access.context().tenantId();
      Optional<Organization> organization =
          transactions.read(access.context(), () -> organizations.findById(tenant));
      return Map.of(
          "tenantId", tenant.toString(),
          "identityId", access.context().identityId().toString(),
          "role", access.role().name(),
          "organizationName", organization.orElseThrow().name().value());
    }

    @PostMapping("/app/api/v1/fixtures/organizations/{tenantId}/workspace")
    ResponseEntity<Void> touch(TenantAccess access) {
      return ResponseEntity.noContent().build();
    }

    /** Um método que pede, por engano, um tenant numa rota sem um. */
    @GetMapping("/app/api/v1/fixtures/workspace")
    Map<String, String> misconfigured(TenantAccess access) {
      return Map.of("unreachable", "true");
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
    suspendedOrganization = scenario.organization("Organização suspensa");

    person1 = new BrowserSession(port);
    person2 = new BrowserSession(port);
    person3 = new BrowserSession(port);
    identity1 = signIn(person1, "person-1");
    identity2 = signIn(person2, "person-2");
    signIn(person3, "person-3");

    scenario.grant(organizationA, identity1, MembershipRole.OWNER);
    scenario.grant(organizationB, identity1, MembershipRole.MEMBER);
    scenario.grant(organizationC, identity1, MembershipRole.ADMIN);
    TenantAccessScenario.revoke(organizationC, identity1);
    scenario.grant(suspendedOrganization, identity1, MembershipRole.MEMBER);
    TenantAccessScenario.suspend(suspendedOrganization);
    scenario.grant(organizationB, identity2, MembershipRole.OWNER);
  }

  @AfterEach
  void restoreTheDatabase() {
    DATABASE_DOWN.set(false);
  }

  // ------------------------------------------------------------------------------- acesso legítimo

  /**
   * A resposta é montada a partir da linha da organização que o Row-Level Security deixou passar.
   */
  @Test
  void eachMemberReachesItsOrganizationWithItsOwnRole() {
    assertWorkspace(person1, organizationA, identity1, "OWNER", "Organização A");
    assertWorkspace(person1, organizationB, identity1, "MEMBER", "Organização B");
    assertWorkspace(person2, organizationB, identity2, "OWNER", "Organização B");
  }

  /** Trocar de organização numa mesma sessão resolve de novo a cada vez e não reaproveita nada. */
  @Test
  void switchingFromAToBAndBackInOneSessionResolvesEachOrganizationAgain() {
    assertWorkspace(person1, organizationA, identity1, "OWNER", "Organização A");
    assertWorkspace(person1, organizationB, identity1, "MEMBER", "Organização B");
    assertWorkspace(person1, organizationA, identity1, "OWNER", "Organização A");
  }

  // --------------------------------------------------------------------------------------- recusas

  /**
   * Revogada, ausente, de outra pessoa, inexistente e sem membership parecem exatamente a mesma
   * coisa.
   */
  @Test
  void everyMissingLinkIsTheSameNotFoundAndRevealsNothing() {
    List<HttpResponse<String>> refusals =
        List.of(
            person1.get(workspace(organizationC)),
            person1.get(workspace(organizationD)),
            person2.get(workspace(organizationA)),
            person1.get(workspace(new TenantId(UUID.randomUUID()))),
            person3.get(workspace(organizationA)));

    List<ProblemDocument> problems = refusals.stream().map(ProblemDocument::of).toList();
    assertThat(problems)
        .allSatisfy(problem -> {
          assertThat(problem.status()).isEqualTo(404);
          assertThat(problem.code()).isEqualTo("tenant.not_found");
          assertThat(problem.detail()).isEqualTo("The organization was not found.");
          assertThat(problem.type()).isEqualTo("/problems/not-found");
        });
    assertThat(refusals)
        .allSatisfy(response ->
            assertThat(response.body())
                .doesNotContain("OWNER", "ADMIN", "MEMBER", "Organização", "person-"));
    assertThat(person2.get(workspace(organizationB)).statusCode()).isEqualTo(200);
  }

  @Test
  void aRevocationIsHonouredByTheNextRequestOfTheSameSession() throws SQLException {
    assertWorkspace(person1, organizationA, identity1, "OWNER", "Organização A");

    TenantAccessScenario.revoke(organizationA, identity1);

    assertThat(ProblemDocument.of(person1.get(workspace(organizationA))).code())
        .isEqualTo("tenant.not_found");
    assertWorkspace(person1, organizationB, identity1, "MEMBER", "Organização B");
  }

  @Test
  void anActiveMemberOfASuspendedOrganizationIsToldItIsSuspendedAndNobodyElseIs() {
    ProblemDocument member = ProblemDocument.of(person1.get(workspace(suspendedOrganization)));
    assertThat(member.status()).isEqualTo(403);
    assertThat(member.code()).isEqualTo("tenant.suspended");

    ProblemDocument stranger = ProblemDocument.of(person2.get(workspace(suspendedOrganization)));
    assertThat(stranger.status()).isEqualTo(404);
    assertThat(stranger.code()).isEqualTo("tenant.not_found");
  }

  // ---------------------------------------------------------------------------- entrada manipulada

  /**
   * Um tenant nomeado num cabeçalho, num parâmetro de consulta ou nos dois nunca substitui o da
   * rota.
   */
  @Test
  void headersAndQueryParametersCannotRedirectTheRequestToAnotherOrganization() {
    Map<String, String> pointingAtA = Map.of("X-Tenant-ID", organizationA.toString());

    HttpResponse<String> deniedDespiteHeader =
        person2.send("GET", workspace(organizationA) + "?tenantId=" + organizationB, pointingAtA);
    assertThat(ProblemDocument.of(deniedDespiteHeader).code()).isEqualTo("tenant.not_found");

    HttpResponse<String> routeWins =
        person2.send("GET", workspace(organizationB) + "?tenantId=" + organizationA, pointingAtA);
    assertThat(routeWins.statusCode()).isEqualTo(200);
    assertThat(json(routeWins).get("tenantId").asString()).isEqualTo(organizationB.toString());
  }

  @Test
  void aMalformedOrganizationIdentifierIsABadRequestThatEchoesNothing() {
    for (String malformed : List.of("1-1-1-1-1", "not-a-tenant", "%27%20or%201%3D1")) {
      HttpResponse<String> response = person1.get(String.format(BROWSER_WORKSPACE, malformed));

      ProblemDocument problem = ProblemDocument.of(response);
      assertThat(problem.status()).isEqualTo(400);
      assertThat(problem.code()).isEqualTo("tenant.invalid_identifier");
    }
  }

  // ----------------------------------------------------------------------------------- superfícies

  @Test
  void withoutASessionTheAnswerIsUnauthenticated() {
    HttpResponse<String> response = new HttpProbe(port).get(workspace(organizationA));

    assertThat(ProblemDocument.of(response).status()).isEqualTo(401);
  }

  /** A proteção de CSRF do BFF continua valendo antes de qualquer organização ser resolvida. */
  @Test
  void aBrowserMutationNeedsTheCsrfTokenAndThenTheMembership() {
    assertThat(person1.send("POST", workspace(organizationA), Map.of()).statusCode())
        .as("no CSRF token")
        .isEqualTo(403);
    assertThat(person1.postWithCsrfToken(workspace(organizationA)).statusCode()).isEqualTo(204);
    assertThat(ProblemDocument.of(person2.postWithCsrfToken(workspace(organizationA))).code())
        .isEqualTo("tenant.not_found");
  }

  /**
   * Um token de integração com o scope certo chega a uma rota de pessoas e é recusado ali: um
   * service principal nunca tem um papel, vinculado ou não ({@code IAM-05}). A recusa é a mesma
   * para qualquer organização, real ou não.
   */
  @Test
  void anIntegrationTokenWithTheRightScopeIsNotLinkedToAnyOrganization() {
    String token = identityProvider.tokenWithScope("projects:read");

    for (TenantId tenant : List.of(organizationA, new TenantId(UUID.randomUUID()))) {
      ProblemDocument problem =
          ProblemDocument.of(
              new HttpProbe(port)
                  .getWithBearerToken(String.format(INTEGRATION_WORKSPACE, tenant), token));
      assertThat(problem.status()).isEqualTo(403);
      assertThat(problem.code()).isEqualTo("tenant.service_principal_not_linked");
    }
  }

  @Test
  void anIntegrationTokenWithoutTheScopeIsStoppedByTheScopeCheckFirst() {
    HttpResponse<String> response =
        new HttpProbe(port)
            .getWithBearerToken(
                String.format(INTEGRATION_WORKSPACE, organizationA), identityProvider.validToken());

    assertThat(response.statusCode()).isEqualTo(403);
    assertThat(response.headers().firstValue("WWW-Authenticate"))
        .hasValueSatisfying(challenge -> assertThat(challenge).contains("insufficient_scope"));
  }

  /** Cada credencial só funciona na própria superfície. */
  @Test
  void aSessionCookieIsNotAnIntegrationCredentialAndATokenIsNotABrowserSession() {
    HttpResponse<String> cookieOnIntegrationApi =
        person1.get(String.format(INTEGRATION_WORKSPACE, organizationA));
    assertThat(cookieOnIntegrationApi.statusCode()).isEqualTo(401);

    HttpResponse<String> tokenOnBrowserApi =
        new HttpProbe(port)
            .getWithBearerToken(
                workspace(organizationA), identityProvider.tokenWithScope("projects:read"));
    assertThat(tokenOnBrowserApi.statusCode()).isEqualTo(401);
  }

  // ---------------------------------------------------------------------------------------- falhas

  /**
   * Uma indisponibilidade é um 503 para todos; depois, a próxima requisição após a volta dá certo.
   */
  @Test
  void anUnreachableDatabaseIsServiceUnavailableNeverAnAccessDecision() {
    DATABASE_DOWN.set(true);

    for (BrowserSession person : List.of(person1, person2, person3)) {
      ProblemDocument problem = ProblemDocument.of(person.get(workspace(organizationA)));
      assertThat(problem.status()).isEqualTo(503);
      assertThat(problem.code()).isEqualTo("platform.dependency_unavailable");
    }

    DATABASE_DOWN.set(false);
    assertWorkspace(person1, organizationA, identity1, "OWNER", "Organização A");
  }

  /** Um método que pede um tenant numa rota sem um é um defeito: 500, e nada é concedido. */
  @Test
  void aRouteWithoutTheTenantVariableFailsAsAnInternalError() {
    ProblemDocument problem = ProblemDocument.of(person1.get(ROUTE_WITHOUT_TENANT));

    assertThat(problem.status()).isEqualTo(500);
    assertThat(problem.code()).isEqualTo("platform.internal_error");
  }

  // ---------------------------------------------------------------------------------- concorrência

  /**
   * Três sessões liberadas juntas, repetidas vezes, cada uma pedindo a própria organização,
   * enquanto uma delas também pede uma a que não pertence. Toda resposta é a de quem pediu.
   */
  @Test
  void concurrentRequestsOfDifferentPeopleAndOrganizationsStayApart() throws Exception {
    record Call(BrowserSession person, TenantId tenant, int expectedStatus, String expectedRole) {}
    List<Call> calls =
        List.of(
            new Call(person1, organizationA, 200, "OWNER"),
            new Call(person1, organizationB, 200, "MEMBER"),
            new Call(person2, organizationB, 200, "OWNER"),
            new Call(person2, organizationA, 404, null));
    int rounds = 10;
    CyclicBarrier start = new CyclicBarrier(calls.size());
    ExecutorService workers = Executors.newFixedThreadPool(calls.size());
    try {
      List<Future<List<String>>> futures = new ArrayList<>();
      for (Call call : calls) {
        futures.add(
            workers.submit(() -> {
              List<String> problems = new ArrayList<>();
              for (int round = 0; round < rounds; round++) {
                start.await(10, TimeUnit.SECONDS);
                HttpResponse<String> response = call.person().get(workspace(call.tenant()));
                if (response.statusCode() != call.expectedStatus()) {
                  problems.add(call + " answered " + response.statusCode());
                } else if (call.expectedRole() != null) {
                  JsonNode body = json(response);
                  if (!body.get("tenantId").asString().equals(call.tenant().toString())
                      || !body.get("role").asString().equals(call.expectedRole())) {
                    problems.add(call + " answered " + body);
                  }
                }
              }
              return problems;
            }));
      }
      for (Future<List<String>> future : futures) {
        assertThat(future.get(120, TimeUnit.SECONDS)).isEmpty();
      }
    } finally {
      workers.shutdownNow();
    }
  }

  // ------------------------------------------------------------------------------------ auxiliares

  private void assertWorkspace(
      BrowserSession person,
      TenantId tenant,
      IdentityId identity,
      String role,
      String organizationLabel) {
    HttpResponse<String> response = person.get(workspace(tenant));
    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    JsonNode body = json(response);
    assertThat(body.get("tenantId").asString()).isEqualTo(tenant.toString());
    assertThat(body.get("identityId").asString()).isEqualTo(identity.toString());
    assertThat(body.get("role").asString()).isEqualTo(role);
    assertThat(body.get("organizationName").asString()).isEqualTo(organizationLabel + " " + tenant);
  }

  private IdentityId signIn(BrowserSession browser, String label) {
    HttpResponse<String> callback =
        browser.signIn(identityProvider, label + "-" + UUID.randomUUID());
    assertThat(callback.statusCode()).isEqualTo(302);
    return new IdentityId(
        UUID.fromString(
            json(browser.get(BrowserSession.SESSION_PATH)).get("identityId").asString()));
  }

  private static String workspace(TenantId tenant) {
    return String.format(BROWSER_WORKSPACE, tenant);
  }

  private static JsonNode json(HttpResponse<String> response) {
    return JSON.readTree(response.body());
  }
}
