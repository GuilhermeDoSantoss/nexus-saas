package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import static com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario.counter;
import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.ProjectFixture;
import com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.net.http.HttpResponse;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Listar, ler e mudar projetos por HTTP real (PRJ-02, PRJ-03): o login do navegador, o cookie de
 * sessão, o token de CSRF, o resolvedor de acesso à organização, a matriz, o cursor, o {@code ETag}
 * e o {@code If-Match}, e as linhas gravadas por trás de cada resposta, lidas de volta como o
 * superusuário.
 *
 * <p>A organização A está no FREE, com um membro de cada papel e três projetos criados por
 * Guilherme (o OWNER) em instantes conhecidos; Marcos (MANAGER) e Mirela (MEMBER) participam do
 * mais antigo, incluídos diretamente na preparação, porque incluir participantes é o assunto de
 * {@code ProjectParticipantsHttpIntegrationTest}. A organização B é de outra pessoa.
 */
@IntegrationTest
class ProjectQueryAndUpdateHttpIntegrationTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final Instant BASE = Instant.parse("2026-11-01T12:00:00Z");

  private final int port;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();

  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private StartFreePlanUseCase startFreePlan;

  private TenantAccessScenario scenario;
  private final Map<String, BrowserSession> browsers = new HashMap<>();
  private final Map<String, IdentityId> people = new HashMap<>();
  private TenantId a;
  private TenantId b;
  private List<ProjectId> projects;
  private ProjectId ofB;

  ProjectQueryAndUpdateHttpIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
  }

  @BeforeEach
  void organizations() throws SQLException {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    ProjectQuotaScenario quota = new ProjectQuotaScenario(scenario, startFreePlan);
    a = quota.organizationOnFree("Consulta A");
    b = quota.organizationOnFree("Consulta B");
    scenario.grant(a, signIn("guilherme"), MembershipRole.OWNER);
    scenario.grant(a, signIn("clara"), MembershipRole.ADMIN);
    scenario.grant(a, signIn("marcos"), MembershipRole.MANAGER);
    scenario.grant(a, signIn("mirela"), MembershipRole.MEMBER);
    scenario.grant(a, signIn("vitor"), MembershipRole.VIEWER);
    scenario.grant(b, signIn("estranho"), MembershipRole.OWNER);
    projects = new ArrayList<>();
    for (int index = 0; index < 3; index++) {
      projects.add(
          ProjectFixture.project(
              a, people.get("guilherme"), "Projeto " + index, BASE.plusSeconds(index)));
    }
    ProjectFixture.assign(a, projects.getFirst(), people.get("marcos"));
    ProjectFixture.assign(a, projects.getFirst(), people.get("mirela"));
    ofB = ProjectFixture.project(b, people.get("estranho"), "De B", BASE);
  }

  // ----------------------------------------------------------------------------------------- lista

  /**
   * O OWNER percorre os três projetos, do mais novo para o mais antigo, dois por vez; o MANAGER e o
   * MEMBER só veem o projeto de que participam; o VIEWER, que não participa de nenhum, vê uma
   * página vazia. Nenhum item mostra o projeto de B, e listar não mexe em contador nenhum.
   */
  @Test
  void theListShowsEachCallerWhatItMayRead() throws SQLException {
    HttpResponse<String> first = get("guilherme", path(a) + "?limit=2");
    assertThat(first.statusCode()).isEqualTo(200);
    JsonNode firstPage = JSON.readTree(first.body());
    assertThat(ids(firstPage)).containsExactly(projects.get(2), projects.get(1));
    String cursor = firstPage.get("nextCursor").asString();
    JsonNode secondPage =
        JSON.readTree(get("guilherme", path(a) + "?limit=2&cursor=" + cursor).body());
    assertThat(ids(secondPage)).containsExactly(projects.getFirst());
    assertThat(secondPage.get("nextCursor").isNull()).isTrue();
    assertThat(firstPage.get("items").get(0).has("version")).isFalse();

    for (String assigned : List.of("marcos", "mirela")) {
      assertThat(ids(JSON.readTree(get(assigned, path(a)).body())))
          .containsExactly(projects.getFirst());
    }
    assertThat(ids(JSON.readTree(get("vitor", path(a)).body()))).isEmpty();
    assertThat(get("guilherme", path(a)).body()).doesNotContain(ofB.toString());
    assertThat(counter(a)).isZero();
  }

  /**
   * Cenários 18 a 21 e FR-API-04: um cursor que não é Base64, um de outra lista, um editado e um
   * emitido ao listar outra organização respondem todos {@code 400 project.invalid_cursor}; um
   * limite de 0 ou 101 responde {@code 400 request.validation_failed}.
   */
  @Test
  void invalidCursorsAndLimitsAreRefused() {
    String issuedInB = cursorOfOtherOrganization();
    String issuedInA =
        JSON.readTree(get("guilherme", path(a) + "?limit=1").body()).get("nextCursor").asString();
    String memberCursor =
        Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(("member-active:" + UUID.randomUUID()).getBytes());
    String edited = issuedInA.substring(0, issuedInA.length() - 2) + "AA";

    for (String cursor : List.of("not*base64", memberCursor, edited, issuedInB)) {
      assertProblem(get("guilherme", path(a) + "?cursor=" + cursor), 400, "project.invalid_cursor");
    }
    for (String limit : List.of("0", "101")) {
      assertProblem(
          get("guilherme", path(a) + "?limit=" + limit), 400, "request.validation_failed");
    }
  }

  // --------------------------------------------------------------------------------------- leitura

  /**
   * Um projeto que se pode ler responde 200 com o {@code ETag} forte dele, {@code "0"}; um de que
   * quem chama não participa, um de outra organização, um desconhecido e um identificador
   * malformado respondem todos {@code 404 project.not_found}.
   */
  @Test
  void readingAnswersTheProjectWithItsVersionOrNotFound() {
    HttpResponse<String> read = get("marcos", path(a) + "/" + projects.getFirst());
    assertThat(read.statusCode()).isEqualTo(200);
    assertThat(read.headers().firstValue("ETag")).contains("\"0\"");
    JsonNode body = JSON.readTree(read.body());
    assertThat(body.get("name").asString()).isEqualTo("Projeto 0");
    assertThat(body.get("updatedAt").asString()).isEqualTo(body.get("createdAt").asString());

    for (String target :
        List.of(
            projects.get(2).toString(),
            ofB.toString(),
            UUID.randomUUID().toString(),
            "not-a-uuid",
            projects.get(2).toString().toUpperCase())) {
      String who = target.equals(ofB.toString()) ? "guilherme" : "marcos";
      assertProblem(get(who, path(a) + "/" + target), 404, "project.not_found");
    }
  }

  // --------------------------------------------------------------------------------------- mudança

  /**
   * Cenários 13 a 18: sem {@code If-Match}, 428; com uma tag velha, 412; com uma malformada, 400;
   * com a atual, 200, a mudança gravada e um {@code ETag} novo, {@code "1"}, que a próxima leitura
   * repete.
   */
  @Test
  void aChangeNeedsTheCurrentVersionAndAnswersTheNextOne() throws SQLException {
    String project = path(a) + "/" + projects.getFirst();
    assertProblem(
        patch("guilherme", project, null, "{\"name\":\"Sem\"}"),
        428,
        "request.precondition_required");
    assertProblem(
        patch("guilherme", project, "\"5\"", "{\"name\":\"Velho\"}"),
        412,
        "project.version_mismatch");
    assertProblem(
        patch("guilherme", project, "0", "{\"name\":\"Mal\"}"),
        400,
        "request.invalid_precondition");
    assertThat(ProjectFixture.stored(a, projects.getFirst())).isEqualTo("Projeto 0|-|0|ACTIVE");

    HttpResponse<String> changed =
        patch("guilherme", project, "\"0\"", "{\"name\":\"Renomeado\",\"description\":\"Nova\"}");
    assertThat(changed.statusCode()).isEqualTo(200);
    assertThat(changed.headers().firstValue("ETag")).contains("\"1\"");
    assertThat(JSON.readTree(changed.body()).get("name").asString()).isEqualTo("Renomeado");
    assertThat(get("clara", project).headers().firstValue("ETag")).contains("\"1\"");
    assertThat(ProjectFixture.stored(a, projects.getFirst())).isEqualTo("Renomeado|Nova|1|ACTIVE");
    assertThat(counter(a)).isZero();
  }

  /**
   * Cenários 4 a 6, 10 a 12, 19: a matriz e as regras do corpo por HTTP. Um MANAGER que não
   * participa recebe 404; MEMBER e VIEWER recebem 403; um nome null ou uma descrição inválida
   * recebem os códigos deles; um número no lugar do nome é uma falha de validação; campos que não
   * são editáveis são ignorados; sem token de CSRF é 403. Nenhum deles grava nada.
   */
  @Test
  void refusedChangesStoreNothing() throws SQLException {
    String project = path(a) + "/" + projects.get(2);
    assertProblem(patch("marcos", project, "\"0\"", "{\"name\":\"X\"}"), 404, "project.not_found");
    for (String refused : List.of("mirela", "vitor")) {
      assertProblem(
          patch(refused, project, "\"0\"", "{\"name\":\"X\"}"),
          403,
          "authorization.permission_denied");
    }
    assertProblem(
        patch("guilherme", project, "\"0\"", "{\"name\":null}"), 400, "project.invalid_name");
    assertProblem(
        patch("guilherme", project, "\"0\"", "{\"description\":\"" + "x".repeat(2001) + "\"}"),
        400,
        "project.invalid_description");
    assertProblem(
        patch("guilherme", project, "\"0\"", "{\"name\":42}"), 400, "request.validation_failed");
    Map<String, String> noCsrf = jsonHeaders();
    noCsrf.put("If-Match", "\"0\"");
    assertProblem(
        browsers.get("guilherme").send("PATCH", project, noCsrf, "{\"name\":\"X\"}"),
        403,
        "auth.csrf_rejected");
    assertThat(ProjectFixture.stored(a, projects.get(2))).isEqualTo("Projeto 2|-|0|ACTIVE");

    HttpResponse<String> ignored =
        patch(
            "guilherme",
            project,
            "\"0\"",
            "{\"status\":\"ARCHIVED\",\"version\":40,\"id\":\""
                + UUID.randomUUID()
                + "\",\"createdBy\":\""
                + people.get("vitor")
                + "\"}");
    assertThat(ignored.statusCode()).isEqualTo(200);
    assertThat(ignored.headers().firstValue("ETag")).contains("\"0\"");
    assertThat(ProjectFixture.stored(a, projects.get(2))).isEqualTo("Projeto 2|-|0|ACTIVE");
  }

  /**
   * A recuperação que um navegador segue depois de uma atualização perdida: Clara muda o projeto;
   * Guilherme, ainda com a primeira versão, recebe 412; ele lê o projeto de novo, recebe o {@code
   * ETag} novo e o nome atual, e a mudança dele, repetida a partir dessa versão, dá certo.
   */
  @Test
  void aConflictIsRecoveredByReadingAgain() throws SQLException {
    String project = path(a) + "/" + projects.get(1);
    String held = get("guilherme", project).headers().firstValue("ETag").orElseThrow();

    assertThat(patch("clara", project, held, "{\"name\":\"Da Clara\"}").statusCode())
        .isEqualTo(200);
    assertProblem(
        patch("guilherme", project, held, "{\"name\":\"Do Guilherme\"}"),
        412,
        "project.version_mismatch");

    HttpResponse<String> reread = get("guilherme", project);
    String current = reread.headers().firstValue("ETag").orElseThrow();
    assertThat(current).isEqualTo("\"1\"");
    assertThat(JSON.readTree(reread.body()).get("name").asString()).isEqualTo("Da Clara");
    assertThat(patch("guilherme", project, current, "{\"name\":\"Do Guilherme\"}").statusCode())
        .isEqualTo(200);
    assertThat(ProjectFixture.stored(a, projects.get(1))).isEqualTo("Do Guilherme|-|2|ACTIVE");
    assertThat(ProjectFixture.audited(a, projects.get(1), "project.updated")).isEqualTo(2);
  }

  /** Sem uma sessão, listar e ler respondem 401. */
  @Test
  void aSessionIsRequired() {
    BrowserSession anonymous = new BrowserSession(port);
    assertProblem(anonymous.get(path(a)), 401, "auth.authentication_required");
    assertProblem(
        anonymous.get(path(a) + "/" + projects.getFirst()), 401, "auth.authentication_required");
  }

  // ------------------------------------------------------------------------------------ auxiliares

  // B tem um projeto só, então não emite próximo cursor; um segundo projeto em B produz um.
  private String cursorOfOtherOrganization() {
    try {
      ProjectFixture.project(b, people.get("estranho"), "Outro de B", BASE.plusSeconds(1));
    } catch (SQLException failure) {
      throw new IllegalStateException(failure);
    }
    return JSON.readTree(get("estranho", path(b) + "?limit=1").body()).get("nextCursor").asString();
  }

  private HttpResponse<String> get(String person, String path) {
    return browsers.get(person).get(path);
  }

  private HttpResponse<String> patch(String person, String path, String ifMatch, String body) {
    BrowserSession browser = browsers.get(person);
    browser.get(BrowserSession.SESSION_PATH);
    Map<String, String> headers = jsonHeaders();
    headers.put(
        BrowserSession.CSRF_HEADER, browser.cookie(BrowserSession.CSRF_COOKIE).orElseThrow());
    if (ifMatch != null) {
      headers.put("If-Match", ifMatch);
    }
    return browser.send("PATCH", path, headers, body);
  }

  private static List<ProjectId> ids(JsonNode page) {
    List<ProjectId> ids = new ArrayList<>();
    page.get("items")
        .forEach(item -> ids.add(new ProjectId(UUID.fromString(item.get("id").asString()))));
    return ids;
  }

  private static Map<String, String> jsonHeaders() {
    Map<String, String> headers = new HashMap<>();
    headers.put("Content-Type", "application/json");
    return headers;
  }

  private static String path(TenantId tenant) {
    return "/app/api/v1/organizations/" + tenant + "/projects";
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

  private static void assertProblem(HttpResponse<String> response, int status, String code) {
    ProblemDocument problem = ProblemDocument.of(response);
    assertThat(problem.status()).as(response.body()).isEqualTo(status);
    assertThat(problem.code()).as(response.body()).isEqualTo(code);
    assertThat(problem.rawBody()).doesNotContainIgnoringCase("sql").doesNotContain("projects_");
  }
}
