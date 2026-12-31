package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * O histórico de um projeto por HTTP real (PRJ-06): o que as rotas de projeto fazem aparece com
 * autor, data e a pessoa que entrou ou saiu; quem não pode ler é recusado sem descobrir se o
 * projeto existe; o cursor vale para um projeto só; e nenhum dado pessoal além do nome sai.
 */
@IntegrationTest
class ProjectHistoryHttpIntegrationTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final int port;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();

  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private StartFreePlanUseCase startFreePlan;

  private final Map<String, BrowserSession> browsers = new HashMap<>();
  private final Map<String, IdentityId> people = new HashMap<>();
  private TenantId a;
  private TenantId b;

  ProjectHistoryHttpIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
  }

  @BeforeEach
  void organizations() {
    TenantAccessScenario scenario =
        new TenantAccessScenario(organizations, memberships, transactions);
    ProjectQuotaScenario quota = new ProjectQuotaScenario(scenario, startFreePlan);
    a = quota.organizationOnFree("Histórico HTTP A");
    b = quota.organizationOnFree("Histórico HTTP B");
    scenario.grant(a, signIn("dona"), MembershipRole.OWNER);
    scenario.grant(a, signIn("administrador"), MembershipRole.ADMIN);
    scenario.grant(a, signIn("gestor"), MembershipRole.MANAGER);
    scenario.grant(a, signIn("membro"), MembershipRole.MEMBER);
    scenario.grant(a, signIn("leitora"), MembershipRole.VIEWER);
    scenario.grant(b, signIn("vizinha"), MembershipRole.OWNER);
  }

  /**
   * O ciclo pelas próprias rotas. Cada item traz a ação, a hora, quem fez e, só quando alguém
   * entrou ou saiu, essa pessoa. O projeto arquivado continua a contar o que aconteceu, e os campos
   * são exatamente os do contrato: nada mais da trilha chega ao navegador.
   */
  @Test
  void theHistoryTellsWhatTheProjectRoutesDid() throws SQLException {
    name("dona", "Ana Souza");
    name("membro", "Bruno Lima");
    String project = create("dona", "Portal");
    String member = project + "/members/" + people.get("membro");
    write("administrador", "PATCH", project, 200, "{\"name\":\"Portal do cliente\"}");
    write("dona", "PUT", member, 204, null);
    write("dona", "DELETE", member, 204, null);
    write("dona", "DELETE", project, 204, null);

    HttpResponse<String> response = browsers.get("dona").get(project + "/history");

    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    assertThat(response.headers().firstValue("Cache-Control").orElseThrow()).contains("no-store");
    JsonNode page = JSON.readTree(response.body());
    assertThat(page.propertyNames()).containsExactlyInAnyOrder("items", "nextCursor");
    assertThat(page.get("nextCursor").isNull()).isTrue();
    assertThat(texts(page, "action"))
        .containsExactly(
            "project.created",
            "project.updated",
            "project.member_assigned",
            "project.member_unassigned",
            "project.archived");
    assertThat(texts(page, "occurredAt")).allMatch(at -> at.endsWith("Z")).isSorted();
    for (JsonNode item : page.get("items")) {
      assertThat(item.propertyNames())
          .containsExactlyInAnyOrder("id", "occurredAt", "action", "actor", "member");
      assertThat(item.get("actor").propertyNames())
          .containsExactlyInAnyOrder("kind", "identityId", "currentDisplayName");
      assertThat(item.get("actor").get("kind").asString()).isEqualTo("IDENTITY");
    }
    JsonNode created = page.get("items").get(0);
    assertThat(created.get("actor").get("identityId").asString())
        .isEqualTo(people.get("dona").toString());
    assertThat(created.get("actor").get("currentDisplayName").asString()).isEqualTo("Ana Souza");
    assertThat(created.get("member").isNull()).isTrue();
    JsonNode updated = page.get("items").get(1);
    assertThat(updated.get("actor").get("identityId").asString())
        .isEqualTo(people.get("administrador").toString());
    assertThat(updated.get("actor").get("currentDisplayName").isNull()).isTrue();
    JsonNode assigned = page.get("items").get(2).get("member");
    assertThat(assigned.propertyNames())
        .containsExactlyInAnyOrder("identityId", "currentDisplayName");
    assertThat(assigned.get("identityId").asString()).isEqualTo(people.get("membro").toString());
    assertThat(assigned.get("currentDisplayName").asString()).isEqualTo("Bruno Lima");
    assertThat(response.body()).doesNotContain("@", "correlation", "resource", "issuer", "Portal");
  }

  /**
   * MEMBER e VIEWER recebem {@code 403} para um projeto que existe, para um que não existe e para
   * aquele de que participam: a resposta não conta nada. O MANAGER lê só o projeto de que participa
   * e, para os demais, recebe o mesmo {@code 404} de um projeto inexistente.
   */
  @Test
  void whoMayNotReadLearnsNothing() {
    String project = create("dona", "Restrito");
    String missing = path(a, UUID.randomUUID().toString());
    write("dona", "PUT", project + "/members/" + people.get("membro"), 204, null);
    write("dona", "PUT", project + "/members/" + people.get("leitora"), 204, null);
    for (String person : List.of("membro", "leitora")) {
      assertThat(browsers.get(person).get(project).statusCode()).isEqualTo(200);
      for (String target : List.of(project, missing)) {
        assertProblem(person, target + "/history", 403, "authorization.permission_denied");
      }
    }

    for (String target : List.of(project, missing, path(a, "nao-e-uuid"))) {
      assertProblem("gestor", target + "/history", 404, "project.not_found");
    }
    write("dona", "PUT", project + "/members/" + people.get("gestor"), 204, null);
    assertThat(browsers.get("gestor").get(project + "/history").statusCode()).isEqualTo(200);
    write("dona", "DELETE", project + "/members/" + people.get("gestor"), 204, null);
    assertProblem("gestor", project + "/history", 404, "project.not_found");
  }

  /**
   * Entre organizações: a OWNER de B não lê o projeto de A nem pela organização de A nem pela sua,
   * e a de A não lê o de B. Um cursor obtido em uma não abre a outra.
   */
  @Test
  void anotherOrganizationNeverReadsTheHistory() {
    String project = create("dona", "De A");
    String projectId = project.substring(project.lastIndexOf('/') + 1);
    write("dona", "PATCH", project, 200, "{\"name\":\"De A, revisto\"}");
    String cursor =
        JSON.readTree(browsers.get("dona").get(project + "/history?limit=1").body())
            .get("nextCursor")
            .asString();

    assertProblem("vizinha", project + "/history", 404, "tenant.not_found");
    assertProblem("vizinha", path(b, projectId) + "/history", 404, "project.not_found");
    assertProblem(
        "vizinha", path(b, projectId) + "/history?cursor=" + cursor, 400, "project.invalid_cursor");
    String foreign = create("vizinha", "De B");
    String foreignId = foreign.substring(foreign.lastIndexOf('/') + 1);
    assertProblem("dona", path(a, foreignId) + "/history", 404, "project.not_found");

    BrowserSession nobody = new BrowserSession(port);
    assertThat(nobody.get(project + "/history").statusCode()).isEqualTo(401);
  }

  /**
   * O cursor continua a página do seu projeto; em outro, alterado ou fora do limite, {@code 400}.
   */
  @Test
  void theCursorContinuesOnlyItsOwnProject() {
    String project = create("dona", "Paginado");
    write("dona", "PATCH", project, 200, "{\"name\":\"Paginado 2\"}");
    write("dona", "PUT", project + "/members/" + people.get("membro"), 204, null);
    String other = create("dona", "Outro");

    JsonNode first = JSON.readTree(browsers.get("dona").get(project + "/history?limit=2").body());
    String cursor = first.get("nextCursor").asString();
    JsonNode second =
        JSON.readTree(
            browsers.get("dona").get(project + "/history?limit=2&cursor=" + cursor).body());

    assertThat(texts(first, "action")).containsExactly("project.created", "project.updated");
    assertThat(texts(second, "action")).containsExactly("project.member_assigned");
    assertThat(second.get("nextCursor").isNull()).isTrue();
    assertProblem("dona", other + "/history?cursor=" + cursor, 400, "project.invalid_cursor");
    assertProblem("dona", project + "/history?cursor=x" + cursor, 400, "project.invalid_cursor");
    for (String limit : List.of("0", "101", "muitos")) {
      assertThat(browsers.get("dona").get(project + "/history?limit=" + limit).statusCode())
          .as(limit)
          .isEqualTo(400);
    }
  }

  /**
   * Um cursor com a impressão digital certa e uma hora que o banco não representa é entrada
   * inválida de quem chama, e não falha do servidor.
   */
  @Test
  void aCursorWithAnImpossibleInstantIsRefused() {
    String project = create("dona", "Adulterado");
    write("dona", "PATCH", project, 200, "{\"name\":\"Adulterado 2\"}");
    String issued =
        JSON.readTree(browsers.get("dona").get(project + "/history?limit=1").body())
            .get("nextCursor")
            .asString();
    String[] fields =
        new String(Base64.getUrlDecoder().decode(issued), StandardCharsets.US_ASCII).split(":");

    for (String instant : List.of("-9000000000000000000", "9000000000000000000")) {
      fields[1] = instant;
      String edited =
          Base64.getUrlEncoder()
              .withoutPadding()
              .encodeToString(String.join(":", fields).getBytes(StandardCharsets.US_ASCII));
      assertProblem("dona", project + "/history?cursor=" + edited, 400, "project.invalid_cursor");
    }
  }

  // ------------------------------------------------------------------------------ apoio

  private String create(String person, String projectName) {
    TenantId tenant = person.equals("vizinha") ? b : a;
    HttpResponse<String> response =
        send(
            person,
            "POST",
            "/app/api/v1/organizations/" + tenant + "/projects",
            Map.of(),
            "{\"name\":\"" + projectName + "\"}");
    assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
    return path(tenant, JSON.readTree(response.body()).get("id").asString());
  }

  // Alterar e arquivar pedem a versão lida; as rotas de participação ignoram o cabeçalho.
  private void write(String person, String method, String path, int expected, String body) {
    Map<String, String> headers =
        path.contains("/members/")
            ? Map.of()
            : Map.of(
                "If-Match",
                browsers.get(person).get(path).headers().firstValue("ETag").orElseThrow());
    HttpResponse<String> response = send(person, method, path, headers, body);
    assertThat(response.statusCode()).as(response.body()).isEqualTo(expected);
  }

  private HttpResponse<String> send(
      String person, String method, String path, Map<String, String> headers, String body) {
    BrowserSession browser = browsers.get(person);
    browser.get(BrowserSession.SESSION_PATH);
    Map<String, String> all = new HashMap<>(headers);
    all.put(BrowserSession.CSRF_HEADER, browser.cookie(BrowserSession.CSRF_COOKIE).orElseThrow());
    return browser.send(method, path, all, body);
  }

  private static String path(TenantId tenant, String project) {
    return "/app/api/v1/organizations/" + tenant + "/projects/" + project;
  }

  private static List<String> texts(JsonNode page, String field) {
    return StreamSupport.stream(page.get("items").spliterator(), false)
        .map(item -> item.get(field).asString())
        .toList();
  }

  private void name(String person, String displayName) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            superuser.prepareStatement(
                "update public.identities set display_name = ? where id = ?")) {
      statement.setString(1, displayName);
      statement.setObject(2, people.get(person).value());
      assertThat(statement.executeUpdate()).isEqualTo(1);
    }
  }

  private IdentityId signIn(String label) {
    BrowserSession browser = new BrowserSession(port);
    assertThat(browser.signIn(identityProvider, label + "-" + UUID.randomUUID()).statusCode())
        .isEqualTo(302);
    IdentityId identity =
        new IdentityId(
            UUID.fromString(
                JSON.readTree(browser.get(BrowserSession.SESSION_PATH).body())
                    .get("identityId")
                    .asString()));
    browsers.put(label, browser);
    people.put(label, identity);
    return identity;
  }

  private void assertProblem(String person, String path, int status, String code) {
    ProblemDocument problem = ProblemDocument.of(browsers.get(person).get(path));
    assertThat(problem.status()).as(problem.rawBody()).isEqualTo(status);
    assertThat(problem.code()).as(problem.rawBody()).isEqualTo(code);
    assertThat(problem.rawBody())
        .doesNotContainIgnoringCase("sql")
        .doesNotContain("audit_events", "project_members");
  }
}
